package com.vibecomics.app.net

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.vibecomics.app.core.Bubble
import com.vibecomics.app.core.OcrBlock
import com.vibecomics.app.core.Prefs
import com.vibecomics.app.core.logd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device OCR (ML Kit bundled models — no Play Services needed) plus
 * language identification and batch bubble translation.
 *
 * Scripts: Latin (English, Persian is NOT covered by ML Kit Latin —
 * Persian comics fall back to manual/none) and Japanese (manga).
 */
object Ocr {

    /** recognition mode: "auto" (latin + japanese), "latin", "japanese" */
    var mode: String = "auto"

    private val latinRec: TextRecognizer by lazy {
        TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val jpRec: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val langId by lazy { LanguageIdentification.getClient() }

    private suspend fun <T> com.google.android.gms.tasks.Task<T>.await(): T =
        suspendCancellableCoroutine { cont ->
            addOnSuccessListener { r -> if (!cont.isCancelled) cont.resume(r) }
            addOnFailureListener { e -> if (!cont.isCancelled) cont.resumeWithException(e) }
        }

    /** Run OCR on a page bitmap; returns text blocks in bitmap coordinates. */
    suspend fun recognize(bitmap: Bitmap): List<OcrBlock> = withContext(Dispatchers.Default) {
        val out = ArrayList<OcrBlock>()
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            if (mode == "auto" || mode == "latin") {
                out += blocksOf(latinRec.process(image).await())
            }
            if (mode == "auto" || mode == "japanese") {
                val jp = blocksOf(jpRec.process(image).await())
                // keep japanese blocks that don't duplicate latin ones
                for (b in jp) {
                    val dup = out.any { overlap(it, b) > 0.45f }
                    if (!dup) out.add(b)
                }
            }
        } catch (t: Throwable) {
            logd("ocr failed: $t")
        }
        out.filter { it.text.length >= 2 }
            .sortedByDescending { it.width * it.height }
    }

    private fun blocksOf(text: Text): List<OcrBlock> {
        val out = ArrayList<OcrBlock>()
        for (block in text.textBlocks) {
            val box = block.boundingBox ?: continue
            out.add(
                OcrBlock(
                    text = block.text.trim(),
                    left = box.left.toFloat(), top = box.top.toFloat(),
                    right = box.right.toFloat(), bottom = box.bottom.toFloat(),
                    lang = ""
                )
            )
        }
        return out
    }

    private fun overlap(a: OcrBlock, b: OcrBlock): Float {
        val ix = maxOf(0f, minOf(a.right, b.right) - maxOf(a.left, b.left))
        val iy = maxOf(0f, minOf(a.bottom, b.bottom) - maxOf(a.top, b.top))
        val inter = ix * iy
        val area = (a.width * a.height) + (b.width * b.height) - inter
        return if (area <= 0f) 0f else inter / area
    }

    /** Detect ISO language of [text] (e.g. "en", "ja", "fa"); "unknown" if unsure. */
    suspend fun detectLanguage(text: String): String = withContext(Dispatchers.IO) {
        try {
            langId.identifyLanguage(text).await().ifBlank { "unknown" }
        } catch (t: Throwable) { "unknown" }
    }

    /**
     * Translate a list of OCR blocks into bubbles (cached per block).
     * Source language: detected once from the largest block.
     */
    suspend fun toBubbles(blocks: List<OcrBlock>): List<Bubble> = withContext(Dispatchers.IO) {
        if (blocks.isEmpty()) return@withContext emptyList()
        val sample = blocks.maxByOrNull { it.text.length }?.text ?: ""
        val detected = detectLanguage(sample)
        val from = if (detected == "unknown" || detected == Prefs.translateTarget) "" else detected
        blocks.mapNotNull { b ->
            try {
                val t = Translate.translate(b.text, from, Prefs.translateTarget)
                if (t.isBlank()) null else Bubble(b, t)
            } catch (t: Throwable) {
                logd("bubble translate failed: $t")
                null
            }
        }
    }
}
