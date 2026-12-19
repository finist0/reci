package org.kostja.reci.ui

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.renderscript.Allocation
import android.renderscript.Element
import android.renderscript.RSRuntimeException
import android.renderscript.RenderScript
import android.renderscript.ScriptIntrinsicBlur
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.kostja.reci.data.Glass
import org.kostja.reci.data.GlassDim
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.t
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

// The same mode strings are carried in a backup on Android, iPhone and the web.
// The tile of a theme shows a corner of its picture, the right top one or, with tileBottom, the right
// bottom one: the whole screen shrunk to a tile shows nothing.
// glassFocus: where the right of the picture is busiest, in percent from the top; the preview of the
// glass in the settings shows that part, so the mock card lies over something to blur.
enum class WinterTheme(val mode: String, val title: String, val glassFocus: Int, val tileBottom: Boolean = false) {
    SNOW("winter-snow", "Снегопад", 0),
    FLURRIES("winter-flurries", "Крупные снежинки", 0),
    FIR("winter-fir", "Еловая ветка", 0),
    FROST("winter-frost", "Замёрзшее стекло", 0),
    DRIFTS("winter-drifts", "Сугробы", 100, tileBottom = true),
    AURORA("winter-aurora", "Северное сияние", 8);

    companion object {
        // The share of the width of the picture a tile shows.
        const val TILE_SHARE = 0.5f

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

// Where the picture lies on the screen and the picture itself, for the glass under the surfaces
// (winterGlass) to draw the same part of it, blurred. Filled by the WinterArtwork given it.
// blurred: before Android 12, the picture already blurred (oldBlur), which every surface draws.
@Stable
class WinterBackdrop {
    var image by mutableStateOf<ImageBitmap?>(null)
    var blurred by mutableStateOf<ImageBitmap?>(null)
    var origin by mutableStateOf(Offset.Zero)
    var size by mutableStateOf(IntSize.Zero)
}

val LocalWinterBackdrop = compositionLocalOf<WinterBackdrop?> { null }

@Composable
fun WinterArtwork(
    theme: WinterTheme,
    modifier: Modifier,
    preview: Boolean = false,
    backdrop: WinterBackdrop? = null,
    tagged: Boolean = !preview,
) {
    val context = LocalContext.current.applicationContext
    val assets = context.assets
    key(theme, preview) {
        val image by produceState(bitmaps[theme to preview], assets) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { winterBitmap(assets, theme, preview) }
                    ?.also { bitmaps[theme to preview] = it }
            }
        }
        if (backdrop != null) {
            // Before Android 12 a surface has no blur to draw with: the picture is blurred once,
            // off the main thread, for the size it fills and the setting, and every surface draws
            // its part of that copy.
            val box = backdrop.size
            val radius = Glass.radius(Prefs.glassBlur) * LocalDensity.current.density
            val blurred by produceState<ImageBitmap?>(null, image, box, radius) {
                val picture = image
                value = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && picture != null && box.width > 0 && box.height > 0 && radius > 0f) {
                    // A drag of the slider asks for a copy at every step: only the step it rests
                    // on is made, the others being left before their blur starts. The wait is
                    // on the clock of the background thread, not on that of the frames, which a
                    // test may hold.
                    withContext(Dispatchers.Default) {
                        delay(80)
                        oldBlur(context, picture, box, radius)
                    }
                } else {
                    null
                }
            }
            // Read here, in the composition, so that a copy made later composes again and the
            // effect hands it on: a state read only inside SideEffect is not watched.
            val picture = image
            val copy = blurred
            SideEffect {
                backdrop.image = picture
                backdrop.blurred = copy
            }
        }
        val placed = if (backdrop == null) modifier else modifier.onGloballyPositioned {
            backdrop.origin = it.positionInRoot()
            backdrop.size = it.size
        }
        // Crop keeps the proportions of the picture on a screen of any shape.
        image?.let { Image(it, null, if (tagged) placed.testTag("winterArtwork") else placed, contentScale = ContentScale.Crop) }
    }
}

private fun winterBitmap(assets: AssetManager, theme: WinterTheme, preview: Boolean): ImageBitmap? = try {
    val options = BitmapFactory.Options().apply { inSampleSize = if (preview) 2 else 1 }
    assets.open("winter/${theme.mode}.webp").use { BitmapFactory.decodeStream(it, null, options) }
        ?.let { if (preview) tileCorner(it, theme) else it }?.asImageBitmap()
} catch (_: IOException) {
    null
}

