package com.runmoni.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.runmoni.app.domain.Treadmill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.math.max

internal object TreadmillReader {
    suspend fun load(context: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val longest = max(info.size.width, info.size.height)
            require(longest in 1..32000)
            val scale = minOf(1.0, 1920.0 / longest)
            decoder.setTargetSize(max(1,(info.size.width * scale).toInt()),max(1,(info.size.height * scale).toInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    data class Detection(val result: Treadmill.Reading, val regions: Map<String, Rect>, val rawTime: String? = null)

    suspend fun recognize(photo: Bitmap): Treadmill.Reading = detect(photo).result

    suspend fun detect(photo: Bitmap): Detection = withContext(Dispatchers.Default) {
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        suspend fun parse(image: Bitmap): Detection {
            val text = client.process(InputImage.fromBitmap(image,0)).await()
            // ML Kit often returns each console column as a separate block.
            val rows = mutableListOf<MutableList<com.google.mlkit.vision.text.Text.Line>>()
            for (line in text.textBlocks.flatMap { it.lines }.sortedBy { it.boundingBox?.centerY() }) {
                val box = line.boundingBox ?: continue
                val previous = rows.lastOrNull()?.firstOrNull()?.boundingBox
                if (previous == null || box.centerY() - previous.centerY() > max(box.height(),previous.height()) * .55)
                    rows.add(mutableListOf())
                rows.last().add(line)
            }
            val ordered = rows.map { row -> row.sortedBy { it.boundingBox?.left } }
            // A missing column cannot shift values onto the adjacent header.
            // Insert a separator where header/value rows do not overlap.
            val lines = buildList {
                ordered.forEachIndexed { index, row ->
                    val above = ordered.getOrNull(index - 1)
                    if (above != null && (above.size != row.size || above.zip(row).any { (label, value) ->
                            val a = requireNotNull(label.boundingBox)
                            val b = requireNotNull(value.boundingBox)
                            a.right <= b.left || b.right <= a.left || b.top - a.bottom > max(a.height(), b.height()) * 3
                        })) add("")
                    add(row.joinToString(" ") { it.text })
                }
            }
            val reading = Treadmill.read(lines)
            val elements = ordered.flatten().flatMap { it.elements }
            val regions = mutableMapOf<String, Rect>()
            for (key in listOfNotNull(reading.time, reading.distance, reading.calories, reading.heart, reading.incline)) {
                val matches = elements.filter {
                    val raw = it.text.replace(',', '.').trimEnd { ch -> ch.isLetter() || ch == '%' }
                    raw == key || (':' in key && Treadmill.seconds(raw) == Treadmill.seconds(key))
                }
                matches.singleOrNull()?.boundingBox?.let { regions[key] = Rect(it) }
            }
            return Detection(reading, regions, Treadmill.sourceTime(lines, reading.time))
        }
        try {
            val original = parse(photo)
            if (original.result.distance != null && original.result.time != null) return@withContext original
            // A bright red or green LED can be almost black after ordinary grayscale conversion.
            val mono = Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888)
            val row = IntArray(photo.width)
            for (y in 0 until photo.height) {
                photo.getPixels(row,0,row.size,0,y,row.size,1)
                for (x in row.indices) {
                    val c = row[x]
                    val intensity = maxOf(Color.red(c),Color.green(c),Color.blue(c))
                    val v = 255 - ((intensity - 65) * 2).coerceIn(0,255)
                    row[x] = Color.rgb(v,v,v)
                }
                mono.setPixels(row,0,row.size,0,y,row.size,1)
            }
            val contrasted = parse(mono)
            val result = Treadmill.reconcile(original.result, contrasted.result)
            Detection(result, contrasted.regions + original.regions,
                (original.rawTime ?: contrasted.rawTime).takeIf { result.time != null })
        } finally {
            client.close()
        }
    }
}
