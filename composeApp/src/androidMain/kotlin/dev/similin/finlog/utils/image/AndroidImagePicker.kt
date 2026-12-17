package dev.similin.finlog.utils.image

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

/** How an attempt to use the document scanner ended. */
sealed interface DocumentScan {
    data class Scanned(val uri: Uri) : DocumentScan
    data object Cancelled : DocumentScan
    /** No Play services, too little memory, or the scanner couldn't be downloaded. */
    data object Unavailable : DocumentScan
}

class AndroidImagePicker(private val context: Context) : ImagePicker {

    /** Set by MainActivity: launches the document scanner, which crops and flattens the receipt. */
    var documentScannerLauncher: ((onResult: (DocumentScan) -> Unit) -> Unit)? = null

    /** Set by MainActivity: launches the camera writing into the given file, reports whether a photo was saved. */
    var cameraLauncher: ((destinationPath: String, onResult: (Boolean) -> Unit) -> Unit)? = null

    /** Set by MainActivity: launches the system photo picker, reports the chosen image (or null if cancelled). */
    var galleryLauncher: ((onResult: (Uri?) -> Unit) -> Unit)? = null

    /** Prefers the document scanner, falling back to the plain camera on devices that can't run it. */
    override suspend fun captureFromCamera(): String? =
        when (val scan = scanDocument()) {
            is DocumentScan.Scanned -> copyToReceiptFile(scan.uri)
            DocumentScan.Cancelled -> null
            DocumentScan.Unavailable -> takePhoto()
        }

    private suspend fun scanDocument(): DocumentScan {
        val launcher = documentScannerLauncher ?: return DocumentScan.Unavailable
        return suspendCancellableCoroutine { continuation ->
            launcher { continuation.resume(it) }
        }
    }

    private suspend fun takePhoto(): String? {
        val launcher = cameraLauncher ?: return null
        val file = newReceiptFile()
        return suspendCancellableCoroutine { continuation ->
            launcher(file.absolutePath) { success ->
                if (!success) file.delete()
                continuation.resume(if (success) file.absolutePath else null)
            }
        }
    }

    override suspend fun pickFromGallery(): String? {
        val launcher = galleryLauncher ?: return null
        val uri = suspendCancellableCoroutine<Uri?> { continuation ->
            launcher { continuation.resume(it) }
        } ?: return null
        return copyToReceiptFile(uri)
    }

    private fun newReceiptFile(): File {
        val dir = File(context.filesDir, "receipts").apply { mkdirs() }
        return File(dir, "receipt_${System.currentTimeMillis()}.jpg")
    }

    private fun copyToReceiptFile(uri: Uri): String? {
        val file = newReceiptFile()
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(file).use { output -> input.copyTo(output) }
            } ?: return null
            file.absolutePath
        } catch (_: Exception) {
            file.delete()
            null
        }
    }
}