// The picture blurred by radius screen pixels where it fills box, as ContentScale.Crop lays it out:
// the glass before Android 12. The copy is made smaller as the blur grows, a blurred picture
// keeping no detail, so that the radius there stays at a few pixels: within the 25 the intrinsic
// takes, and the blur of a large radius costs no more than one of a small. null where RenderScript
// fails: the surface is then the tint alone, as it was before.
@Suppress("DEPRECATION")
private fun oldBlur(context: Context, image: ImageBitmap, box: IntSize, radius: Float): ImageBitmap? = try {
    val scale = max(box.width.toFloat() / image.width, box.height.toFloat() / image.height)
    // The radius in pixels of the picture, and of the copy.
    val r = radius / scale
    val share = minOf(1f, OLD_BLUR_RADIUS / r)
    val width = (image.width * share).roundToInt().coerceAtLeast(1)
    val height = (image.height * share).roundToInt().coerceAtLeast(1)
    val source = image.asAndroidBitmap().let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
    val input = Bitmap.createScaledBitmap(source, width, height, true)
    val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val rs = RenderScript.create(context)
    try {
        val from = Allocation.createFromBitmap(rs, input)
        val to = Allocation.createFromBitmap(rs, output)
        val blur = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs))
        blur.setRadius((r * share).coerceIn(0.1f, 25f))
        blur.setInput(from)
        blur.forEach(to)
        to.copyTo(output)
    } finally {
        rs.destroy()
    }
    output.asImageBitmap()
} catch (_: RSRuntimeException) {
    null
}

// The radius of the blur in pixels of the copy oldBlur blurs, once the copy is smaller than the
// picture.
private const val OLD_BLUR_RADIUS = 4f

// The corner of the picture a tile shows, in the proportions of the tile.
private fun tileCorner(b: Bitmap, theme: WinterTheme): Bitmap {
    val w = (b.width * WinterTheme.TILE_SHARE).toInt()
    val h = minOf(b.height, w * TILE_HEIGHT / TILE_WIDTH)
    return Bitmap.createBitmap(b, b.width - w, if (theme.tileBottom) b.height - h else 0, w, h)
}

private const val TILE_WIDTH = 42
private const val TILE_HEIGHT = 66

// The pictures are drawn for a phone screen of these proportions.
private const val ARTWORK_WIDTH = 1080
private const val ARTWORK_HEIGHT = 2340
private const val PREVIEW_HEIGHT = 150
private const val PREVIEW_ZOOM = 1.6f

// The clock and the date lie on one glass plate, as the pills and the card do.
@Composable
fun Modifier.winterClock(p: Palette): Modifier {
    if (!p.winter) return this
    val shape = RoundedCornerShape(18.dp)
    return clip(shape).winterSurface(p, shape).padding(horizontal = 14.dp, vertical = 8.dp)
}

private val winterCard = listOf(Color(0xAD122C44), Color(0xE009192C), Color(0xD60D2237))
private val winterPill = listOf(Color(0xBF14304B), Color(0xDB0B1B2E))
private val winterNext = listOf(Color(0xCC2876AC), Color(0xE6174776))

// The tint over the glass: the stops above, each with its alpha set by "Затемнение карточки"
// (GlassDim). At the default the stops are as they are.
private fun tint(stops: List<Color>, dim: Int) =
    Brush.verticalGradient(stops.map { it.copy(alpha = GlassDim.alpha(it.alpha, dim)) })

// Frosted glass: the blur of the picture under the card and the pills, set by "Матовость стекла"
// (Glass), and the tint over it, the gradients above.
// The picture again inside the surface, aligned to the screen and blurred, under the tint. It is
// the bitmap the screen shows already, not decoded a second time, blurred by a render effect. Before
// Android 12, which has none, it is the copy of the picture blurred once (WinterBackdrop.blurred).
@Composable
private fun Modifier.winterGlass(shape: Shape): Modifier {
    val backdrop = LocalWinterBackdrop.current ?: return this
    // 0 is no blur: not even the extra layer is drawn.
    val radius = Glass.radius(Prefs.glassBlur)
    if (radius <= 0f) return this
    val effect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var origin by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { origin = it.positionInRoot() }.drawWithCache {
        val layer = if (effect) obtainGraphicsLayer() else null
        onDrawBehind {
            val image = (if (effect) backdrop.image else backdrop.blurred) ?: return@onDrawBehind
            val box = backdrop.size
            if (box.width == 0 || box.height == 0) return@onDrawBehind
            // What ContentScale.Crop makes of the picture in the box of the artwork.
            val scale = max(box.width.toFloat() / image.width, box.height.toFloat() / image.height)
            val dst = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt())
            val at = backdrop.origin - origin
            val dstAt = IntOffset((at.x + (box.width - dst.width) / 2f).roundToInt(), (at.y + (box.height - dst.height) / 2f).roundToInt())
            clipPath(Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@onDrawBehind)) }) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && layer != null) {
                    layer.renderEffect = blur(radius.dp.toPx())
                    layer.record(IntSize(size.width.roundToInt(), size.height.roundToInt())) {
                        drawImage(image, dstOffset = dstAt, dstSize = dst)
                    }
                    drawLayer(layer)
                } else {
                    drawImage(image, dstOffset = dstAt, dstSize = dst)
                }
            }
        }
    }
}

