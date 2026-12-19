package pl.mat.swiatlo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.mat.swiatlo.data.ConnectionStatus
import pl.mat.swiatlo.data.LightRepository
import pl.mat.swiatlo.data.Zone
import pl.mat.swiatlo.data.ZoneStatus
import pl.mat.swiatlo.ui.Palette
import pl.mat.swiatlo.ui.describe
import kotlin.math.roundToInt

@Composable
fun DevicesScreen(repo: LightRepository) {
    val room by repo.room.collectAsStateWithLifecycle()
    val status by repo.connection.status.collectAsStateWithLifecycle()
    val settings by repo.settings.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 14.dp)) {
            Text("Urządzenia", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Stan węzłów i pilota", color = Palette.Sub, fontSize = 13.sp)
        }
        Zone.entries.forEach { z ->
            val st = room.zones[z] ?: ZoneStatus()
            // Bez połączenia z W0 nie wiemy nic o pozostałych węzłach.
            val w0Ok = status == ConnectionStatus.CONNECTED
            val online = if (z == Zone.BIURKO) w0Ok else w0Ok && st.online
            val node = room.nodes[z.node] ?: room.nodes[z.key]
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(online)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${z.node} · ${z.label}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            when {
                                z == Zone.BIURKO && !w0Ok -> "Brak połączenia z ${settings.host}"
                                !w0Ok -> "Nieznany (brak połączenia z W0)"
                                else -> st.describe()
                            },
                            color = Palette.Sub,
                            fontSize = 13.sp,
                        )
                    }
                }
                val details = listOfNotNull(
                    node?.rssi?.let { "Sygnał: $it dBm" },
                    node?.fw?.let { "Firmware: $it" },
                    node?.lastSeenS?.let { "Ostatni sygnał: $it s temu" },
                    node?.retries?.let { "Ponowienia ESP-NOW: $it" },
                )
                if (details.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    details.forEach { Text(it, color = Palette.Sub, fontSize = 13.sp) }
                }
                if (w0Ok && !online && z != Zone.BIURKO) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Sprawdź zasilanie ${z.node} i czy płytka nie jest za daleko od W0. " +
                            "Po powrocie węzeł dostanie ostatni ustawiony stan.",
                        fontSize = 13.sp,
                    )
                }
            }
        }
        Card {
            val r = room.remote
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(r != null)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Pilot", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    if (r == null) {
                        Text("Brak danych", color = Palette.Sub, fontSize = 13.sp)
                    } else {
                        Text(
                            "Bateria: ${"%.2f".format(r.batteryMv / 1000f)} V (${batteryPercent(r.batteryMv)}%) · " +
                                "użyty ${formatAgo(r.lastSeenS)} temu",
                            color = Palette.Sub,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }
        if (room.apiVersion != null) {
            Text("Wersja API W0: ${room.apiVersion}", Modifier.padding(20.dp), color = Palette.Sub, fontSize = 12.sp)
        }
    }
}

/** Przybliżony procent ogniwa Li-ion: 3,3 V = 0%, 4,2 V = 100%. */
private fun batteryPercent(mv: Int) = (((mv - 3300) / 900f) * 100).roundToInt().coerceIn(0, 100)

private fun formatAgo(s: Long) = when {
    s < 60 -> "$s s"
    s < 3600 -> "${s / 60} min"
    s < 86400 -> "${s / 3600} h"
    else -> "${s / 86400} d"
}

@Composable
private fun Dot(ok: Boolean) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) Palette.Ok else Palette.Bad))
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Palette.Card)
            .padding(16.dp),
    ) { content() }
}
