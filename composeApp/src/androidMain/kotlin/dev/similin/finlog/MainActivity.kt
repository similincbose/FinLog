package dev.similin.finlog

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import dev.similin.finlog.utils.image.AndroidImagePicker
import dev.similin.finlog.utils.image.DocumentScan
import org.koin.android.ext.android.inject
import java.io.File

class MainActivity : ComponentActivity() {

    private val imagePicker: AndroidImagePicker by inject()

    /** Set for the duration of a single document scanner launch. */
    private var onScanResult: ((DocumentScan) -> Unit)? = null

    /** Set for the duration of a single camera launch. */
    private var onCameraResult: ((Boolean) -> Unit)? = null

    /** Set for the duration of a single gallery launch. */
    private var onGalleryResult: ((Uri?) -> Unit)? = null

    private val scanDocument =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val uri = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
                ?.pages?.firstOrNull()?.imageUri
            finishScan(
                if (result.resultCode == RESULT_OK && uri != null) DocumentScan.Scanned(uri)
                else DocumentScan.Cancelled
            )
        }

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        onCameraResult?.invoke(success)
        onCameraResult = null
    }

    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        onGalleryResult?.invoke(uri)
        onGalleryResult = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // The picker lives in the DI graph but launching either flow needs an Activity
        imagePicker.documentScannerLauncher = ::launchDocumentScanner
        imagePicker.cameraLauncher = { destinationPath, onResult ->
            onCameraResult = onResult
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", File(destinationPath))
            takePicture.launch(uri)
        }
        imagePicker.galleryLauncher = { onResult ->
            onGalleryResult = onResult
            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        setContent { App() }
    }

    private fun launchDocumentScanner(onResult: (DocumentScan) -> Unit) {
        onScanResult = onResult
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setPageLimit(1)
            .setGalleryImportAllowed(false)
            .build()

        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
            .addOnSuccessListener { intentSender ->
                // The activity may have gone away while Play services was answering
                if (onScanResult != null) scanDocument.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener { finishScan(DocumentScan.Unavailable) }
    }

    private fun finishScan(scan: DocumentScan) {
        val callback = onScanResult
        onScanResult = null
        callback?.invoke(scan)
    }

    override fun onDestroy() {
        imagePicker.documentScannerLauncher = null
        onScanResult = null
        imagePicker.cameraLauncher = null
        imagePicker.galleryLauncher = null
        onCameraResult = null
        onGalleryResult = null
        super.onDestroy()
    }
}
