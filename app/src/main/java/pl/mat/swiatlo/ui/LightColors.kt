package pl.mat.swiatlo.ui

import androidx.compose.ui.graphics.Color
import pl.mat.swiatlo.data.LightMode
import pl.mat.swiatlo.data.ZoneState
import pl.mat.swiatlo.data.ZoneStatus
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Przybliżony kolor bieli o danej temperaturze (algorytm Tannera Hellanda). */
fun cctToColor(kelvin: Int): Color {
    val t = kelvin / 100.0
    val r = if (t <= 66) 255.0 else 329.698727446 * (t - 60).pow(-0.1332047592)
    val g = if (t <= 66) 99.4708025861 * ln(t) - 161.1195681661 else 288.1221695283 * (t - 60).pow(-0.0755148492)
    val b = when {
        t >= 66 -> 255.0
        t <= 19 -> 0.0
        else -> 138.5177312231 * ln(t - 10) - 305.0447927307
    }
    return Color(r.clamp(), g.clamp(), b.clamp())
}

private fun Double.clamp() = this.coerceIn(0.0, 255.0).roundToInt()

/** Kolor, którym świeci strefa – do poświaty karty i ikon scen. */
fun ZoneState.displayColor(): Color {
    val rgb = Color(r, g, b)
    val w = cctToColor(cct)
    return when (mode) {
        LightMode.KOLOR -> rgb
        LightMode.BIEL -> w
        LightMode.KOLOR_BIEL -> {
            val f = (white / 1000f).coerceIn(0f, 1f) * 0.6f
            Color(
                red = rgb.red * (1 - f) + w.red * f,
                green = rgb.green * (1 - f) + w.green * f,
                blue = rgb.blue * (1 - f) + w.blue * f,
            )
        }
    }
}

fun percent(v: Int) = "${(v / 10f).roundToInt()}%"

/** Krótki opis światła, np. „Biel 4000 K · 80%”. */
fun ZoneState.describe(): String {
    if (!on) return "Wyłączona"
    return when (mode) {
        LightMode.KOLOR -> "Kolor · ${percent(bri)}"
        LightMode.BIEL -> "Biel $cct K · ${percent(bri)}"
        LightMode.KOLOR_BIEL -> "Kolor + biel $cct K · ${percent(bri)}"
    }
}

fun ZoneStatus.describe(now: Long = System.currentTimeMillis()): String {
    if (!online) {
        val since = offlineSince ?: return "Offline"
        val min = ((now - since) / 60_000).toInt()
        return if (min < 1) "Offline od chwili" else "Offline od $min min"
    }
    return state.describe()
}

/** Odcień (0–360) i nasycenie (0–1) koloru RGB strefy. */
fun ZoneState.hueSat(): Pair<Float, Float> {
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV(r, g, b, hsv)
    return hsv[0] to hsv[1]
}

fun ZoneState.withHueSat(hue: Float, sat: Float): ZoneState {
    val c = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 1f))
    return copy(
        r = android.graphics.Color.red(c),
        g = android.graphics.Color.green(c),
        b = android.graphics.Color.blue(c),
    )
}
