package com.syngo.app.service

import android.accessibilityservice.AccessibilityService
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

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var activePackages: Set<String> = emptySet()

    private var lastFilledPackage: String? = null
    private var lastFilledCode: String? = null
    private var lastFilledAtMs: Long = 0L
    private var lastEventProcessedAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceScope.launch {
            bindingRepository.observeAllActivePackageNames().collectLatest { pkgs ->
                activePackages = pkgs
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return

        // O(1) package filter (R-ACC-02)
        if (!activePackages.contains(pkg)) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastEventProcessedAtMs < DEBOUNCE_MS) return
        lastEventProcessedAtMs = now

        val root = rootInActiveWindow ?: return

        serviceScope.launch {
            val bindings = bindingRepository.getActiveBindingsForPackage(pkg)
                .filter { it.inputMode == InputMode.ACCESSIBILITY || it.inputMode == InputMode.BOTH }
            val binding = bindings.firstOrNull() ?: return@launch

            val code = totpRepository.generateCodeForAccount(binding.accountId) ?: return@launch

            // Anti-loop cooldown guard (R-ACC-04)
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
        serviceScope.cancel()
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
                val meta = "${node.hintText.orEmpty()} ${node.viewIdResourceName.orEmpty()} ${node.contentDescription.orEmpty()}"
                regex.containsMatchIn(meta)
            } else {
                looksLikeOtpEditText(node)
            }
        } ?: nodes.singleOrNull() ?: return false

        // Skip if already filled with current code
        if (targetNode.text?.toString() == code) return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, code)
        }
        return targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun looksLikeOtpEditText(node: AccessibilityNodeInfo): Boolean {
        val meta = buildString {
            append(node.hintText.orEmpty()).append(' ')
            append(node.viewIdResourceName.orEmpty()).append(' ')
            append(node.contentDescription.orEmpty())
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
                val label = "${current.text.orEmpty()} ${current.contentDescription.orEmpty()}".lowercase()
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
        const val DEBOUNCE_MS = 150L
        const val COOLDOWN_MS = 5_000L
    }
}
