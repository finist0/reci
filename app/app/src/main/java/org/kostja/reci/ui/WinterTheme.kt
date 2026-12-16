package org.kostja.reci.ui

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.t
import java.io.IOException

// The same mode strings are carried in a backup on Android, iPhone and the web.
enum class WinterTheme(val mode: String, val title: String) {
    SNOW("winter-snow", "Снегопад"),
    FLURRIES("winter-flurries", "Крупные снежинки"),
    FIR("winter-fir", "Еловая ветка"),
    FROST("winter-frost", "Замёрзшее стекло"),
    DRIFTS("winter-drifts", "Сугробы"),
    AURORA("winter-aurora", "Северное сияние");

    companion object {
        const val FALLBACK = 6 // Мастило for apps that predate the winter modes.
        fun from(mode: String) = entries.firstOrNull { it.mode == mode }

        // The statistics count the palettes 0..7 by their number and each winter theme as
        // STAT_BASE plus its place in the list.
        const val STAT_BASE = 8
        fun stat(mode: String, theme: Int) = from(mode)?.let { STAT_BASE + it.ordinal } ?: theme
    }
}

val WinterPalette = Palette(
    "Зимняя ночь", Color(0xFF061122), Color(0xFF0D233B), Color(0xFF80C8F8),
    Color(0xFFF0F7FF), Color(0xFF1E3A53), true, winter = true,
)

// The decoded pictures stay for the life of the process: a card opened again shows its picture
// at once instead of blinking while it is decoded.
private val bitmaps = java.util.concurrent.ConcurrentHashMap<Pair<WinterTheme, Boolean>, ImageBitmap>()

@Composable
fun WinterArtwork(theme: WinterTheme, modifier: Modifier, preview: Boolean = false) {
    val assets = LocalContext.current.assets
    key(theme, preview) {
        val image by produceState(bitmaps[theme to preview], assets) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { winterBitmap(assets, theme, preview) }
                    ?.also { bitmaps[theme to preview] = it }
            }
        }
        // Crop keeps the proportions of the picture on a screen of any shape.
        image?.let { Image(it, null, if (preview) modifier else modifier.testTag("winterArtwork"), contentScale = ContentScale.Crop) }
    }
}

private fun winterBitmap(assets: AssetManager, theme: WinterTheme, preview: Boolean): ImageBitmap? = try {
    val options = BitmapFactory.Options().apply { inSampleSize = if (preview) 4 else 1 }
    assets.open("winter/${theme.mode}.webp").use { BitmapFactory.decodeStream(it, null, options)?.asImageBitmap() }
} catch (_: IOException) {
    null
}

// Shade the clock and date without taking any space from the deck chip.
fun Modifier.winterClock(p: Palette): Modifier {
    if (!p.winter) return this
    return drawBehind {
        val pad = 5.dp.toPx()
        drawRoundRect(p.bg.copy(alpha = 0.86f), Offset(-pad, 0f),
            Size(size.width + 2 * pad, size.height), CornerRadius(10.dp.toPx()))
    }
}

private val winterCard = Brush.verticalGradient(listOf(Color(0xAD122C44), Color(0xE009192C), Color(0xD60D2237)))
private val winterPill = Brush.verticalGradient(listOf(Color(0xBF14304B), Color(0xDB0B1B2E)))
private val winterNext = Brush.verticalGradient(listOf(Color(0xCC2876AC), Color(0xE6174776)))

// The artwork lies beneath the live content. The card is denser than the other surfaces.
fun Modifier.winterSurface(p: Palette, shape: Shape, large: Boolean = false, next: Boolean = false,
                           normal: Color = p.card): Modifier {
    if (!p.winter) return background(normal)
    val brush = when {
        next -> winterNext
        large -> winterCard
        else -> winterPill
    }
    return background(brush).border(1.dp, Color(0x4096CFF6), shape)
}

@Composable
fun WinterThemesRow() {
    val p = LocalPalette.current
    val selected = WinterTheme.from(Prefs.themeMode)
    val scroll = rememberScrollState()
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(t("Зимняя ночь"), fontSize = 16.sp, color = p.text, modifier = Modifier.padding(horizontal = 18.dp))
        Row(
            Modifier.edgeFade(scroll).horizontalScroll(scroll).padding(horizontal = 14.dp).selectableGroup().testTag("winterThemes"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (theme in WinterTheme.entries) {
                val on = theme == selected
                val shape = RoundedCornerShape(8.dp)
                Column(
                    Modifier.testTag("theme:${theme.mode}").selectable(on, role = Role.RadioButton) {
                        Prefs.pickTheme(theme.mode, WinterTheme.FALLBACK)
                    }.padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier.size(42.dp, 66.dp).clip(shape).background(WinterPalette.bg)
                            .border(if (on) 2.dp else 1.dp, if (on) p.accent else p.divider, shape),
                    ) { WinterArtwork(theme, Modifier.fillMaxSize(), preview = true) }
                    Text(t(theme.title), fontSize = 12.sp, color = if (on) p.accent else p.secondary)
                }
            }
        }
    }
}
