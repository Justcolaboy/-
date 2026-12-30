package com.justcolaboy.boardnote

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.justcolaboy.boardnote.data.PpOcrExecutor
import com.justcolaboy.boardnote.data.RecognitionOutcome
import com.justcolaboy.boardnote.data.RecognitionRequest
import com.justcolaboy.boardnote.data.RecognitionSource
import com.justcolaboy.boardnote.data.analyzeBoardCapture
import com.justcolaboy.boardnote.util.ImageLoader
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test

class HeldOutOcrComparisonTest {
    @Test fun compareFineTextOnFrozenPhotos(): Unit = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("heldoutOcr") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixtures = listOf(
            Triple("classroom-19", 1440 to 586, listOf(0, 18, 1439, 18, 1439, 570, 0, 570)),
            Triple("classroom-15", 1244 to 1000, listOf(6, 138, 1243, 220, 1243, 797, 6, 810))
        )
        val baseline = PpOcrExecutor(context, improveDetailedOcr = false)
        val candidate = PpOcrExecutor(context)
        val selectedFixture = arguments.getString("heldoutBoard")
        val selectedFixtures = fixtures.filter { selectedFixture == null || it.first == selectedFixture }
        check(selectedFixtures.isNotEmpty()) { "Unknown held-out board" }
        for ((id, preview, corners) in selectedFixtures) {
            val file = File(context.cacheDir, "heldout-ocr-input-$id.png")
            check(file.isFile) { "Missing frozen photo ${file.name}" }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            val quad = corners.mapIndexed { index, value ->
                if (index % 2 == 0) value * bounds.outWidth.toFloat() / preview.first
                else value * bounds.outHeight.toFloat() / preview.second
            }
            val request = RecognitionRequest(
                RecognitionSource(id, file.name, ""), Uri.fromFile(file), quad, detailMode = true
            )
            val audit = JSONObject().put("image", id)
            for ((label, executor) in listOf("before" to baseline, "after" to candidate)) {
                val start = SystemClock.elapsedRealtime()
                val result = executor.execute(request)
                check(result is RecognitionOutcome.Success) { "$id $label: $result" }
                audit.put(label, JSONObject(result.rawJson).getJSONArray("blocks"))
                val elapsed = SystemClock.elapsedRealtime() - start
                audit.put("${label}_ms", elapsed)
                Log.i("HeldOutOcr", "$id $label completed in $elapsed ms")
            }
            val image = checkNotNull(ImageLoader.load(context, request.imageUri))
            val assessment = try {
                analyzeBoardCapture(image)
            } finally {
                image.bitmap.recycle()
            }
            val quality = assessment.quality(quad)
            audit.put("capture", JSONObject().apply {
                put("auto_quad", assessment.suggestedQuad?.let { JSONArray(it) } ?: JSONObject.NULL)
                put("fixed_quad", JSONArray(quad))
                put("blur", quality.isBlurry)
                put("glare", quality.hasGlare)
            })
            val output = File(context.cacheDir, "heldout-ocr-comparison-$id.json")
            output.writeText(audit.toString())
            assessment.suggestedQuad?.takeIf { arguments.getString("heldoutAuto") == "true" }?.let { selected ->
                val result = candidate.execute(request.copy(quad = selected))
                check(result is RecognitionOutcome.Success) { "$id automatic selection: $result" }
                audit.put("auto", JSONObject(result.rawJson).getJSONArray("blocks"))
                output.writeText(audit.toString())
            }
        }
    }
}
