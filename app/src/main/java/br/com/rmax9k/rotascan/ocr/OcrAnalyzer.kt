package br.com.rmax9k.rotascan.ocr

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class OcrAnalyzer(
    private val isPaused: () -> Boolean,
    private val onAddressLocked: (ParsedAddress) -> Unit
) : ImageAnalysis.Analyzer {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val consensus = FrameConsensus(requiredHits = 3)
    private var lastAnalyzedTime = 0L

    fun resetConsensus() {
        consensus.reset()
    }

    override fun analyze(imageProxy: ImageProxy) {
        val now = System.currentTimeMillis()
        if (isPaused() || now - lastAnalyzedTime < 250L) {
            imageProxy.close()
            return
        }
        lastAnalyzedTime = now

        val rotation = imageProxy.imageInfo.rotationDegrees
        val croppedBitmap = try {
            val rawBitmap = imageProxy.toBitmap()
            val rotated = if (rotation != 0) {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                val r = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
                rawBitmap.recycle()
                r
            } else {
                rawBitmap
            }

            // Recorte real da faixa central (ROI) antes de enviar ao ML Kit
            val left = (rotated.width * 0.05f).toInt().coerceAtLeast(0)
            val top = (rotated.height * 0.22f).toInt().coerceAtLeast(0)
            val width = (rotated.width * 0.90f).toInt().coerceAtMost(rotated.width - left)
            val height = (rotated.height * 0.56f).toInt().coerceAtMost(rotated.height - top)

            val crop = Bitmap.createBitmap(rotated, left, top, width, height)
            rotated.recycle()
            crop
        } catch (_: Exception) {
            imageProxy.close()
            return
        }

        val inputImage = InputImage.fromBitmap(croppedBitmap, 0)
        recognizer.process(inputImage)
            .addOnSuccessListener { visionText ->
                if (!isPaused() && visionText.text.isNotBlank()) {
                    val orderedText = visionText.textBlocks
                        .flatMap { it.lines }
                        .sortedBy { it.boundingBox?.top ?: 0 }
                        .joinToString("\n") { it.text.trim() }

                    val parsed = AddressParser.parse(orderedText)
                    if (consensus.evaluate(parsed)) {
                        consensus.reset()
                        onAddressLocked(parsed)
                    }
                }
            }
            .addOnCompleteListener {
                croppedBitmap.recycle()
                imageProxy.close()
            }
    }
}
