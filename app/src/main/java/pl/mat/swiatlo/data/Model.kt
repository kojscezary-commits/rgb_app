package pl.mat.swiatlo.data

import kotlinx.serialization.Serializable

/** Strefy pokoju. [key] to nazwa strefy w API W0, [node] to węzeł, który nią steruje. */
enum class Zone(val key: String, val label: String, val node: String) {
    BIURKO("biurko", "Biurko", "W0"),
    SZAFA("szafa", "Szafa", "W1"),
    LOZKO("lozko", "Łóżko", "W2");

    companion object {
        fun fromKey(key: String): Zone? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Stan jednej strefy, w skali API W0:
 * bri i white 0–1000, rgb 0–255, cct w kelwinach.
 */
@Serializable
data class ZoneState(
    val on: Boolean = false,
    val bri: Int = 500,
    val r: Int = 255,
    val g: Int = 255,
    val b: Int = 255,
    val white: Int = 0,
    val cct: Int = 4000,
) {
    val hasColor: Boolean get() = r > 0 || g > 0 || b > 0
    val mode: LightMode
        get() = when {
            !hasColor -> LightMode.BIEL
            white == 0 -> LightMode.KOLOR
            else -> LightMode.KOLOR_BIEL
        }

    companion object {
        const val CCT_MIN = 3000
        const val CCT_MAX = 6500
    }
}

enum class LightMode(val label: String) {
    KOLOR("Kolor"),
    BIEL("Biel"),
    KOLOR_BIEL("Kolor + biel"),
}

/** Strefa razem z informacją, czy jej węzeł odpowiada. */
data class ZoneStatus(
    val state: ZoneState = ZoneState(),
    val online: Boolean = true,
    /** Czas (System.currentTimeMillis), od kiedy strefa jest offline, albo null. */
    val offlineSince: Long? = null,
)

data class RemoteInfo(val batteryMv: Int, val lastSeenS: Long)

data class NodeInfo(
    val rssi: Int? = null,
    val fw: String? = null,
    val lastSeenS: Long? = null,
    val retries: Int? = null,
)

data class RoomState(
    val zones: Map<Zone, ZoneStatus> = Zone.entries.associateWith { ZoneStatus() },
    val remote: RemoteInfo? = null,
    val nodes: Map<String, NodeInfo> = emptyMap(),
    /** Aktywna scena według W0 (rozszerzenie API), jeśli W0 ją podaje. */
    val activeSceneFromW0: String? = null,
    val apiVersion: Int? = null,
) {
    val anyOn: Boolean get() = zones.values.any { it.state.on && it.online }
    val onCount: Int get() = zones.values.count { it.state.on }
}

/** Scena utworzona przez użytkownika: ustawienia wybranych stref. */
@Serializable
data class Scene(
    val id: String,
    val name: String,
    /** Klucz to [Zone.key]. Strefy, których nie ma w mapie, scena zostawia bez zmian. */
    val zones: Map<String, ZoneState>,
)

enum class ConnectionStatus { DISCONNECTED, CONNECTING, CONNECTED }
