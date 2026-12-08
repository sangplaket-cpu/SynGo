package com.syngo.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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
    private var activePackages: Set<String> = emptySet()

    private var clipboardManager: ClipboardManager? = null
    private var lastFilledPackage: String? = null
    private var lastFilledCode: String? = null
    private var lastFilledAtMs: Long = 0L
    private var lastEventProcessedAtMs: Long = 0L

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        val clip = clipboardManager?.primaryClip ?: return@OnPrimaryClipChangedListener
        if (clip.itemCount > 0) {
            val text = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
            val trimmed = text.trim()
            if (OTP_REGEX.matches(trimmed)) {
                capturedOtpHolder.updateFromRawText(trimmed, "Clipboard")
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipListener)

        serviceScope.launch {
            bindingRepository.observeAllActivePackageNames().collectLatest { pkgs ->
                activePackages = pkgs
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastEventProcessedAtMs < DEBOUNCE_MS) return

        // Mode 1: User is inside Google Authenticator -> read & capture PIN
        if (pkg == GOOGLE_AUTH_PACKAGE) {
            lastEventProcessedAtMs = now
            val root = rootInActiveWindow ?: return
            val foundPin = findOtpTextInWindow(root)
            if (foundPin != null) {
                val captured = capturedOtpHolder.updateFromRawText(foundPin, "Google Authenticator")
                if (captured != null) {
                    copyToClipboardSilently(captured)
                }
            }
            return
        }

        // Mode 2: User is inside a bound target app -> auto-paste captured PIN (or local TOTP fallback)
        if (!activePackages.contains(pkg)) return
        lastEventProcessedAtMs = now

        val root = rootInActiveWindow ?: return

        serviceScope.launch {
            val bindings = bindingRepository.getActiveBindingsForPackage(pkg)
                .filter { it.inputMode == InputMode.ACCESSIBILITY || it.inputMode == InputMode.BOTH }
            val binding = bindings.firstOrNull() ?: return@launch

            val code = capturedOtpHolder.getValidPin()
                ?: totpRepository.generateCodeForAccount(binding.accountId)
                ?: return@launch

            if (pkg == lastFilledPackage && code == lastFilledCode &&
                SystemClock.elapsedRealtime() - lastFilledAtMs < COOLDOWN_MS
            ) {
                return@launch
            }

            val editableNodes = mutableListOf<AccessibilityNodeInfo>()
            collectEditableNodes(root, editableNodes)
            if (editableNodes.isEmpty()) return@launch

            val filled = injectCodeIntoNodes(editableNodes, code, binding.fieldHintRegex)
            if (filled) {
                lastFilledPackage = pkg
                lastFilledCode = code
                lastFilledAtMs = SystemClock.elapsedRealtime()
                bindingRepository.markBindingUsed(binding.id)

                if (binding.autoSubmit) {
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

    private fun findOtpTextInWindow(node: AccessibilityNodeInfo?): String? {
        if (node == null) return null
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty() && OTP_REGEX.matches(text)) {
            return text
        }
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrEmpty() && OTP_REGEX.matches(desc)) {
            return desc
        }
        for (i in 0 until node.childCount) {
            val found = findOtpTextInWindow(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun copyToClipboardSilently(pin: String) {
        val current = clipboardManager?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()?.filter { it.isDigit() }
        if (current != pin) {
            clipboardManager?.setPrimaryClip(ClipData.newPlainText("SynGO PIN", pin))
        }
    }

    private fun collectEditableNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<AccessibilityNodeInfo>
    ) {
        if (node == null) return
        if (node.isEditable && node.isEnabled && node.isVisibleToUser) {
            out.add(node)
        }
        for (i in 0 until node.childCount) {
            collectEditableNodes(node.getChild(i), out)
        }
    }

    private fun injectCodeIntoNodes(
        nodes: List<AccessibilityNodeInfo>,
        code: String,
        hintRegex: String?
    ): Boolean {
        val regex = hintRegex?.takeIf { it.isNotBlank() }?.let { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }

        // Case 1: Split-box OTP (e.g., 6 separate 1-char EditText boxes)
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

        // Case 2: Single OTP EditText
        val targetNode = nodes.firstOrNull { node ->
            if (regex != null) {
                val meta = "${node.hintText ?: ""} ${node.viewIdResourceName ?: ""} ${node.contentDescription ?: ""}"
                regex.containsMatchIn(meta)
            } else {
                looksLikeOtpEditText(node)
            }
        } ?: nodes.singleOrNull() ?: return false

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
            meta.contains("pin") ||
            meta.contains("code") ||
            meta.contains("kode") ||
            meta.contains("verif") ||
            meta.contains("token") ||
            node.maxTextLength in 4..8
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
        const val DEBOUNCE_MS = 150L
        const val COOLDOWN_MS = 5_000L
    }
}
