package org.kostja.reci.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

// A picture for a message to the developer, such as a screenshot. The server takes up to 1 MB and
// only mails it on; a JPEG of a scaled-down screenshot is a few hundred kilobytes and still sharp.
object Picture {
    const val MAX_SIDE = 1600
    const val MAX_BYTES = 700_000

    // UI tests cannot drive the system photo picker: a picture set here stands for the one picked.
    @androidx.annotation.VisibleForTesting
    var picked: (() -> Bitmap?)? = null

    // The size to scale w x h to: the longer side at most `max`, the shape kept.
    fun fit(w: Int, h: Int, max: Int = MAX_SIDE): Pair<Int, Int> {
        if (w <= max && h <= max) return w to h
        val s = max.toDouble() / maxOf(w, h)
        return maxOf(1, (w * s).roundToInt()) to maxOf(1, (h * s).roundToInt())
    }

    // The bitmap at most MAX_SIDE on its longer side.
    fun scaled(b: Bitmap): Bitmap {
        val (w, h) = fit(b.width, b.height)
        return if (w == b.width && h == b.height) b else Bitmap.createScaledBitmap(b, w, h, true)
    }

    // JPEG bytes of the bitmap, the quality lowered until they fit; null when even the lowest does not.
    fun jpeg(b: Bitmap, maxBytes: Int = MAX_BYTES): ByteArray? {
        for (q in listOf(85, 70, 55, 40)) {
            val out = ByteArrayOutputStream()
            b.compress(Bitmap.CompressFormat.JPEG, q, out)
            if (out.size() <= maxBytes) return out.toByteArray()
        }
        return null
    }

    // The picture behind a content address, scaled down while it is decoded; null when it is no image.
    fun load(ctx: Context, uri: Uri): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            val (w, h) = fit(info.size.width, info.size.height)
            d.setTargetSize(w, h)
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (e: Exception) {
        null
    }

    // The "image" field of a message.
    fun json(jpeg: ByteArray): JSONObject =
        JSONObject().put("type", "image/jpeg").put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))
}
