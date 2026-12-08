package com.syngo.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipboardManager
import android.content.Context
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

    private var clipboardManager: ClipboardManager? = null
    private var lastFilledPackage: String? = null
    private var lastFilledCode: String? = null
    private var lastFilledAtMs: Long = 0L
    private var lastEventProcessedAtMs: Long = 0L

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        val clip = clipboardManager?.primaryClip ?: return@OnPrimaryClipChangedListener
        if (clip.itemCount > 0) {
            val text = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty().trim()
            if (OTP_REGEX.matches(text)) {
                capturedOtpHolder.updateFromRawText(text, "Clipboard")
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipListener)

        serviceScope.launch {
            bindingRepository.observeAllEnabledBindings().collectLatest { rules ->
                activeRules = rules
                activePackages = rules.map { it.targetPackageName }.toSet()
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastEventProcessedAtMs < DEBOUNCE_MS) return

        // Mode 1: Inside Google Authenticator -> extract (label, pin) pairs and filter by allowed rules
        if (pkg == GOOGLE_AUTH_PACKAGE) {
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
            if (rules.isEmpty()) return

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
                    }
                }
            }
            return
        }

        // Mode 2: Inside a bound target app -> verify browser URL (if set) AND verify OTP is needed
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

            val allowWildcardClipboard = matchedBinding.authLabelFilter.trim() == "*" ||
                matchedBinding.authLabelFilter.isBlank()

            val code = capturedOtpHolder.getValidPinForRule(matchedBinding.id, pkg)
                ?: totpRepository.generateCodeForAccount(matchedBinding.accountId)
                ?: (if (allowWildcardClipboard) capturedOtpHolder.getValidPin() else null)
                ?: return@launch

            if (pkg == lastFilledPackage && code == lastFilledCode &&
                SystemClock.elapsedRealtime() - lastFilledAtMs < COOLDOWN_MS
            ) {
                return@launch
            }

            val editableNodes = mutableListOf<AccessibilityNodeInfo>()
            collectEditableNodes(root, editableNodes)
            if (editableNodes.isEmpty()) return@launch

            val screenHasOtpContext = hasOtpScreenContext(root)
            val filled = injectCodeIntoNodes(
                nodes = editableNodes,
                code = code,
                hintRegex = matchedBinding.fieldHintRegex,
                screenHasOtpContext = screenHasOtpContext
            )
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

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        super.onDestroy()
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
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
        // Never treat a browser's URL bar or search bar as an OTP input field
        if (node.isEditable && node.isEnabled && node.isVisibleToUser &&
            !isAddressBarViewId(viewId) && !viewId.contains("search_box")
        ) {
            out.add(node)
        }
        for (i in 0 until node.childCount) {
            collectEditableNodes(node.getChild(i), out)
        }
    }

    private fun injectCodeIntoNodes(
        nodes: List<AccessibilityNodeInfo>,
        code: String,
        hintRegex: String?,
        screenHasOtpContext: Boolean
    ): Boolean {
        val regex = hintRegex?.takeIf { it.isNotBlank() }?.let { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }

        // Case 1: Split-box OTP (e.g. 6 separate 1-char boxes)
        val singleCharBoxes = nodes.filter { it.maxTextLength == 1 }
        if (singleCharBoxes.size == code.length) {
            var allOk = true
            singleCharBoxes.forEachIndexed { index, node ->
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, code[index].toString())
                }
                if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    allOk = false
                }
            }
            return allOk
        }

        // Case 2: Single OTP EditText (only when field explicitly looks like OTP or screen has OTP context)
        val targetNode = nodes.firstOrNull { node ->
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
        } ?: return false

        if (targetNode.text?.toString() == code) return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, code)
        }
        return targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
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
        val OTP_REGEX = Regex("""^\d{3}\s?\d{3}$|^\d{6,8}$""")
        val OTP_CONTEXT_KEYWORDS = listOf(
            "otp", "2fa", "two-factor", "two step", "authenticator",
            "verification code", "kode verifikasi", "one-time",
            "security code", "kode keamanan", "6-digit", "6 digit",
            "enter code", "masukkan kode"
        )
        const val DEBOUNCE_MS = 150L
        const val COOLDOWN_MS = 5_000L
    }
}
