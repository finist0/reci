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
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.kostja.reci.R
import org.kostja.reci.data.Glass
import org.kostja.reci.data.GlassDim
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.t
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

// The same mode strings are carried in a backup on Android, iPhone and the web.
// glassFocus: where the right of the picture is busiest, in percent from the top; the preview of the
// glass in the settings shows that part, so the mock card lies over something to blur.
enum class WinterTheme(val mode: String, val title: String, val glassFocus: Int) {
    SNOW("winter-snow", "Снегопад", 0),
    FLURRIES("winter-flurries", "Крупные снежинки", 0),
    FIR("winter-fir", "Еловая ветка", 0),
    FROST("winter-frost", "Замёрзшее стекло", 0),
    DRIFTS("winter-drifts", "Сугробы", 100),
    AURORA("winter-aurora", "Северное сияние", 8);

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
private val bitmaps = java.util.concurrent.ConcurrentHashMap<WinterTheme, ImageBitmap>()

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

// small: where the pictures of half the size are kept, for the screens in small. All the themes are
// there side by side, and at full size their pictures would take four times the memory.
@Composable
fun WinterArtwork(
    theme: WinterTheme,
    modifier: Modifier,
    small: MutableMap<WinterTheme, ImageBitmap>? = null,
    backdrop: WinterBackdrop? = null,
    tagged: Boolean = small == null,
) {
    val context = LocalContext.current.applicationContext
    val assets = context.assets
    key(theme) {
        val kept = small ?: bitmaps
        val image by produceState(kept[theme], assets) {
            if (value == null) {
                value = withContext(Dispatchers.IO) { winterBitmap(assets, theme, if (small == null) 1 else 2) }
                    ?.also { kept[theme] = it }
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

private fun winterBitmap(assets: AssetManager, theme: WinterTheme, shrink: Int): ImageBitmap? = try {
    val options = BitmapFactory.Options().apply { inSampleSize = shrink }
    assets.open("winter/${theme.mode}.webp").use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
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

// The pictures are drawn for a phone screen of these proportions.
private const val ARTWORK_WIDTH = 1080
private const val ARTWORK_HEIGHT = 2340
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
    // Where the picture lies in this surface. A row that scrolls moves both alike, and the glass is
    // not drawn again then.
    val at by remember(backdrop) { derivedStateOf { (backdrop.origin - origin).round() } }
    return onGloballyPositioned { origin = it.positionInRoot() }.drawWithCache {
        val layer = if (effect) obtainGraphicsLayer() else null
        onDrawBehind {
            val image = (if (effect) backdrop.image else backdrop.blurred) ?: return@onDrawBehind
            val box = backdrop.size
            if (box.width == 0 || box.height == 0) return@onDrawBehind
            // What ContentScale.Crop makes of the picture in the box of the artwork.
            val scale = max(box.width.toFloat() / image.width, box.height.toFloat() / image.height)
            val dst = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt())
            val dstAt = at + IntOffset(((box.width - dst.width) / 2f).roundToInt(), ((box.height - dst.height) / 2f).roundToInt())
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

// The winter themes, each as the card screen in small, one after another with the edge of the next in
// sight. A tap on a screen or on its button chooses the theme.
// change: the button «Изменить» of the chosen theme, which opens the glass in the place of this row.
@Composable
fun WinterThemesRow(
    chosen: WinterTheme?, pager: PagerState, width: Dp, pictures: MutableMap<WinterTheme, ImageBitmap>,
    choose: (WinterTheme) -> Unit, change: @Composable () -> Unit,
) {
    val p = LocalPalette.current
    HorizontalPager(
        pager, Modifier.fillMaxWidth().testTag("winterRow"), contentPadding = PaddingValues(horizontal = 18.dp),
        pageSize = PageSize.Fixed(width), pageSpacing = 14.dp, verticalAlignment = Alignment.Top,
    ) { page ->
        val theme = WinterTheme.entries[page]
        val on = theme == chosen
        val name = t(theme.title)
        val shape = RoundedCornerShape(20.dp)
        Column(Modifier.width(width)) {
            Box(
                Modifier.fillMaxWidth().height(width * SCREEN_SHAPE).clip(shape).background(WinterPalette.bg)
                    .border(if (on) 3.dp else 1.dp, if (on) p.link else p.divider, shape)
                    .selectable(on, role = Role.RadioButton) { choose(theme) }
                    .semantics { contentDescription = "$name, ${page + 1} / ${WinterTheme.entries.size}" }
                    .testTag("theme:${theme.mode}"),
            ) { SmallScreen(theme, width, pictures) }
            FlowRow(
                Modifier.fillMaxWidth().heightIn(min = CAPTION_HEIGHT.dp).padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (on) Icon(painterResource(R.drawable.ic_check), null, tint = p.link, modifier = Modifier.padding(end = 4.dp).size(18.dp))
                    // The screen above has told the name to a screen reader.
                    Text(name, Modifier.semantics { hideFromAccessibility() }, fontSize = 16.sp, color = p.text)
                }
                if (on) change() else {
                    // Read here: in the block it would be read again after the button is gone, which crashes.
                    val label = t("Выбрать")
                    ThemeButton(label, Modifier.semantics { contentDescription = "$label, $name" }) { choose(theme) }
                }
            }
        }
    }
}

@Composable
fun ThemeButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Button(onClick, modifier, colors = ButtonDefaults.buttonColors(containerColor = p.buttonFill, contentColor = p.buttonLabel)) { Text(label) }
}

// The height of a screen in small, and of a real one of SCREEN_WIDTH it is drawn as.
private const val SCREEN_SHAPE = 1.75f
private const val SCREEN_WIDTH = 360
private const val CAPTION_HEIGHT = 58

// The card screen as the theme draws it, its glass included. A smaller density shrinks all of it, and
// the size of the system font, which would leave no room for the rest, is not used.
@Composable
private fun SmallScreen(theme: WinterTheme, width: Dp, pictures: MutableMap<WinterTheme, ImageBitmap>) {
    val p = WinterPalette
    val backdrop = remember { WinterBackdrop() }
    CompositionLocalProvider(
        LocalDensity provides Density(LocalDensity.current.density * (width.value / SCREEN_WIDTH), 1f),
        LocalWinterBackdrop provides backdrop,
    ) {
        Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            WinterArtwork(theme, Modifier.matchParentSize(), small = pictures, backdrop = backdrop)
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SmallPill {
                        Text("A1", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.word)
                        SmallIcon(R.drawable.ic_expand_more, p.secondary)
                    }
                    SmallPill { for (icon in listOf(R.drawable.ic_search, R.drawable.ic_book, R.drawable.ic_settings)) SmallIcon(icon, p.secondary) }
                }
                val card = RoundedCornerShape(26.dp)
                Box(Modifier.weight(1f).fillMaxWidth().clip(card).winterSurface(p, card, large = true).padding(22.dp)) {
                    Box(Modifier.align(Alignment.TopEnd)) { SmallIcon(R.drawable.ic_star_border, p.secondary) }
                    Column {
                        Text(t("Новое слово"), fontSize = 14.sp, color = p.secondary)
                        Text("пријатељи", Modifier.padding(top = 6.dp), fontFamily = Serif, fontSize = 40.sp, color = p.word, maxLines = 1)
                        Text(t("друзья"), Modifier.padding(top = 10.dp), fontSize = 22.sp, color = p.text)
                    }
                }
                val marks = RoundedCornerShape(18.dp)
                Row(Modifier.fillMaxWidth().clip(marks).winterSurface(p, marks).padding(vertical = 14.dp)) {
                    for ((label, color) in listOf(t("Не знаю") to MarkDontKnow, t("Знаю") to p.known)) Row(
                        Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                        Text(label, Modifier.padding(start = 7.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SmallPill { SmallIcon(R.drawable.ic_chevron_left, p.text) }
                    val next = RoundedCornerShape(50)
                    Row(
                        Modifier.weight(1f).height(PILL_HEIGHT.dp).clip(next).winterSurface(p, next, next = true),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(t("Дальше"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.buttonLabel, maxLines = 1)
                        SmallIcon(R.drawable.ic_arrow_forward, p.buttonLabel)
                    }
                }
            }
        }
    }
}

private const val PILL_HEIGHT = 48

@Composable
private fun SmallPill(content: @Composable RowScope.() -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.height(PILL_HEIGHT.dp).clip(shape).winterSurface(WinterPalette, shape).padding(horizontal = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically, content = content,
    )
}

@Composable
private fun SmallIcon(icon: Int, tint: Color) = Icon(painterResource(icon), null, Modifier.size(22.dp), tint)

// "Матовость стекла" and "Затемнение карточки" of the chosen theme, in the place of the row and as
// high as it: a small mock of the card over the picture of the theme and the two sliders, which it
// follows at once. The mock draws its glass as the real card does (winterSurface), so it shows what
// the card gets.
// first: the first slider, for the focus.
@Composable
fun GlassEditor(theme: WinterTheme, width: Dp, first: FocusRequester, apply: () -> Unit) {
    val backdrop = remember { WinterBackdrop() }
    val height = width * SCREEN_SHAPE + CAPTION_HEIGHT.dp
    // What the sliders and the button leave of it.
    val picture = (height - 228.dp).coerceAtLeast(150.dp)
    Column(
        Modifier.padding(horizontal = 18.dp).fillMaxWidth().heightIn(min = height).testTag("glassBlurRow"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(picture).clip(RoundedCornerShape(10.dp)).background(WinterPalette.bg).testTag("glassBlurPreview")) {
            // The picture, PREVIEW_ZOOM times as wide as the box and in its own proportions, so the
            // box shows a part of its right side at the focus of the theme.
            val w = maxWidth * PREVIEW_ZOOM
            val h = w * ARTWORK_HEIGHT / ARTWORK_WIDTH
            WinterArtwork(
                theme,
                Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(w, h)
                    .offset(maxWidth - w, (picture - h) * theme.glassFocus / 100f),
                backdrop = backdrop, tagged = false,
            )
            CompositionLocalProvider(LocalWinterBackdrop provides backdrop) {
                GlassSample(Modifier.align(Alignment.Center).padding(horizontal = 36.dp).fillMaxWidth().heightIn(min = 78.dp))
            }
        }
        GlassSlider(t("Матовость стекла"), Prefs.glassBlur, Glass.MIN, Glass.MAX, "glassBlur", Modifier.focusRequester(first)) { Prefs.glassBlur = it }
        GlassSlider(t("Затемнение карточки"), Prefs.glassDim, GlassDim.MIN, GlassDim.MAX, "glassDim") { Prefs.glassDim = it }
        ThemeButton(t("Применить"), Modifier.fillMaxWidth().testTag("applyTheme"), apply)
    }
}

// A label with its value and the slider; the tags are <tag>Slider and <tag>Value.
@Composable
private fun GlassSlider(label: String, value: Int, min: Int, max: Int, tag: String, modifier: Modifier = Modifier, set: (Int) -> Unit) {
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
            modifier = modifier.testTag("${tag}Slider").semantics { contentDescription = label },
        )
    }
}

@Composable
private fun GlassSample(modifier: Modifier) {
    val palette = WinterPalette
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.clip(shape).winterSurface(palette, shape, large = true)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // The word and the label of the button stand on one line.
        Row(Modifier.fillMaxWidth()) {
            Text("пријатељи", fontFamily = Serif, fontSize = 24.sp, color = palette.word, maxLines = 1,
                modifier = Modifier.weight(1f).alignByBaseline())
            val pill = RoundedCornerShape(50)
            Text(t("Не знаю"), fontSize = 14.sp, color = palette.word, maxLines = 1,
                modifier = Modifier.alignByBaseline().clip(pill).background(palette.bg.copy(alpha = 0.6f))
                    .border(1.dp, palette.secondary.copy(alpha = 0.5f), pill).padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}
