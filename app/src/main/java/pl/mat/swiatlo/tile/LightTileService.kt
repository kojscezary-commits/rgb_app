package pl.mat.swiatlo.tile

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.launch
import pl.mat.swiatlo.SwiatloApp

/**
 * Kafelek „Światło” w Szybkich ustawieniach.
 *
 * - Dotknięcie: przełącza całość (jak przycisk 1 pilota). Działa także z ekranu blokady,
 *   bo nie wymaga odblokowania telefonu.
 * - Przytrzymanie: otwiera wybór scen ([ScenePickerActivity]).
 */
class LightTileService : TileService() {
    private val app get() = application as SwiatloApp

    override fun onStartListening() {
        super.onStartListening()
        app.appScope.launch {
            val room = app.repo.refreshOneShot()
            render(
                state = when {
                    room == null -> Tile.STATE_INACTIVE
                    room.anyOn -> Tile.STATE_ACTIVE
                    else -> Tile.STATE_INACTIVE
                },
                subtitle = when {
                    room == null -> "Brak połączenia"
                    room.anyOn -> "${room.onCount} z 3 stref"
                    else -> "Wyłączone"
                },
            )
        }
    }

    override fun onClick() {
        super.onClick()
        // Brak STATE_UNAVAILABLE przy błędzie celowo: taki kafelek przestaje reagować na dotyk.
        render(if (qsTile?.state == Tile.STATE_ACTIVE) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE, "…")
        app.appScope.launch {
            val on = app.repo.toggleAllOneShot()
            render(
                state = when (on) {
                    null -> Tile.STATE_INACTIVE
                    true -> Tile.STATE_ACTIVE
                    false -> Tile.STATE_INACTIVE
                },
                subtitle = when (on) {
                    null -> "Brak połączenia"
                    true -> "Włączone"
                    false -> "Wyłączone"
                },
            )
        }
    }

    private fun render(state: Int, subtitle: String) {
        val tile = qsTile ?: return
        tile.state = state
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = subtitle
        tile.updateTile()
    }
}
