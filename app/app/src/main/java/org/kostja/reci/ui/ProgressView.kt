package org.kostja.reci.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.kostja.reci.data.I18n
import org.kostja.reci.data.StudyDays
import org.kostja.reci.data.t
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// The pictures of «Мой прогресс». Each is one element for a screen reader, told in words.

private fun written(day: LocalDate, pattern: String): String = day.format(DateTimeFormatter.ofPattern(pattern, I18n.locale))

internal fun dayName(day: Long): String = written(
    LocalDate.ofEpochDay(day),
    when (I18n.lang) {
        "en" -> "MMMM d"
        "sr" -> "d. MMMM"
        else -> "d MMMM"
    },
)

private fun short(day: LocalDate, pattern: String) = written(day, pattern).replace(".", "").take(3)

// A label of a picture. Its room is as wide as a bar or a day, so it grows with the text of the
// system only a little; it may stand over the edges of a narrow bar.
@Composable
private fun Label(text: String, size: Int, color: Color, weight: FontWeight = FontWeight.Normal) {
    val density = LocalDensity.current
    val font = with(density) { (size * density.fontScale.coerceAtMost(1.2f)).dp.toSp() }
    Text(
        text, fontSize = font, lineHeight = font * 1.25f, color = color, fontWeight = weight, maxLines = 1, softWrap = false,
        modifier = Modifier.wrapContentWidth(unbounded = true),
    )
}

// The words learned by day, or by month for the last period: a bar with its number over it.
@Composable
internal fun LearnedBars(counts: List<Int>, period: Int, today: Long, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val months = period == StudyDays.PERIODS.lastIndex
    // Thirty bars have room for a few labels only: a day each week, and the number of the longest bar.
    val dense = counts.size > 12
    val top = counts.max().coerceAtLeast(1)
    val now = LocalDate.ofEpochDay(today)
    val dates = counts.indices.map { i ->
        val back = (counts.lastIndex - i).toLong()
        if (months) now.withDayOfMonth(1).minusMonths(back) else now.minusDays(back)
    }
    val told = counts.indices.filter { counts[it] > 0 }.joinToString("; ") { i ->
        (if (months) written(dates[i], "LLLL yyyy") else dayName(dates[i].toEpochDay())) + ": " + counts[i]
    }.ifEmpty { t("За это время слов нет") }
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = told
            testTag = "learnedBars"
        },
        horizontalArrangement = Arrangement.spacedBy(if (dense) 2.dp else 6.dp),
    ) {
        counts.forEachIndexed { i, n ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(
                    Modifier.fillMaxWidth().height(124.dp),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (n > 0 && (!dense || i == counts.lastIndexOf(top))) Label("$n", 12, p.text)
                    Box(
                        Modifier.widthIn(max = 28.dp).fillMaxWidth()
                            .height(if (n > 0) (102f * n / top).coerceAtLeast(3f).dp else 1.dp)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(if (n > 0) p.known else p.faint)
                    )
                }
                Box(Modifier.height(20.dp), contentAlignment = Alignment.BottomCenter) {
                    val label = when {
                        months -> short(dates[i], "LLL")
                        !dense -> short(dates[i], "EEE")
                        (counts.lastIndex - i) % 7 == 0 -> "${dates[i].dayOfMonth}"
                        else -> ""
                    }
                    Label(label, 11, p.secondary)
                }
            }
        }
    }
}

// Five weeks from Monday to Sunday, the days with cards filled.
@Composable
internal fun DayWeeks(weeks: List<StudyDays.Day>, today: Long, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val told = weeks.filter { it.on }.joinToString(", ") { dayName(it.day) }.ifEmpty { t("За пять недель дней с карточками нет") }
    Column(
        // On a tablet the weeks stay together in the middle.
        modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 340.dp).fillMaxWidth().clearAndSetSemantics {
            contentDescription = told
            testTag = "row:Дни с карточками"
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row {
            for (d in weeks.take(7)) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Label(short(LocalDate.ofEpochDay(d.day), "EEE"), 11, p.secondary)
            }
        }
        for (week in weeks.chunked(7)) Row {
            for (d in week) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(34.dp)
                        .then(if (d.day == today) Modifier.border(1.dp, p.text, CircleShape) else Modifier)
                        .padding(2.dp)
                        .alpha(if (d.day > today) 0.45f else 1f)
                        .clip(CircleShape)
                        .background(if (d.on) p.known else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Label(
                        "${LocalDate.ofEpochDay(d.day).dayOfMonth}", 13, if (d.on) p.markLabel else p.secondary,
                        if (d.on) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
