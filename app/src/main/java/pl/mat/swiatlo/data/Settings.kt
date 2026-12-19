package pl.mat.swiatlo.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "swiatlo")

data class AppSettings(
    /** Adres W0: IP z rezerwacji DHCP albo nazwa mDNS, opcjonalnie z portem. */
    val host: String = DEFAULT_HOST,
    /** Czas płynnego przejścia przy zmianach z aplikacji, w ms. */
    val fadeMs: Int = 400,
    /** Czas przejścia przy włączaniu scen, wł./wył. całości. */
    val sceneFadeMs: Int = 1000,
    /** Stałe powiadomienie z przyciskami na ekranie blokady. */
    val lockControls: Boolean = true,
) {
    companion object {
        const val DEFAULT_HOST = "swiatlo.local"
    }
}

/** Ustawienia aplikacji i lokalna kopia scen (W0 jest źródłem prawdy, gdy podaje sceny). */
class SettingsStore(private val context: Context) {
    private val hostKey = stringPreferencesKey("host")
    private val fadeKey = intPreferencesKey("fade_ms")
    private val sceneFadeKey = intPreferencesKey("scene_fade_ms")
    private val lockKey = booleanPreferencesKey("lock_controls")
    private val scenesKey = stringPreferencesKey("scenes")
    private val scenesSer = ListSerializer(Scene.serializer())

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            host = p[hostKey] ?: AppSettings.DEFAULT_HOST,
            fadeMs = p[fadeKey] ?: 400,
            sceneFadeMs = p[sceneFadeKey] ?: 1000,
            lockControls = p[lockKey] ?: true,
        )
    }

    val scenes: Flow<List<Scene>> = context.dataStore.data.map { p ->
        p[scenesKey]?.let { runCatching { Protocol.json.decodeFromString(scenesSer, it) }.getOrNull() }
            ?: emptyList()
    }

    suspend fun current(): AppSettings = settings.first()
    suspend fun currentScenes(): List<Scene> = scenes.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        val s = transform(current())
        context.dataStore.edit { p ->
            p[hostKey] = s.host.trim()
            p[fadeKey] = s.fadeMs
            p[sceneFadeKey] = s.sceneFadeMs
            p[lockKey] = s.lockControls
        }
    }

    suspend fun saveScenes(list: List<Scene>) {
        context.dataStore.edit { p -> p[scenesKey] = Protocol.json.encodeToString(scenesSer, list) }
    }
}
