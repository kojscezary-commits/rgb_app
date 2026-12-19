package pl.mat.swiatlo.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.mat.swiatlo.data.LightRepository
import pl.mat.swiatlo.data.Zone
import pl.mat.swiatlo.data.ZoneStatus
import pl.mat.swiatlo.ui.Palette
import pl.mat.swiatlo.ui.components.ZoneEditor
import pl.mat.swiatlo.ui.describe

@Composable
fun ZoneScreen(repo: LightRepository, zone: Zone, onBack: () -> Unit) {
    val room by repo.room.collectAsStateWithLifecycle()
    val settings by repo.settings.collectAsStateWithLifecycle()
    val st = room.zones[zone] ?: ZoneStatus()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Wróć") }
            Column(Modifier.weight(1f)) {
                Text(zone.label, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("${zone.node} · ${st.describe()}", color = Palette.Sub, fontSize = 13.sp)
            }
            Switch(
                checked = st.state.on,
                onCheckedChange = { repo.setZonePower(zone, it) },
                colors = SwitchDefaults.colors(checkedTrackColor = Palette.Ok, checkedThumbColor = Color.White),
                modifier = Modifier.padding(end = 12.dp),
            )
        }
        ZoneEditor(state = st.state, onChange = { repo.setZone(zone, it) })
        Text(
            "Płynne przejście: ${"%.1f".format(settings.fadeMs / 1000f)} s (zmiana w Ustawieniach)",
            Modifier.padding(horizontal = 20.dp),
            color = Palette.Sub,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(24.dp))
    }
}
