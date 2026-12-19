package pl.mat.swiatlo.ui.screens

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.graphics.drawable.Icon
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pl.mat.swiatlo.BuildConfig
import pl.mat.swiatlo.R
import pl.mat.swiatlo.data.SettingsStore
import pl.mat.swiatlo.data.LightRepository
import pl.mat.swiatlo.tile.LightTileService
import pl.mat.swiatlo.tile.LockControlService
import pl.mat.swiatlo.ui.Palette
import pl.mat.swiatlo.ui.components.BigSlider
import pl.mat.swiatlo.ui.components.SectionTitle
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(repo: LightRepository, store: SettingsStore) {
    val settings by repo.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var host by remember { mutableStateOf(settings.host) }
    LaunchedEffect(settings.host) { host = settings.host }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            "Ustawienia",
            Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp),
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
        )

        SectionTitle("Połączenie z W0")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = host,
                onValueChange = { host = it.trim() },
                label = { Text("Adres W0 (IP albo nazwa)") },
                placeholder = { Text("np. 192.168.1.50") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            BigButton("Zapisz adres", Palette.Text, Palette.Bg, Modifier.fillMaxWidth()) {
                scope.launch { store.update { it.copy(host = host) } }
                Toast.makeText(context, "Zapisano adres W0", Toast.LENGTH_SHORT).show()
            }
            Text(
                "Najpewniej działa stały adres IP (rezerwacja DHCP w routerze). " +
                    "Nazwa swiatlo.local (mDNS) na części telefonów z Androidem nie działa.",
                color = Palette.Sub,
                fontSize = 12.sp,
            )
        }

        SectionTitle("Płynne przejścia")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BigSlider(
                label = "Zmiany ręczne",
                value = settings.fadeMs / 3000f,
                valueText = "${"%.1f".format(settings.fadeMs / 1000f)} s",
                onChange = { v -> scope.launch { store.update { it.copy(fadeMs = (v * 30).roundToInt() * 100) } } },
            )
            BigSlider(
                label = "Sceny i wł./wył. całości",
                value = settings.sceneFadeMs / 5000f,
                valueText = "${"%.1f".format(settings.sceneFadeMs / 1000f)} s",
                onChange = { v -> scope.launch { store.update { it.copy(sceneFadeMs = (v * 50).roundToInt() * 100) } } },
            )
        }

        SectionTitle("Ekran blokady")
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()
                .clip(RoundedCornerShape(16.dp)).background(Palette.Card).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Przyciski na ekranie blokady", fontWeight = FontWeight.SemiBold)
                Text(
                    "Stałe powiadomienie „Światło”: przycisk Wł./Wył., a po rozwinięciu pierwsze 4 sceny.",
                    color = Palette.Sub,
                    fontSize = 12.sp,
                )
            }
            Switch(
                checked = settings.lockControls,
                onCheckedChange = { on ->
                    scope.launch { store.update { it.copy(lockControls = on) } }
                    if (on) {
                        if (LockControlService.canNotify(context)) LockControlService.start(context)
                        else openNotificationSettings(context)
                    } else {
                        LockControlService.stop(context)
                    }
                },
                colors = SwitchDefaults.colors(checkedTrackColor = Palette.Ok, checkedThumbColor = Color.White),
            )
        }

        SectionTitle("Kafelek Szybkich ustawień")
        InfoCard(
            "Dotknięcie kafelka „Światło” włącza albo wyłącza całość, także z ekranu blokady. " +
                "Przytrzymanie otwiera wybór scen.",
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            BigButton("Dodaj kafelek", Palette.Chip, Palette.Text, Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                requestTile(context)
            }
        } else {
            InfoCard("Rozwiń Szybkie ustawienia, dotknij ołówka i przeciągnij kafelek „Światło” na listę.")
        }

        SectionTitle("Pilot")
        InfoCard(
            "Przycisk 1: krótko przełącza całość, długo włącza tryb Sen.\n" +
                "Przycisk 2: następna scena (w kolejności z zakładki Sceny).",
        )

        Text(
            "Wersja aplikacji ${BuildConfig.VERSION_NAME}",
            Modifier.padding(20.dp),
            color = Palette.Sub,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun InfoCard(text: String) {
    Text(
        text,
        Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Card)
            .padding(14.dp),
        fontSize = 14.sp,
    )
}

private fun openNotificationSettings(context: Context) {
    val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(i)
    Toast.makeText(context, "Włącz powiadomienia dla aplikacji Światło", Toast.LENGTH_LONG).show()
}

private fun requestTile(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val sbm = context.getSystemService(StatusBarManager::class.java) ?: return
    sbm.requestAddTileService(
        ComponentName(context, LightTileService::class.java),
        context.getString(R.string.tile_label),
        Icon.createWithResource(context, R.drawable.ic_tile),
        context.mainExecutor,
    ) { result ->
        val msg = when (result) {
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Dodano kafelek „Światło”"
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Kafelek „Światło” już jest w Szybkich ustawieniach"
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "Nie dodano kafelka"
            else -> "Telefon nie pozwolił dodać kafelka automatycznie (kod $result). " +
                "Dodaj go ręcznie: rozwiń Szybkie ustawienia, dotknij ołówka i przeciągnij „Światło”."
        }
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
    }
}
