package com.syngo.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.syngo.domain.model.AppBinding
import com.syngo.domain.model.InputMode
import com.syngo.domain.repository.BindingRepository
import com.syngo.domain.repository.TotpRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class SynGoAccessibilityService : AccessibilityService() {

    @Inject lateinit var bindingRepository: BindingRepository
    @Inject lateinit var totpRepository: TotpRepository
    @Inject lateinit var capturedOtpHolder: CapturedOtpHolder

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var activeRules: List<AppBinding> = emptyList()

    @Volatile
    private var activePackages: Set<String> = emptySet()

    private enum class FetchPhase {
        IDLE,
        FETCHING_FROM_AUTH,
        RETURNING_TO_TARGET
    }

    private data class PendingFetch(
        val ruleId: String,
        val targetPackage: String,
        val authLabelFilter: String,
        val startedAtMs: Long,
        var phase: FetchPhase
    )

    @Volatile
    private var pendingFetch: PendingFetch? = null

    private var lastFilledPackage: String? = null
    private var lastFilledCode: String? = null
    private var lastFilledAtMs: Long = 0L
    private var lastEventProcessedAtMs: Long = 0L
    private var lastFetchAttemptAtMs: Long = 0L
    private var retryWindowStartMs: Long = 0L
    private var retryCountInWindow: Int = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        updateServicePackageFilter(includeGoogleAuth = false)

        serviceScope.launch {
            bindingRepository.observeAllEnabledBindings().collectLatest { rules ->
                activeRules = rules
                activePackages = rules.map { it.targetPackageName }.toSet()
                updateServicePackageFilter(includeGoogleAuth = pendingFetch != null)
            }
        }
    }

    private fun updateServicePackageFilter(includeGoogleAuth: Boolean) {
        val info = serviceInfo ?: return
        val targets = if (includeGoogleAuth) {
            activePackages + GOOGLE_AUTH_PACKAGE
        } else {
            activePackages
        }
        // If no target apps are configured, bind to a non-existent sentinel so OS never wakes this service
        info.packageNames = if (targets.isEmpty()) {
            arrayOf(INACTIVE_SENTINEL_PKG)
        } else {
            targets.toTypedArray()
        }
        serviceInfo = info
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return

        val now = SystemClock.elapsedRealtime()
        val debounce = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            CONTENT_DEBOUNCE_MS
        } else {
            DEBOUNCE_MS
        }
        if (now - lastEventProcessedAtMs < debounce) return

        // Expire stale pending fetch after 6 seconds and stop listening to Google Authenticator
        pendingFetch?.let { pf ->
            if (now - pf.startedAtMs > FETCH_TIMEOUT_MS) {
                pendingFetch = null
                updateServicePackageFilter(includeGoogleAuth = false)
            }
        }

        // Mode 1: Inside Google Authenticator ONLY when SynGO itself triggered an on-demand fetch
        if (pkg == GOOGLE_AUTH_PACKAGE) {
            val pf = pendingFetch ?: return
            if (pf.phase != FetchPhase.FETCHING_FROM_AUTH) return
            lastEventProcessedAtMs = now

            val root = rootInActiveWindow
            if (root == null) {
                capturedOtpHolder.setScreenReadBlocked(true)
                return
            }

            val pairs = extractLabelPinPairs(root)
            if (pairs.isEmpty()) {
                val anyText = hasAnyReadableText(root)
                capturedOtpHolder.setScreenReadBlocked(!anyText)
                return
            }

            capturedOtpHolder.setScreenReadBlocked(false)
            val rules = activeRules
            var capturedForPending = false

            for ((label, pin) in pairs) {
                for (rule in rules) {
                    val filter = rule.authLabelFilter.trim()
                    val allowed = filter == "*" ||
                        (filter.isNotEmpty() && label.contains(filter, ignoreCase = true))
                    if (allowed) {
                        capturedOtpHolder.updatePinForRule(
                            ruleId = rule.id,
                            targetPackage = rule.targetPackageName,
                            rawPin = pin,
                            sourceLabel = label.ifBlank { "Google Authenticator" }
                        )
                        if (pf.ruleId == rule.id) {
                            capturedForPending = true
                        }
                    }
                }
            }

            if (capturedForPending) {
                pf.phase = FetchPhase.RETURNING_TO_TARGET
                updateServicePackageFilter(includeGoogleAuth = false)
                closeGoogleAuthAndReturn(pf.targetPackage)
            }
            return
        }

        // Mode 2: Inside a bound target app -> only trigger if URL matches AND OTP field exists
        if (!activePackages.contains(pkg)) return
        lastEventProcessedAtMs = now

        val root = rootInActiveWindow ?: return

        serviceScope.launch {
            val bindings = bindingRepository.getActiveBindingsForPackage(pkg)
                .filter { it.inputMode == InputMode.ACCESSIBILITY || it.inputMode == InputMode.BOTH }
            if (bindings.isEmpty()) return@launch

            val needsBrowserUrlCheck = bindings.any { !it.targetUrlFilter.isNullOrBlank() }
            val currentBrowserUrl = if (needsBrowserUrlCheck) extractBrowserUrl(root) else null

            val matchedBinding = bindings.firstOrNull { binding ->
                val urlFilter = binding.targetUrlFilter?.trim().orEmpty()
                if (urlFilter.isEmpty()) {
                    true
                } else {
                    val normalizedFilter = normalizeUrlFilter(urlFilter)
                    !currentBrowserUrl.isNullOrBlank() &&
                        currentBrowserUrl.contains(normalizedFilter, ignoreCase = true)
                }
            } ?: return@launch

            val editableNodes = mutableListOf<AccessibilityNodeInfo>()
            collectEditableNodes(root, editableNodes)
            if (editableNodes.isEmpty()) return@launch

            val screenHasOtpContext = hasOtpScreenContext(root)
            val targetNodes = findOtpTargetNodes(
                nodes = editableNodes,
                hintRegex = matchedBinding.fieldHintRegex,
                screenHasOtpContext = screenHasOtpContext
            )
            if (targetNodes.isEmpty()) return@launch

            if (pendingFetch?.targetPackage == pkg) {
                pendingFetch = null
                updateServicePackageFilter(includeGoogleAuth = false)
            }

            val invalidErrorShown = hasInvalidOtpError(root)
            if (invalidErrorShown && pkg == lastFilledPackage) {
                val elapsedSinceFill = SystemClock.elapsedRealtime() - lastFilledAtMs
                if (elapsedSinceFill in RETRY_MIN_DELAY_MS..RETRY_WINDOW_MS) {
                    if (SystemClock.elapsedRealtime() - retryWindowStartMs > RETRY_WINDOW_MS) {
                        retryWindowStartMs = SystemClock.elapsedRealtime()
                        retryCountInWindow = 0
                    }
                    if (retryCountInWindow < MAX_RETRIES_PER_WINDOW) {
                        retryCountInWindow++
                        capturedOtpHolder.invalidateRule(matchedBinding.id, pkg)
                        lastFilledCode = null
                        triggerOnDemandAuthFetch(matchedBinding)
                        return@launch
                    }
                }
            }

            val code = capturedOtpHolder.getValidPinForRule(matchedBinding.id, pkg, PIN_FRESH_MS)
                ?: totpRepository.generateCodeForAccount(matchedBinding.accountId)

            if (code == null) {
                triggerOnDemandAuthFetch(matchedBinding)
                return@launch
            }

            if (pkg == lastFilledPackage && code == lastFilledCode &&
                SystemClock.elapsedRealtime() - lastFilledAtMs < COOLDOWN_MS
            ) {
                return@launch
            }

            val filled = applyCodeToNodes(targetNodes, code)
            if (filled) {
                lastFilledPackage = pkg
                lastFilledCode = code
                lastFilledAtMs = SystemClock.elapsedRealtime()
                bindingRepository.markBindingUsed(matchedBinding.id)

                if (matchedBinding.autoSubmit) {
                    tryClickSubmitButton(root)
                }
            }
        }
    }

    private fun closeGoogleAuthAndReturn(targetPackage: String) {
        serviceScope.launch {
            performGlobalAction(GLOBAL_ACTION_BACK)
            delay(250L)
            if (rootInActiveWindow?.packageName?.toString() == GOOGLE_AUTH_PACKAGE) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                delay(250L)
            }
            if (rootInActiveWindow?.packageName?.toString() == GOOGLE_AUTH_PACKAGE) {
                packageManager.getLaunchIntentForPackage(targetPackage)?.let { intent ->
                    intent.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION
                    )
                    startActivity(intent)
                }
            }
        }
    }

    private fun triggerOnDemandAuthFetch(binding: AppBinding) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFetchAttemptAtMs < FETCH_COOLDOWN_MS) return
        if (pendingFetch != null) return

        val launchIntent = packageManager.getLaunchIntentForPackage(GOOGLE_AUTH_PACKAGE) ?: return
        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_NO_ANIMATION or
                Intent.FLAG_ACTIVITY_NO_HISTORY or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
        )

        lastFetchAttemptAtMs = now
        pendingFetch = PendingFetch(
            ruleId = binding.id,
            targetPackage = binding.targetPackageName,
            authLabelFilter = binding.authLabelFilter,
            startedAtMs = now,
            phase = FetchPhase.FETCHING_FROM_AUTH
        )
        updateServicePackageFilter(includeGoogleAuth = true)
        startActivity(launchIntent)
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private fun extractBrowserUrl(root: AccessibilityNodeInfo): String? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            if (isAddressBarViewId(viewId)) {
                val urlText = node.text?.toString()?.trim()
                if (!urlText.isNullOrBlank()) return urlText
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun isAddressBarViewId(viewId: String): Boolean =
        viewId.contains("url_bar") ||
            viewId.contains("location_bar") ||
            viewId.contains("omnibox") ||
            viewId.contains("mozac_browser_toolbar_url_view") ||
            viewId.contains("address_bar")

    private fun normalizeUrlFilter(raw: String): String =
        raw.removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .trimEnd('/')

    private fun hasOtpScreenContext(root: AccessibilityNodeInfo): Boolean {
        val texts = mutableListOf<String>()
        collectVisibleTexts(root, texts)
        if (texts.isEmpty()) return false
        val joined = texts.joinToString(" ").lowercase()
        return OTP_CONTEXT_KEYWORDS.any { joined.contains(it) }
    }

    private fun hasInvalidOtpError(root: AccessibilityNodeInfo): Boolean {
        val texts = mutableListOf<String>()
        collectVisibleTexts(root, texts)
        if (texts.isEmpty()) return false
        val joined = texts.joinToString(" ").lowercase()
        return INVALID_OTP_KEYWORDS.any { joined.contains(it) }
    }

    private fun hasAnyReadableText(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        if (!node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()) return true
        for (i in 0 until node.childCount) {
            if (hasAnyReadableText(node.getChild(i))) return true
        }
        return false
    }

    private fun extractLabelPinPairs(root: AccessibilityNodeInfo): List<Pair<String, String>> {
        val tokens = mutableListOf<String>()
        collectVisibleTexts(root, tokens)
        if (tokens.isEmpty()) return emptyList()

        val pairs = mutableListOf<Pair<String, String>>()
        val recentLabels = ArrayDeque<String>()

        for (token in tokens) {
            if (OTP_REGEX.matches(token)) {
                val combinedLabel = recentLabels.joinToString(" ").trim()
                pairs.add(combinedLabel to token)
                recentLabels.clear()
            } else {
                if (recentLabels.size >= 3) {
                    recentLabels.removeFirst()
                }
                recentLabels.addLast(token)
            }
        }
        return pairs
    }

    private fun collectVisibleTexts(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null) return
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty()) {
            out.add(text)
        } else {
            val desc = node.contentDescription?.toString()?.trim()
            if (!desc.isNullOrEmpty()) {
                out.add(desc)
            }
        }
        for (i in 0 until node.childCount) {
            collectVisibleTexts(node.getChild(i), out)
        }
    }

    private fun collectEditableNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<AccessibilityNodeInfo>
    ) {
        if (node == null) return
        val viewId = node.viewIdResourceName?.lowercase().orEmpty()
        if (node.isEditable && node.isEnabled && node.isVisibleToUser &&
            !isAddressBarViewId(viewId) && !viewId.contains("search_box")
        ) {
            out.add(node)
        }
        for (i in 0 until node.childCount) {
            collectEditableNodes(node.getChild(i), out)
        }
    }

    private fun findOtpTargetNodes(
        nodes: List<AccessibilityNodeInfo>,
        hintRegex: String?,
        screenHasOtpContext: Boolean
    ): List<AccessibilityNodeInfo> {
        val singleCharBoxes = nodes.filter { it.maxTextLength == 1 }
        if (singleCharBoxes.size in 6..8) {
            return singleCharBoxes
        }

        val regex = hintRegex?.takeIf { it.isNotBlank() }?.let {
            runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull()
        }

        val singleNode = nodes.firstOrNull { node ->
            if (regex != null) {
                val meta = "${node.hintText ?: ""} ${node.viewIdResourceName ?: ""} ${node.contentDescription ?: ""}"
                regex.containsMatchIn(meta)
            } else {
                looksLikeOtpEditText(node)
            }
        } ?: if (screenHasOtpContext) {
            nodes.firstOrNull { it.isFocused } ?: nodes.singleOrNull()
        } else {
            null
        }

        return if (singleNode != null) listOf(singleNode) else emptyList()
    }

    private fun applyCodeToNodes(targetNodes: List<AccessibilityNodeInfo>, code: String): Boolean {
        if (targetNodes.size == code.length) {
            var allOk = true
            targetNodes.forEachIndexed { index, node ->
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, code[index].toString())
                }
                if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    allOk = false
                }
            }
            return allOk
        }

        val node = targetNodes.firstOrNull() ?: return false
        if (node.text?.toString() == code) return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, code)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun looksLikeOtpEditText(node: AccessibilityNodeInfo): Boolean {
        val meta = buildString {
            append(node.hintText ?: "").append(' ')
            append(node.viewIdResourceName ?: "").append(' ')
            append(node.contentDescription ?: "")
        }.lowercase()

        return meta.contains("otp") ||
            meta.contains("totp") ||
            meta.contains("2fa") ||
            meta.contains("pin") ||
            meta.contains("code") ||
            meta.contains("kode") ||
            meta.contains("verif") ||
            meta.contains("token") ||
            node.maxTextLength in 6..8
    }

    private fun tryClickSubmitButton(root: AccessibilityNodeInfo) {
        val keywords = listOf("verify", "verifikasi", "submit", "lanjut", "continue", "confirm", "konfirmasi", "ok")
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (current.isClickable && current.isEnabled && current.isVisibleToUser) {
                val label = "${current.text ?: ""} ${current.contentDescription ?: ""}".lowercase()
                if (keywords.any { label.contains(it) }) {
                    current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return
                }
            }
            for (i in 0 until current.childCount) {
                current.getChild(i)?.let { queue.add(it) }
            }
        }
    }

    private companion object {
        const val GOOGLE_AUTH_PACKAGE = "com.google.android.apps.authenticator2"
        const val INACTIVE_SENTINEL_PKG = "com.syngo.app.inactive"
        val OTP_REGEX = Regex("""^\d{3}\s?\d{3}$|^\d{6,8}$""")
        val OTP_CONTEXT_KEYWORDS = listOf(
            "otp", "2fa", "two-factor", "two step", "authenticator",
            "verification code", "kode verifikasi", "one-time",
            "security code", "kode keamanan", "6-digit", "6 digit",
            "enter code", "masukkan kode"
        )
        val INVALID_OTP_KEYWORDS = listOf(
            "invalid", "incorrect", "wrong", "expired", "tidak valid",
            "kode salah", "pin salah", "kedaluwarsa", "kadaluarsa",
            "try again", "coba lagi", "verification failed"
        )
        const val DEBOUNCE_MS = 100L
        const val CONTENT_DEBOUNCE_MS = 400L
        const val COOLDOWN_MS = 6_000L
        const val PIN_FRESH_MS = 20_000L
        const val FETCH_COOLDOWN_MS = 4_000L
        const val FETCH_TIMEOUT_MS = 6_000L
        const val RETRY_MIN_DELAY_MS = 2_500L
        const val RETRY_WINDOW_MS = 30_000L
        const val MAX_RETRIES_PER_WINDOW = 2
    }
}
