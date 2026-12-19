package pl.mat.swiatlo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.mat.swiatlo.data.ConnectionStatus
import pl.mat.swiatlo.data.LightRepository
import pl.mat.swiatlo.data.Scene
import pl.mat.swiatlo.data.Zone
import pl.mat.swiatlo.data.ZoneStatus
import pl.mat.swiatlo.ui.Palette
import pl.mat.swiatlo.ui.components.BigSlider
import pl.mat.swiatlo.ui.components.SectionTitle
import pl.mat.swiatlo.ui.describe
import pl.mat.swiatlo.ui.displayColor
import pl.mat.swiatlo.ui.percent
import kotlin.math.roundToInt

@Composable
fun RoomScreen(repo: LightRepository, onOpenZone: (Zone) -> Unit, onAddScene: () -> Unit) {
    val room by repo.room.collectAsStateWithLifecycle()
    val status by repo.connection.status.collectAsStateWithLifecycle()
    val scenes by repo.scenes.collectAsStateWithLifecycle()
    val active by repo.activeScene.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Pokój", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("${room.onCount} z ${Zone.entries.size} stref świeci", color = Palette.Sub, fontSize = 13.sp)
                }
                ConnectionPill(status)
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton("Wszystko wł.", Palette.Text, Palette.Bg, Modifier.weight(1f)) { repo.allOn() }
                BigButton("Wszystko wył.", Palette.Chip, Palette.Text, Modifier.weight(1f)) { repo.allOff() }
            }
        }
        item { SectionTitle("Strefy") }
        items(Zone.entries) { zone ->
            val st = room.zones[zone] ?: ZoneStatus()
            ZoneCard(
                zone = zone,
                status = st,
                onToggle = { repo.setZonePower(zone, it) },
                onBrightness = { repo.setZone(zone, st.state.copy(bri = (it * 1000).roundToInt().coerceAtLeast(1), on = true)) },
                onClick = { onOpenZone(zone) },
            )
        }
        item { SectionTitle("Sceny") }
        item {
            ScenesRow(scenes, active, onApply = repo::applyScene, onAdd = onAddScene)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun ConnectionPill(status: ConnectionStatus) {
    val (color, text) = when (status) {
        ConnectionStatus.CONNECTED -> Palette.Ok to "Połączono"
        ConnectionStatus.CONNECTING -> Color(0xFFF2C35B) to "Łączenie…"
        ConnectionStatus.DISCONNECTED -> Palette.Bad to "Rozłączono"
    }
    Row(
        Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFF1A1C22)).padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 12.sp, color = Color(0xFFB8BDC6))
    }
}

@Composable
fun BigButton(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(bg).clickable(onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun ZoneCard(
    zone: Zone,
    status: ZoneStatus,
    onToggle: (Boolean) -> Unit,
    onBrightness: (Float) -> Unit,
    onClick: () -> Unit,
) {
    val s = status.state
    val light = s.displayColor()
    val lit = s.on && status.online
    Box(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Palette.Card)
            .alpha(if (status.online) 1f else 0.75f)
            .clickable(onClick = onClick),
    ) {
        if (lit) {
            // Poświata w kolorze światła: stan widać bez czytania.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 60.dp, y = (-60).dp)
                    .size(240.dp)
                    .background(Brush.radialGradient(listOf(light.copy(alpha = 0.55f), light.copy(alpha = 0f)))),
            )
        }
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(zone.label, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!status.online) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(Palette.Bad))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(status.describe(), color = Palette.Sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Switch(
                    checked = s.on,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = Palette.Ok,
                        checkedThumbColor = Color.White,
                        uncheckedTrackColor = Palette.ToggleOff,
                        uncheckedThumbColor = Color.White,
                        uncheckedBorderColor = Palette.ToggleOff,
                    ),
                )
            }
            Spacer(Modifier.height(12.dp))
            BigSlider(
                label = "Jasność",
                value = s.bri / 1000f,
                valueText = percent(s.bri),
                onChange = onBrightness,
                fill = Brush.horizontalGradient(listOf(light.copy(alpha = 0.4f), light)),
                enabled = lit,
            )
        }
    }
}

@Composable
fun ScenesRow(scenes: List<Scene>, active: String?, onApply: (Scene) -> Unit, onAdd: () -> Unit) {
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(scenes, key = { it.id }) { sc ->
            SceneTile(sc, sc.id == active) { onApply(sc) }
        }
        item {
            Box(
                Modifier.size(width = 84.dp, height = 74.dp).clip(RoundedCornerShape(16.dp))
                    .background(Palette.Card).clickable(onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = Palette.Sub)
                    Text("Dodaj", fontSize = 12.sp, color = Palette.Sub)
                }
            }
        }
    }
}

@Composable
fun SceneTile(scene: Scene, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 84.dp, height = 74.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Card)
            .then(if (active) Modifier.border(2.dp, Palette.Text, RoundedCornerShape(16.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(9.dp),
    ) {
        SceneDots(scene, Modifier.align(Alignment.TopStart))
        Text(
            scene.name,
            Modifier.align(Alignment.BottomStart),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Kropki z kolorami stref sceny (szara = strefa wyłączona). */
@Composable
fun SceneDots(scene: Scene, modifier: Modifier = Modifier) {
    Row(modifier) {
        Zone.entries.filter { scene.zones.containsKey(it.key) }.forEachIndexed { i, z ->
            val st = scene.zones.getValue(z.key)
            Box(
                Modifier.offset(x = (-6 * i).dp).size(20.dp).clip(CircleShape)
                    .background(if (st.on) st.displayColor() else Color(0xFF3A3D46))
                    .border(2.dp, Palette.Card, CircleShape),
            )
        }
    }
}
