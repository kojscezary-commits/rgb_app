package pl.mat.swiatlo.tile

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pl.mat.swiatlo.SwiatloApp
import pl.mat.swiatlo.data.Scene
import pl.mat.swiatlo.ui.Palette
import pl.mat.swiatlo.ui.SwiatloTheme
import pl.mat.swiatlo.ui.screens.BigButton
import pl.mat.swiatlo.ui.screens.SceneDots

/**
 * Wybór sceny po przytrzymaniu kafelka. Okno pokazuje się także nad ekranem blokady
 * (showWhenLocked w manifeście) i zamyka po wyborze.
 */
class ScenePickerActivity : ComponentActivity() {
    private val app get() = application as SwiatloApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SwiatloTheme {
                val scenes by app.repo.scenes.collectAsStateWithLifecycle()
                Box(
                    Modifier.fillMaxSize().background(Palette.Bg.copy(alpha = 0.6f)).clickable { finish() },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier
                            .padding(24.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(Palette.Card)
                            .clickable(enabled = false) {}
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Światło", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BigButton("Wszystko wł.", Palette.Text, Palette.Bg, Modifier.weight(1f)) { power(true) }
                            BigButton("Wszystko wył.", Palette.Chip, Palette.Text, Modifier.weight(1f)) { power(false) }
                        }
                        if (scenes.isEmpty()) {
                            Text("Brak scen. Dodaj je w aplikacji, w zakładce Sceny.", color = Palette.Sub)
                        }
                        LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(scenes, key = { it.id }) { sc -> SceneItem(sc) { apply(sc) } }
                        }
                    }
                }
            }
        }
    }

    private fun power(on: Boolean) {
        app.appScope.launch {
            if (!app.repo.setAllOneShot(on)) Toast.makeText(app, "Brak połączenia z W0", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    private fun apply(scene: Scene) {
        app.appScope.launch {
            if (!app.repo.applySceneOneShot(scene)) {
                Toast.makeText(app, "Brak połączenia z W0", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }
}

@androidx.compose.runtime.Composable
private fun SceneItem(scene: Scene, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Chip)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SceneDots(scene)
        Spacer(Modifier.width(12.dp))
        Text(scene.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}
