package pl.mat.swiatlo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.mat.swiatlo.data.LightRepository
import pl.mat.swiatlo.data.Scene
import pl.mat.swiatlo.data.Zone
import pl.mat.swiatlo.ui.Palette
import pl.mat.swiatlo.ui.describe

@Composable
fun ScenesScreen(repo: LightRepository, onAdd: () -> Unit, onEdit: (String) -> Unit) {
    val scenes by repo.scenes.collectAsStateWithLifecycle()
    val active by repo.activeScene.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 14.dp)) {
                Text("Sceny", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Dotknij, aby włączyć. Ołówek otwiera edycję.", color = Palette.Sub, fontSize = 13.sp)
            }
        }
        item {
            BigButton("+  Dodaj scenę", Palette.Text, Palette.Bg, Modifier.padding(horizontal = 16.dp).fillMaxWidth(), onAdd)
            Spacer(Modifier.height(12.dp))
        }
        if (scenes.isEmpty()) {
            item {
                Text(
                    "Nie masz jeszcze scen. Dodaj pierwszą: ustaw każdą strefę tak, jak chcesz, i zapisz.",
                    Modifier.padding(20.dp),
                    color = Palette.Sub,
                )
            }
        }
        itemsIndexed(scenes, key = { _, s -> s.id }) { i, sc ->
            SceneRow(
                scene = sc,
                active = sc.id == active,
                canUp = i > 0,
                canDown = i < scenes.lastIndex,
                onApply = { repo.applyScene(sc) },
                onEdit = { onEdit(sc.id) },
                onMove = { repo.moveScene(sc.id, it) },
            )
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SceneRow(
    scene: Scene,
    active: Boolean,
    canUp: Boolean,
    canDown: Boolean,
    onApply: () -> Unit,
    onEdit: () -> Unit,
    onMove: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(Palette.Card)
            .then(if (active) Modifier.border(2.dp, Palette.Text, shape) else Modifier)
            .clickable(onClick = onApply)
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SceneDots(scene)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(scene.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(
                Zone.entries.mapNotNull { z -> scene.zones[z.key]?.let { "${z.label}: ${it.describe()}" } }
                    .joinToString(" · "),
                color = Palette.Sub,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column {
            IconButton(onClick = { onMove(-1) }, enabled = canUp) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "W górę")
            }
            IconButton(onClick = { onMove(1) }, enabled = canDown) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "W dół")
            }
        }
        IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Edytuj") }
    }
}
