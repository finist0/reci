package org.kostja.reci.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.kostja.reci.R
import org.kostja.reci.data.Qr
import org.kostja.reci.data.ShareApp
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.t
import kotlin.math.floor

// Plain icons, not the stores' logos.
private val ICONS = mapOf(
    "play" to R.drawable.ic_phone_android,
    "appstore" to R.drawable.ic_phone_iphone,
    "apk" to R.drawable.ic_download,
    "web" to R.drawable.ic_language,
)

// The system's share sheet with the text, counted as a share in the statistics.
private fun share(ctx: Context, text: String) {
    Telemetry.count("opened", "share")
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(send, t("Поделиться")))
}

// Settings → Помочь автору → Поделиться с другом: four tiles, one for each place to get the app,
// each opening its link as a QR code for a friend nearby. The share icon in the corner sends the
// text with all the links, as the row did before the tiles.
@Composable
fun ShareAppScreen(open: (String) -> Unit, back: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header(t("Поделиться приложением"), back, wrap = true) {
            RoundIcon(R.drawable.ic_share, t("Поделиться")) { share(ctx, ShareApp.text) }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                t("Покажите QR-код другу: камера его телефона откроет ссылку."),
                fontSize = 15.sp,
                lineHeight = 21.sp,
                color = p.secondary,
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
            )
            // Google Play top left, App Store top right, the APK bottom left, the web app bottom
            // right.
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (row in ShareApp.targets.chunked(2)) {
                    TileRow { for (target in row) ShareTile(target) { open(target.id) } }
                }
            }
        }
    }
}

// Tiles side by side, as tall as the tallest. Each is asked its height at the very width it is laid
// out at: Row(Modifier.height(IntrinsicSize.Min)) with weights asks at a width it rounds otherwise,
// and a title that just fits there wrapped in the tile and was cut.
@Composable
private fun TileRow(content: @Composable () -> Unit) {
    Layout(content, Modifier.fillMaxWidth()) { tiles, c ->
        val gap = 12.dp.roundToPx()
        val w = (c.maxWidth - gap * (tiles.size - 1)) / tiles.size
        val h = tiles.maxOf { it.minIntrinsicHeight(w) }
        val placed = tiles.map { it.measure(Constraints.fixed(w, h)) }
        layout(c.maxWidth, h) { placed.forEachIndexed { i, t -> t.place(i * (w + gap), 0) } }
    }
}

@Composable
private fun ShareTile(target: ShareApp.Target, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier
            .heightIn(min = 140.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(p.card)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("share:${target.id}")
            .padding(horizontal = 10.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(ICONS.getValue(target.id)), null, tint = p.accent, modifier = Modifier.size(40.dp))
        Text(
            target.title,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = p.text,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(target.summary, fontSize = 13.sp, lineHeight = 17.sp, color = p.secondary, textAlign = TextAlign.Center)
    }
}

// The link of one tile as a QR code, the link itself and what it opens under it, and the share
// icon in the corner for the link alone.
@Composable
fun ShareQrScreen(id: String, back: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    // A route saved by a version with other tiles.
    val target = ShareApp.target(id)
    if (target == null) {
        LaunchedEffect(id) { back() }
        return
    }
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header(target.title, back, wrap = true) {
            RoundIcon(R.drawable.ic_share, t("Поделиться")) { share(ctx, target.url) }
        }
        // As large as the screen allows, also on a phone turned sideways or a tablet, with room
        // for the lines under it.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val side = minOf(maxWidth - 48.dp, maxHeight - 140.dp, 420.dp).coerceAtLeast(160.dp)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                QrCode(target.url, Modifier.size(side))
                SelectionContainer {
                    Text(
                        target.url,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        color = p.text,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 16.dp).testTag("shareUrl"),
                    )
                }
                Text(
                    target.about,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    color = p.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp).testTag("shareAbout"),
                )
            }
        }
    }
}

// Black modules on white with the quiet zone of four modules around, in a dark theme too: that
// is what scanners read. Each module is a whole number of pixels, so its edges stay sharp.
@Composable
private fun QrCode(text: String, modifier: Modifier) {
    val modules = remember(text) { Qr.encode(text) }
    val label = t("QR-код: %s", text)
    Canvas(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .semantics {
                contentDescription = label
                role = Role.Image
            }
            .testTag("qr"),
    ) {
        val n = modules.size + 2 * QR_QUIET
        val cell = floor(size.minDimension / n)
        val start = floor((size.minDimension - cell * n) / 2)
        for (y in modules.indices) for (x in modules.indices) {
            if (modules[y][x]) {
                drawRect(Color.Black, Offset(start + (x + QR_QUIET) * cell, start + (y + QR_QUIET) * cell), Size(cell, cell))
            }
        }
    }
}

// The white modules around the code that the standard asks for.
internal const val QR_QUIET = 4
