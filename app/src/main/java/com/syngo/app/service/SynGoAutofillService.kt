package com.syngo.app.service

import android.app.assist.AssistStructure
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import com.syngo.domain.model.InputMode
import com.syngo.domain.repository.BindingRepository
import com.syngo.domain.repository.TotpRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class SynGoAutofillService : AutofillService() {

    @Inject lateinit var bindingRepository: BindingRepository
    @Inject lateinit var totpRepository: TotpRepository
    @Inject lateinit var capturedOtpHolder: CapturedOtpHolder

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        val structure = request.fillContexts.lastOrNull()?.structure
        if (structure == null) {
            callback.onSuccess(null)
            return
        }

        val targetPackage = structure.activityComponent?.packageName
        if (targetPackage.isNullOrBlank() || targetPackage == packageName) {
            callback.onSuccess(null)
            return
        }

        val otpFieldIds = mutableListOf<AutofillId>()
        for (i in 0 until structure.windowNodeCount) {
            collectOtpAutofillIds(structure.getWindowNodeAt(i).rootViewNode, otpFieldIds)
        }

        if (otpFieldIds.isEmpty()) {
            callback.onSuccess(null)
            return
        }

        val job = serviceScope.launch {
            val bindings = bindingRepository.getActiveBindingsForPackage(targetPackage)
                .filter { it.inputMode == InputMode.AUTOFILL || it.inputMode == InputMode.BOTH }

            val responseBuilder = FillResponse.Builder()
            var addedDatasets = 0

            val capturedPin = capturedOtpHolder.getValidPinForPackage(targetPackage)
                ?: capturedOtpHolder.getValidPin()
            if (capturedPin != null) {
                val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                    setTextViewText(android.R.id.text1, "SynGO Paste: $capturedPin")
                }
                val datasetBuilder = Dataset.Builder(presentation)
                if (otpFieldIds.size == capturedPin.length) {
                    otpFieldIds.forEachIndexed { idx, id ->
                        datasetBuilder.setValue(id, AutofillValue.forText(capturedPin[idx].toString()))
                    }
                } else {
                    datasetBuilder.setValue(otpFieldIds.first(), AutofillValue.forText(capturedPin))
                }
                responseBuilder.addDataset(datasetBuilder.build())
                addedDatasets++
            }

            for (binding in bindings) {
                val code = totpRepository.generateCodeForAccount(binding.accountId) ?: continue
                val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                    setTextViewText(android.R.id.text1, "SynGO OTP: $code")
                }

                val datasetBuilder = Dataset.Builder(presentation)
                if (otpFieldIds.size == code.length) {
                    otpFieldIds.forEachIndexed { idx, id ->
                        datasetBuilder.setValue(id, AutofillValue.forText(code[idx].toString()))
                    }
                } else {
                    datasetBuilder.setValue(otpFieldIds.first(), AutofillValue.forText(code))
                }
                responseBuilder.addDataset(datasetBuilder.build())
                addedDatasets++
            }

            callback.onSuccess(if (addedDatasets > 0) responseBuilder.build() else null)
        }

        cancellationSignal.setOnCancelListener { job.cancel() }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        callback.onSuccess()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private fun collectOtpAutofillIds(node: AssistStructure.ViewNode, out: MutableList<AutofillId>) {
        val autofillId = node.autofillId
        val isEditable = node.className?.contains("EditText", ignoreCase = true) == true ||
            node.htmlInfo?.tag.equals("input", ignoreCase = true)

        if (autofillId != null && isEditable && looksLikeOtpNode(node)) {
            out.add(autofillId)
        }
        for (i in 0 until node.childCount) {
            collectOtpAutofillIds(node.getChildAt(i), out)
        }
    }

    private fun looksLikeOtpNode(node: AssistStructure.ViewNode): Boolean {
        val hints = buildString {
            node.autofillHints?.forEach { append(it).append(' ') }
            node.hint?.let { append(it).append(' ') }
            node.idEntry?.let { append(it).append(' ') }
            node.contentDescription?.let { append(it) }
        }.lowercase()

        if (hints.contains("2faappotp") ||
            hints.contains("otp") ||
            hints.contains("totp") ||
            hints.contains("pin") ||
            hints.contains("code") ||
            hints.contains("verif")
        ) {
            return true
        }
        return node.maxTextLength in 1..8
    }
}