// Clamp spreads the edge of the layer, so the rim of a surface is not faded by the blur.
@RequiresApi(Build.VERSION_CODES.S)
private fun blur(radius: Float) = BlurEffect(radius, radius, TileMode.Clamp)

// The artwork lies beneath the live content. The card is denser than the other surfaces.
@Composable
fun Modifier.winterSurface(p: Palette, shape: Shape, large: Boolean = false, next: Boolean = false,
                           normal: Color = p.card): Modifier {
    if (!p.winter) return background(normal)
    val dim = Prefs.glassDim
    val brush = tint(
        when {
            next -> winterNext
            large -> winterCard
            else -> winterPill
        },
        dim,
    )
    return winterGlass(shape).background(brush).border(1.dp, WinterFrame, shape)
}

// The line round the card and the pills of a winter theme.
private val WinterFrame = Color(0x4096CFF6)

// A dialog of a winter theme gets the line of the card and the pills round it, or it would melt
// into the dark picture under it. The other themes draw no line round the card, nor round a dialog.
@Composable
fun Modifier.dialogFrame(): Modifier =
    if (LocalPalette.current.winter) border(1.dp, WinterFrame, AlertDialogDefaults.shape) else this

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
                        Modifier.size(TILE_WIDTH.dp, TILE_HEIGHT.dp).clip(shape).background(WinterPalette.bg)
                            .border(if (on) 2.dp else 1.dp, if (on) p.accent else p.divider, shape),
                    ) { WinterArtwork(theme, Modifier.fillMaxSize(), preview = true) }
                    // A title of two words takes two lines, so the tiles stand close.
                    Text(t(theme.title).replaceFirst(' ', '\n'), fontSize = 12.sp, lineHeight = 14.sp,
                        textAlign = TextAlign.Center, color = if (on) p.accent else p.secondary)
                }
            }
        }
    }
}

// "Матовость стекла" and "Затемнение карточки" under the winter tiles, while a winter theme is
// picked: a small mock of the card over the picture of the theme and the two sliders, which it
// follows at once. The mock draws its glass as the real card does (winterSurface), so it shows
// what the card gets.
@Composable
fun GlassBlurRow(theme: WinterTheme) {
    val backdrop = remember { WinterBackdrop() }
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp).testTag("glassBlurRow"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(PREVIEW_HEIGHT.dp).clip(RoundedCornerShape(10.dp)).background(WinterPalette.bg).testTag("glassBlurPreview")) {
            // The picture, PREVIEW_ZOOM times as wide as the box and in its own proportions, so the
            // box shows a part of its right side at the focus of the theme.
            val w = maxWidth * PREVIEW_ZOOM
            val h = w * ARTWORK_HEIGHT / ARTWORK_WIDTH
            WinterArtwork(
                theme,
                Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(w, h)
                    .offset(maxWidth - w, (PREVIEW_HEIGHT.dp - h) * theme.glassFocus / 100f),
                backdrop = backdrop, tagged = false,
            )
            CompositionLocalProvider(LocalWinterBackdrop provides backdrop) {
                Box(
                    Modifier.padding(horizontal = 36.dp, vertical = 36.dp).fillMaxSize().clip(shape).winterSurface(WinterPalette, shape, large = true)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    // The word and the label of the button stand on one line.
                    Row(Modifier.fillMaxWidth()) {
                        Text("пријатељи", fontFamily = Serif, fontSize = 24.sp, color = WinterPalette.word, maxLines = 1,
                            modifier = Modifier.weight(1f).alignByBaseline())
                        val pill = RoundedCornerShape(50)
                        Text(t("Не знаю"), fontSize = 14.sp, color = WinterPalette.word, maxLines = 1,
                            modifier = Modifier.alignByBaseline().clip(pill).background(WinterPalette.bg.copy(alpha = 0.6f))
                                .border(1.dp, WinterPalette.secondary.copy(alpha = 0.5f), pill).padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                }
            }
        }
        GlassSlider(t("Матовость стекла"), Prefs.glassBlur, Glass.MIN, Glass.MAX, "glassBlur") { Prefs.glassBlur = it }
        GlassSlider(t("Затемнение карточки"), Prefs.glassDim, GlassDim.MIN, GlassDim.MAX, "glassDim") { Prefs.glassDim = it }
    }
}

// A label with its value and the slider; the tags are <tag>Slider and <tag>Value.
@Composable
private fun GlassSlider(label: String, value: Int, min: Int, max: Int, tag: String, set: (Int) -> Unit) {
    val p = LocalPalette.current
    Column {
        Row {
            Text(label, fontSize = 16.sp, color = p.text, modifier = Modifier.weight(1f))
            Text("$value", fontSize = 16.sp, color = p.secondary, modifier = Modifier.testTag("${tag}Value"))
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { set(it.roundToInt()) },
            valueRange = min.toFloat()..max.toFloat(),
            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.panel),
            modifier = Modifier.testTag("${tag}Slider").semantics { contentDescription = label },
        )
    }
}
