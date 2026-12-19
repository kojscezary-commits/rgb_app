package pl.mat.swiatlo.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mat.swiatlo.data.LightMode
import pl.mat.swiatlo.data.ZoneState
import pl.mat.swiatlo.ui.Palette
import pl.mat.swiatlo.ui.cctToColor
import pl.mat.swiatlo.ui.displayColor
import pl.mat.swiatlo.ui.hueSat
import pl.mat.swiatlo.ui.percent
import pl.mat.swiatlo.ui.withHueSat
import kotlin.math.roundToInt

private val QUICK_COLORS = listOf(
    Color(0xFFFF0000), Color(0xFFFF7A00), Color(0xFFFFD000), Color(0xFF00FF40),
    Color(0xFF00D0FF), Color(0xFF0040FF), Color(0xFF8000FF), Color(0xFFFF00A0),
)

private val WHITE_PRESETS = listOf(
    "Ciepła" to 3000, "Neutralna" to 4000, "Dzienna" to 5000, "Zimna" to 6500,
)

/**
 * Pełne ustawienie jednej strefy: tryb, koło barw, jasność, domieszka bieli i temperatura.
 * Każda zmiana od razu wywołuje [onChange] – bez przycisku „Zastosuj”.
 */
@Composable
fun ZoneEditor(state: ZoneState, onChange: (ZoneState) -> Unit, modifier: Modifier = Modifier) {
    val mode = state.mode
    val light = state.displayColor()
    Column(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Segmented(
            options = LightMode.entries.map { it.label },
            selected = mode.ordinal,
            onSelect = { i ->
                onChange(
                    when (LightMode.entries[i]) {
                        LightMode.KOLOR -> state.let { if (it.hasColor) it else it.copy(r = 255, g = 120, b = 40) }.copy(white = 0)
                        LightMode.BIEL -> state.copy(r = 0, g = 0, b = 0, white = if (state.white == 0) 1000 else state.white)
                        LightMode.KOLOR_BIEL -> state
                            .let { if (it.hasColor) it else it.copy(r = 255, g = 120, b = 40) }
                            .let { if (it.white == 0) it.copy(white = 300) else it }
                    },
                )
            },
        )

        if (mode != LightMode.BIEL) {
            val (h, s) = state.hueSat()
            ColorWheel(
                hue = h,
                sat = s,
                onChange = { hue, sat -> onChange(state.withHueSat(hue, sat).copy(on = true)) },
                modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 360.dp).align(Alignment.CenterHorizontally),
            )
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                QUICK_COLORS.forEach { c ->
                    Swatch(c, size = 34) {
                        onChange(
                            state.copy(
                                on = true,
                                r = (c.red * 255).roundToInt(),
                                g = (c.green * 255).roundToInt(),
                                b = (c.blue * 255).roundToInt(),
                            ),
                        )
                    }
                    Spacer(Modifier.padding(horizontal = 3.dp))
                }
            }
        }

        BigSlider(
            label = "Jasność",
            value = state.bri / 1000f,
            valueText = percent(state.bri),
            onChange = { onChange(state.copy(bri = (it * 1000).roundToInt().coerceAtLeast(1), on = true)) },
            fill = Brush.horizontalGradient(listOf(light.copy(alpha = 0.35f), light)),
        )

        if (mode != LightMode.KOLOR) {
            BigSlider(
                label = if (mode == LightMode.BIEL) "Biel" else "Domieszka bieli",
                value = state.white / 1000f,
                valueText = percent(state.white),
                onChange = { v ->
                    val w = (v * 1000).roundToInt()
                    // W trybie Kolor + biel zejście do zera przełącza na Kolor (jak w makiecie).
                    onChange(state.copy(white = if (mode == LightMode.BIEL) w.coerceAtLeast(1) else w, on = true))
                },
                fill = Brush.horizontalGradient(listOf(Color(0xFF555A66), cctToColor(state.cct))),
            )
            BigSlider(
                label = "Temperatura",
                value = (state.cct - ZoneState.CCT_MIN) / (ZoneState.CCT_MAX - ZoneState.CCT_MIN).toFloat(),
                valueText = "${state.cct} K",
                onChange = { v ->
                    val k = ZoneState.CCT_MIN + v * (ZoneState.CCT_MAX - ZoneState.CCT_MIN)
                    onChange(state.copy(cct = ((k / 50).roundToInt() * 50), on = true))
                },
                track = Brush.horizontalGradient(listOf(cctToColor(3000), cctToColor(4500), cctToColor(6500))),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WHITE_PRESETS.forEach { (name, k) ->
                    Segmented(
                        options = listOf(name),
                        selected = if (state.cct == k) 0 else -1,
                        onSelect = { onChange(state.copy(cct = k, on = true)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            Text(
                "Dodaj domieszkę bieli w trybie „Kolor + biel”.",
                color = Palette.Sub,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(4.dp))
    }
}
