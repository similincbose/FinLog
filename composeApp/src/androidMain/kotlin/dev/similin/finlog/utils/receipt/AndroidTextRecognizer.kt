package dev.similin.finlog.utils.receipt

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dev.similin.finlog.data.models.RecognizedText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.hypot

class AndroidTextRecognizer : ReceiptTextRecognizer {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override suspend fun recognize(imagePath: String): Result<RecognizedText> {
        val image = withContext(Dispatchers.IO) { loadImage(imagePath) }
            ?: return Result.failure(IllegalStateException("Could not read image at $imagePath"))

        return process(image).map { visionText ->
            val fragments = visionText.textBlocks.flatMap { it.lines }.mapNotNull { it.toFragment() }
            val lines = ReceiptRowAssembler.assemble(fragments)
            RecognizedText(fullText = lines.joinToString("\n"), lines = lines)
        }
    }

    private suspend fun process(image: InputImage): Result<Text> = suspendCancellableCoroutine { continuation ->
        recognizer.process(image)
            .addOnSuccessListener { continuation.resume(Result.success(it)) }
            .addOnFailureListener { continuation.resume(Result.failure(it)) }
    }

    /**
     * Cameras usually save the sensor's sideways pixels plus an EXIF note saying
     * how to turn them. BitmapFactory ignores that note, so it's passed on to
     * ML Kit, which then reports positions for the upright image.
     */
    private fun loadImage(imagePath: String): InputImage? {
        val bitmap = decodeForOcr(imagePath) ?: return null
        val rotation = try {
            ExifInterface(imagePath).rotationDegrees
        } catch (_: IOException) {
            0
        }
        return InputImage.fromBitmap(bitmap, rotation)
    }

    /** Halves very large photos until just above [MIN_LONG_SIDE], saving memory without blurring small print. */
    private fun decodeForOcr(imagePath: String): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imagePath, options)
        val longSide = maxOf(options.outWidth, options.outHeight)
        if (longSide <= 0) return null

        var sampleSize = 1
        while (longSide / (sampleSize * 2) >= MIN_LONG_SIDE) sampleSize *= 2
        return BitmapFactory.decodeFile(imagePath, BitmapFactory.Options().apply { inSampleSize = sampleSize })
    }

    /** Corner points run clockwise from the text's own top-left, so they carry tilt that the bounding box loses. */
    private fun Text.Line.toFragment(): TextFragment? {
        val corners = cornerPoints?.takeIf { it.size == 4 } ?: return null
        val (topLeft, topRight, _, bottomLeft) = corners
        val dx = (topRight.x - topLeft.x).toDouble()
        val dy = (topRight.y - topLeft.y).toDouble()
        return TextFragment(
            text = text,
            centerX = corners.sumOf { it.x } / 4.0,
            centerY = corners.sumOf { it.y } / 4.0,
            width = hypot(dx, dy),
            height = hypot((bottomLeft.x - topLeft.x).toDouble(), (bottomLeft.y - topLeft.y).toDouble()),
            angleDegrees = Math.toDegrees(atan2(dy, dx))
        )
    }

    private companion object {
        /** Fine print on a long receipt needs about this many pixels to stay legible to ML Kit. */
        const val MIN_LONG_SIDE = 2400
    }
}
