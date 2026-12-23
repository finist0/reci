package org.kostja.reci.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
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

    // A piece of text of a card picture: its size in pixels and its colour.
    class Run(val text: String, val size: Int, val color: Int, val bold: Boolean = false, val serif: Boolean = false)
    // A paragraph of runs and the space under it, in pixels.
    class Block(val runs: List<Run>, val gap: Int = 0)

    // A card drawn from its text: the report of an imported card starts with it, with no screenshot
    // and no permission to ask for. At most MAX_SIDE high: the rest is cut off.
    fun card(blocks: List<Block>, background: Int): Bitmap {
        val width = 720
        val pad = 36
        val layouts = blocks.map { b ->
            val text = SpannableStringBuilder()
            for (r in b.runs) {
                val start = text.length
                text.append(r.text)
                for (span in listOfNotNull(AbsoluteSizeSpan(r.size), ForegroundColorSpan(r.color),
                        StyleSpan(Typeface.BOLD).takeIf { r.bold }, TypefaceSpan("serif").takeIf { r.serif }))
                    text.setSpan(span, start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            StaticLayout.Builder.obtain(text, 0, text.length, TextPaint(Paint.ANTI_ALIAS_FLAG), width - 2 * pad).build() to b.gap
        }
        val height = minOf(MAX_SIDE, 2 * pad + layouts.sumOf { (l, gap) -> l.height + gap })
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(background)
        var y = pad
        for ((l, gap) in layouts) {
            canvas.save()
            canvas.translate(pad.toFloat(), y.toFloat())
            l.draw(canvas)
            canvas.restore()
            y += l.height + gap
        }
        return bitmap
    }

    // The "image" field of a message.
    fun json(jpeg: ByteArray): JSONObject =
        JSONObject().put("type", "image/jpeg").put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))
}
