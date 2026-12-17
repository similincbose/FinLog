package dev.similin.finlog.ui.receiptscan

import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.Events
import dev.similin.finlog.analytics.NoAnalytics
import dev.similin.finlog.analytics.Params
import dev.similin.finlog.analytics.Results
import dev.similin.finlog.analytics.Sources
import dev.similin.finlog.analytics.log
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import dev.similin.finlog.data.backup.ReceiptPhotos
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.utils.image.ImagePicker
import dev.similin.finlog.utils.receipt.PendingReceiptHolder
import dev.similin.finlog.utils.receipt.ReceiptParser
import dev.similin.finlog.utils.receipt.ReceiptTextRecognizer
import dev.similin.finlog.utils.receipt.ScannedReceipt

class ScanReceiptViewModel(
    private val imagePicker: ImagePicker,
    private val textRecognizer: ReceiptTextRecognizer,
    private val pendingReceiptHolder: PendingReceiptHolder,
    private val photos: ReceiptPhotos,
    private val prefs: AppPreference,
    private val analytics: Analytics = NoAnalytics
) : ViewModel() {

    enum class Step { READY, PROCESSING }

    data class ScanReceiptUiState(
        val step: Step = Step.READY,
        val errorMessage: String? = null,
        val readyToReview: Boolean = false
    )

    var uiState = mutableStateOf(ScanReceiptUiState())
        private set

    fun onTakePhotoClick() = runPickerThenProcess(Sources.CAMERA) { imagePicker.captureFromCamera() }

    fun onChooseFromGalleryClick() = runPickerThenProcess(Sources.GALLERY) { imagePicker.pickFromGallery() }

    fun dismissError() {
        uiState.value = uiState.value.copy(step = Step.READY, errorMessage = null)
    }

    private fun runPickerThenProcess(source: String, pick: suspend () -> String?) {
        viewModelScope.launch {
            val imagePath = pick()
            if (imagePath == null) {
                analytics.log(Events.RECEIPT_SCANNED, Params.RESULT to Results.CANCELLED, Params.SOURCE to source)
                return@launch
            }
            uiState.value = uiState.value.copy(step = Step.PROCESSING, errorMessage = null)

            textRecognizer.recognize(imagePath)
                .onSuccess { recognized ->
                    val parsed = ReceiptParser.parse(recognized, prefs.currencyCode)
                    analytics.log(
                        Events.RECEIPT_SCANNED,
                        Params.RESULT to if (parsed.total == null) Results.EMPTY else Results.DONE, Params.SOURCE to source,
                        Params.COUNT to parsed.lineItems.size, Params.UNCERTAIN to parsed.uncertainFields.size
                    )
                    pendingReceiptHolder.set(ScannedReceipt(imagePath, parsed))
                    uiState.value = uiState.value.copy(step = Step.READY, readyToReview = true)
                }
                .onFailure { error ->
                    runCatching { photos.delete(imagePath) }
                    analytics.log(Events.RECEIPT_SCANNED, Params.RESULT to Results.FAILED, Params.SOURCE to source)
                    analytics.recordError(Sources.RECEIPT, error)
                    uiState.value = uiState.value.copy(
                        step = Step.READY,
                        errorMessage = "Couldn't read this receipt. You can enter the details manually instead."
                    )
                }
        }
    }
}
