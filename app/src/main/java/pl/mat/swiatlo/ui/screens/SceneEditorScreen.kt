package pl.mat.swiatlo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.mat.swiatlo.data.LightRepository
import pl.mat.swiatlo.data.Scene
import pl.mat.swiatlo.data.Zone
import pl.mat.swiatlo.data.ZoneState
import pl.mat.swiatlo.ui.Palette
import pl.mat.swiatlo.ui.components.Segmented
import pl.mat.swiatlo.ui.components.ZoneEditor

/**
 * „Dodaj scenę” / edycja sceny: nazwa, wybór stref, ustawienie każdej strefy dowolnie,
 * „Zapisz scenę”. Przy włączonym podglądzie zmiany od razu widać na taśmach.
 */
@Composable
fun SceneEditorScreen(repo: LightRepository, sceneId: String?, onDone: () -> Unit) {
    val existing = remember(sceneId) { sceneId?.let { id -> repo.scenes.value.firstOrNull { it.id == id } } }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var preview by rememberSaveable { mutableStateOf(true) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var askDelete by remember { mutableStateOf(false) }
    val included = remember {
        mutableStateMapOf<Zone, Boolean>().apply {
            Zone.entries.forEach { put(it, existing?.zones?.containsKey(it.key) ?: true) }
        }
    }
    val states = remember {
        mutableStateMapOf<Zone, ZoneState>().apply {
            val room = repo.room.value
            Zone.entries.forEach { z ->
                put(z, existing?.zones?.get(z.key) ?: room.zones[z]?.state ?: ZoneState(on = true))
            }
        }
    }
    val zone = Zone.entries[tab]

    fun change(z: Zone, s: ZoneState) {
        states[z] = s
        if (preview && included[z] == true) repo.preview(z, s)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Wróć") }
            Text(
                if (existing == null) "Dodaj scenę" else "Edytuj scenę",
                Modifier.weight(1f),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            if (existing != null) {
                IconButton(onClick = { askDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Usuń scenę") }
            }
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(24) },
            label = { Text("Nazwa sceny") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Podgląd na żywo", fontWeight = FontWeight.SemiBold)
                Text("Zmiany od razu na taśmach", color = Palette.Sub, fontSize = 12.sp)
            }
            Switch(
                checked = preview,
                onCheckedChange = {
                    preview = it
                    if (it) Zone.entries.filter { z -> included[z] == true }.forEach { z -> repo.preview(z, states.getValue(z)) }
                },
                colors = SwitchDefaults.colors(checkedTrackColor = Palette.Ok, checkedThumbColor = Color.White),
            )
        }

        Segmented(
            options = Zone.entries.map { it.label },
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = included[zone] == true, onCheckedChange = {
                included[zone] = it
                if (it && preview) repo.preview(zone, states.getValue(zone))
            })
            Text("Scena obejmuje strefę ${zone.label}", Modifier.weight(1f))
        }

        if (included[zone] == true) {
            val st = states.getValue(zone)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Strefa świeci w tej scenie", Modifier.weight(1f))
                Switch(
                    checked = st.on,
                    onCheckedChange = { change(zone, st.copy(on = it)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Palette.Ok, checkedThumbColor = Color.White),
                )
            }
            if (st.on) {
                ZoneEditor(state = st, onChange = { change(zone, it) })
            }
        } else {
            Text(
                "Ta strefa zostanie bez zmian po włączeniu sceny.",
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                color = Palette.Sub,
                fontSize = 13.sp,
            )
        }

        Spacer(Modifier.height(12.dp))
        val canSave = name.isNotBlank() && included.values.any { it }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton(
                "Zapisz scenę",
                if (canSave) Palette.Text else Palette.Chip,
                if (canSave) Palette.Bg else Palette.Sub,
                Modifier.fillMaxWidth(),
            ) {
                if (!canSave) return@BigButton
                val scene = Scene(
                    id = existing?.id ?: repo.newSceneId(),
                    name = name.trim(),
                    zones = Zone.entries.filter { included[it] == true }.associate { it.key to states.getValue(it) },
                )
                repo.saveScene(scene)
                onDone()
            }
            if (!canSave) {
                Text(
                    if (name.isBlank()) "Wpisz nazwę sceny." else "Zaznacz co najmniej jedną strefę.",
                    color = Palette.Sub,
                    fontSize = 12.sp,
                )
            }
        }
        Spacer(Modifier.height(32.dp))
    }

    if (askDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Usunąć scenę „${existing.name}”?") },
            confirmButton = {
                TextButton(onClick = {
                    repo.deleteScene(existing.id)
                    askDelete = false
                    onDone()
                }) { Text("Usuń") }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Anuluj") } },
        )
    }
}
