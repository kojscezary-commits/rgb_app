package pl.mat.swiatlo.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mat.swiatlo.ui.Palette
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Duży suwak na całą szerokość (ok. 44 dp), jak w makietach: etykieta po lewej,
 * wartość po prawej, wypełnienie w kolorze światła. Reaguje na dotknięcie i przeciąganie.
 */
@Composable
fun BigSlider(
    label: String,
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueText: String = "${(value * 100).toInt()}%",
    fill: Brush = Brush.horizontalGradient(listOf(Color(0xFF555A66), Palette.Text)),
    track: Brush? = null,
    enabled: Boolean = true,
) {
    var width by remember { mutableStateOf(1) }
    val change by rememberUpdatedState(onChange)
    fun update(x: Float) = change((x / width).coerceIn(0f, 1f))
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(track ?: Brush.linearGradient(listOf(Palette.Track, Palette.Track)))
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .then(
                if (enabled) Modifier
                    .pointerInput(Unit) { detectTapGestures { update(it.x) } }
                    .pointerInput(Unit) { detectHorizontalDragGestures { ch, _ -> update(ch.position.x) } }
                else Modifier
            ),
    ) {
        if (track == null) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(value.coerceIn(0f, 1f))
                    .clip(shape)
                    .background(if (enabled) fill else Brush.linearGradient(listOf(Color(0xFF3A3D46), Color(0xFF3A3D46)))),
            )
        } else {
            // Suwak z gradientem na całym torze (np. temperatura bieli): pokazujemy znacznik.
            Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).fillMaxHeight()) {
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(vertical = 6.dp)
                        .size(width = 4.dp, height = 32.dp)
                        .background(Color.White, RoundedCornerShape(2.dp)),
                )
            }
        }
        val textColor = if (enabled) Color.White else Palette.Sub
        Text(label, Modifier.align(Alignment.CenterStart).padding(start = 14.dp), color = textColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(valueText, Modifier.align(Alignment.CenterEnd).padding(end = 14.dp), color = textColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Koło barw: kąt to odcień, odległość od środka to nasycenie. */
@Composable
fun ColorWheel(
    hue: Float,
    sat: Float,
    onChange: (hue: Float, sat: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val change by rememberUpdatedState(onChange)
    val hues = remember {
        listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map {
            Color.hsv(it % 360f, 1f, 1f)
        }
    }
    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .pointerInput(Unit) {
                fun pick(p: Offset) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = min(size.width, size.height) / 2f
                    val d = p - c
                    var a = Math.toDegrees(atan2(d.y, d.x).toDouble()).toFloat()
                    if (a < 0) a += 360f
                    val s = (sqrt(d.x * d.x + d.y * d.y) / r).coerceIn(0f, 1f)
                    change(a, s)
                }
                detectTapGestures { pick(it) }
            }
            .pointerInput(Unit) {
                fun pick(p: Offset) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = min(size.width, size.height) / 2f
                    val d = p - c
                    var a = Math.toDegrees(atan2(d.y, d.x).toDouble()).toFloat()
                    if (a < 0) a += 360f
                    val s = (sqrt(d.x * d.x + d.y * d.y) / r).coerceIn(0f, 1f)
                    change(a, s)
                }
                detectDragGestures(onDragStart = { pick(it) }) { ch, _ -> pick(ch.position) }
            },
    ) {
        val r = size.minDimension / 2f
        drawCircle(Brush.sweepGradient(hues, center), r)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), center, r), r)
        val rad = Math.toRadians(hue.toDouble())
        val m = Offset(center.x + (cos(rad) * sat * r).toFloat(), center.y + (sin(rad) * sat * r).toFloat())
        drawCircle(Color.hsv(hue, sat, 1f), 14.dp.toPx(), m)
        drawCircle(Color.White, 14.dp.toPx(), m, style = Stroke(3.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.4f), 15.5f.dp.toPx(), m, style = Stroke(1.dp.toPx()))
    }
}

/** Przyciski w rzędzie, z których jeden jest wybrany (np. tryb Kolor / Biel / Kolor + biel). */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Chip)
            .padding(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (sel) Palette.Text else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (sel) Palette.Bg else Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Okrągła próbka koloru, np. szybki kolor albo ikona sceny. */
@Composable
fun Swatch(color: Color, size: Int = 36, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(color)
            .then(if (selected) Modifier.border(2.dp, Palette.Text, CircleShape) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier.padding(start = 20.dp, top = 16.dp, bottom = 8.dp),
        color = Palette.Sub,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
    )
}
