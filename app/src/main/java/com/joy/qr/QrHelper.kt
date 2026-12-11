package com.joy.qr

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Environment
import android.provider.MediaStore
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HistoryItem(
    val text: String,
    val type: String, // "স্ক্যান" or "তৈরি"
    val format: String,
    val time: Long
)

object HistoryStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "qr_history.json")

    fun load(ctx: Context): ArrayList<HistoryItem> {
        val out = ArrayList<HistoryItem>()
        val f = file(ctx)
        if (!f.exists()) return out
        try {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    HistoryItem(
                        o.optString("text", ""),
                        o.optString("type", "স্ক্যান"),
                        o.optString("format", "QR_CODE"),
                        o.optLong("time", 0L)
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun add(ctx: Context, item: HistoryItem) {
        val list = load(ctx)
        if (list.isNotEmpty() && list[0].text == item.text && list[0].type == item.type) return
        list.add(0, item)
        if (list.size > 50) {
            while (list.size > 50) list.removeAt(list.lastIndex)
        }
        save(ctx, list)
    }

    fun clear(ctx: Context) {
        save(ctx, emptyList())
    }

    private fun save(ctx: Context, list: List<HistoryItem>) {
        val arr = JSONArray()
        for (h in list) {
            val o = JSONObject()
            o.put("text", h.text)
            o.put("type", h.type)
            o.put("format", h.format)
            o.put("time", h.time)
            arr.put(o)
        }
        val tmp = File(ctx.filesDir, "qr_history.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file(ctx))
    }
}

object QrHelper {

    private val reader: MultiFormatReader by lazy {
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.POSSIBLE_FORMATS to listOf(
                        BarcodeFormat.QR_CODE,
                        BarcodeFormat.EAN_13,
                        BarcodeFormat.EAN_8,
                        BarcodeFormat.UPC_A,
                        BarcodeFormat.UPC_E,
                        BarcodeFormat.CODE_128,
                        BarcodeFormat.CODE_39,
                        BarcodeFormat.DATA_MATRIX
                    )
                )
            )
        }
    }

    fun generateQr(content: String, sizePx: Int = 512): Bitmap {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bmp.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
            }
        }
        return bmp
    }

    fun decodeYuv(yuv: ByteArray, width: Int, height: Int): Pair<String, String>? {
        return try {
            val source = PlanarYUVLuminanceSource(yuv, width, height, 0, 0, width, height, false)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val res = reader.decodeWithState(bitmap)
            Pair(res.text, res.barcodeFormat.name)
        } catch (_: Exception) {
            null
        } finally {
            reader.reset()
        }
    }

    fun decodeBitmap(bmp: Bitmap): Pair<String, String>? {
        return try {
            val w = bmp.width
            val h = bmp.height
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val source = RGBLuminanceSource(w, h, pixels)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val res = reader.decodeWithState(bitmap)
            Pair(res.text, res.barcodeFormat.name)
        } catch (_: Exception) {
            null
        } finally {
            reader.reset()
        }
    }

    fun saveBitmapToGallery(ctx: Context, bmp: Bitmap): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "QR_$stamp.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/QR")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("সেভ করা যায়নি")
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return "Pictures/QR/$name"
    }
}
