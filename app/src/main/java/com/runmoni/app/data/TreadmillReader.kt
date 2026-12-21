package com.runmoni.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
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

    suspend fun recognize(photo: Bitmap): Treadmill.Reading = withContext(Dispatchers.Default) {
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        suspend fun parse(image: Bitmap): Treadmill.Reading {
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
            val aligned = Treadmill.read(rows.map { row ->
                row.sortedBy { it.boundingBox?.left }.joinToString(" ") { it.text }
            })
            val blocks = Treadmill.read(text.text.lines())
            return if (aligned.count >= blocks.count) aligned else blocks
        }
        try {
            val original = parse(photo)
            if (original.distance != null && original.time != null) return@withContext original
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
            if (contrasted.count > original.count) contrasted else original
        } finally {
            client.close()
        }
    }
}
