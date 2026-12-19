package pl.mat.swiatlo.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Jedno miejsce, które zna stan pokoju i sceny. Używają go ekrany aplikacji i kafelek.
 *
 * Zmiany z aplikacji są pokazywane od razu (optymistycznie), a stan z W0 je potwierdza.
 * Podczas przeciągania suwaka komendy idą najwyżej co 50 ms.
 */
class LightRepository(
    private val scope: CoroutineScope,
    private val store: SettingsStore,
) {
    val connection = W0Connection(scope)
    val rest = W0Rest()

    private val _room = MutableStateFlow(RoomState())
    val room: StateFlow<RoomState> = _room.asStateFlow()

    private val _scenes = MutableStateFlow<List<Scene>>(emptyList())
    val scenes: StateFlow<List<Scene>> = _scenes.asStateFlow()

    private val _activeScene = MutableStateFlow<String?>(null)
    val activeScene: StateFlow<String?> = _activeScene.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    val settings = MutableStateFlow(AppSettings())

    /** Kiedy strefa była ostatnio zmieniana w aplikacji – żeby stan z W0 nie „szarpał” suwakiem. */
    private val localEditAt = mutableMapOf<Zone, Long>()

    private val pending = mutableMapOf<String, String>()
    private val pendingLock = Mutex()
    private var flushJob: Job? = null
    private var started = false
    private var foreground = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            _scenes.value = store.currentScenes()
        }
        scope.launch {
            store.settings.collect { settings.value = it }
        }
        scope.launch {
            store.settings.map { it.host }.distinctUntilChanged().collect { host ->
                if (foreground && host.isNotBlank()) connection.start(host)
            }
        }
        scope.launch {
            connection.messages.collect { handle(it) }
        }
    }

    private suspend fun handle(text: String) {
        when (val ev = Protocol.parse(text, _room.value)) {
            is Protocol.Event.State -> {
                val now = System.currentTimeMillis()
                val incoming = ev.room
                val merged = incoming.copy(
                    zones = incoming.zones.mapValues { (zone, status) ->
                        val recentLocal = now - (localEditAt[zone] ?: 0L) < 600
                        if (recentLocal) status.copy(state = _room.value.zones[zone]?.state ?: status.state)
                        else status
                    },
                )
                _room.value = merged
                if (ev.hasSceneField) _activeScene.value = incoming.activeSceneFromW0
            }
            is Protocol.Event.Scenes -> {
                // W0 obsługuje sceny (rozszerzenie API) – jego lista jest nadrzędna.
                if (ev.scenes.isNotEmpty() || _scenes.value.isEmpty()) {
                    _scenes.value = ev.scenes
                    store.saveScenes(ev.scenes)
                }
            }
            is Protocol.Event.Error -> _lastError.value = ev.msg
            null -> Unit
        }
    }

    /** Aplikacja na ekranie: trzymamy stałe połączenie WebSocket. */
    fun onForeground() {
        foreground = true
        scope.launch {
            val host = store.current().host
            if (host.isNotBlank()) connection.start(host)
        }
    }

    /** Aplikacja schowana: zamykamy połączenie, żeby nie zużywać baterii. */
    fun onBackground() {
        foreground = false
        connection.stop()
    }

    /**
     * Przełącz całość z kafelka lub skrótu. Gdy aplikacja ma połączenie, idzie WebSocketem,
     * a w przeciwnym razie przez REST. Zwraca nowy stan (true = świeci) albo null przy błędzie.
     */
    suspend fun toggleAllOneShot(): Boolean? {
        if (connection.status.value == ConnectionStatus.CONNECTED) {
            val target = !_room.value.anyOn
            setAll(target)
            return target
        }
        val state = refreshOneShot() ?: return null
        val target = !state.anyOn
        return if (setAllOneShot(target)) target else null
    }

    /** Wszystko wł./wył. z okna kafelka. Zwraca false przy braku połączenia. */
    suspend fun setAllOneShot(on: Boolean): Boolean {
        if (connection.status.value == ConnectionStatus.CONNECTED) {
            setAll(on)
            return true
        }
        val s = store.current()
        val ok = rest.postSet(s.host, Protocol.setPower("all", on, s.sceneFadeMs))
        if (ok) _room.update { r ->
            r.copy(zones = r.zones.mapValues { (_, z) -> z.copy(state = z.state.copy(on = on)) })
        }
        return ok
    }

    /** Włącz scenę z kafelka lub skrótu. */
    suspend fun applySceneOneShot(scene: Scene): Boolean {
        if (connection.status.value == ConnectionStatus.CONNECTED) {
            applyScene(scene)
            return true
        }
        val s = store.current()
        var ok = true
        scene.zones.forEach { (key, st) ->
            ok = rest.postSet(s.host, Protocol.set(key, st, s.sceneFadeMs)) && ok
        }
        if (ok) _activeScene.value = scene.id
        return ok
    }

    /** Odczyt stanu dla kafelka (bez stałego połączenia). */
    suspend fun refreshOneShot(): RoomState? {
        if (connection.status.value == ConnectionStatus.CONNECTED) return _room.value
        val state = rest.getState(store.current().host) ?: return null
        _room.value = state
        return state
    }

    fun clearError() { _lastError.value = null }

    // ---------- Sterowanie ----------

    /** Zmiana na żywo jednej strefy (suwaki, koło barw, przełącznik). */
    fun setZone(zone: Zone, state: ZoneState) {
        localEditAt[zone] = System.currentTimeMillis()
        _room.update { r ->
            r.copy(zones = r.zones + (zone to (r.zones[zone] ?: ZoneStatus()).copy(state = state)))
        }
        _activeScene.value = null
        enqueue(zone.key, Protocol.set(zone.key, state, settings.value.fadeMs))
    }

    fun setZonePower(zone: Zone, on: Boolean) {
        val current = _room.value.zones[zone]?.state ?: ZoneState()
        setZone(zone, current.copy(on = on))
    }

    fun allOn() = setAll(true)
    fun allOff() = setAll(false)

    /** Jak przycisk 1 pilota: gdy cokolwiek świeci – gasi wszystko, gdy nic – zapala. */
    fun toggleAll() = setAll(!_room.value.anyOn)

    private fun setAll(on: Boolean) {
        val now = System.currentTimeMillis()
        Zone.entries.forEach { localEditAt[it] = now }
        _room.update { r ->
            r.copy(zones = r.zones.mapValues { (_, s) -> s.copy(state = s.state.copy(on = on)) })
        }
        _activeScene.value = null
        enqueue("all", Protocol.setPower("all", on, settings.value.sceneFadeMs))
    }

    fun applyScene(scene: Scene) {
        val now = System.currentTimeMillis()
        val fade = settings.value.sceneFadeMs
        _room.update { r ->
            r.copy(zones = r.zones.mapValues { (zone, s) ->
                val target = scene.zones[zone.key] ?: return@mapValues s
                localEditAt[zone] = now
                s.copy(state = target)
            })
        }
        scene.zones.forEach { (key, st) -> enqueue(key, Protocol.set(key, st, fade)) }
        _activeScene.value = scene.id
    }

    /** Podgląd stanu strefy z edytora sceny – bez zmiany aktywnej sceny. */
    fun preview(zone: Zone, state: ZoneState) {
        localEditAt[zone] = System.currentTimeMillis()
        _room.update { r ->
            r.copy(zones = r.zones + (zone to (r.zones[zone] ?: ZoneStatus()).copy(state = state)))
        }
        enqueue(zone.key, Protocol.set(zone.key, state, settings.value.fadeMs))
    }

    private fun enqueue(key: String, msg: String) {
        scope.launch {
            pendingLock.withLock {
                if (key == "all") pending.clear()
                pending[key] = msg
            }
            if (flushJob?.isActive != true) {
                flushJob = scope.launch {
                    while (true) {
                        val batch = pendingLock.withLock {
                            val b = pending.values.toList(); pending.clear(); b
                        }
                        if (batch.isEmpty()) break
                        batch.forEach { m ->
                            if (!connection.send(m)) fallbackRest(m)
                        }
                        delay(50)
                    }
                }
            }
        }
    }

    private suspend fun fallbackRest(msg: String) {
        val host = settings.value.host
        if (!rest.postSet(host, msg)) _lastError.value = "Brak połączenia z W0"
    }

    // ---------- Sceny ----------

    fun newSceneId(): String = "s" + UUID.randomUUID().toString().take(8)

    fun saveScene(scene: Scene) {
        val list = _scenes.value.toMutableList()
        val idx = list.indexOfFirst { it.id == scene.id }
        if (idx >= 0) list[idx] = scene else list.add(scene)
        persistScenes(list)
        connection.send(Protocol.sceneSave(scene))
    }

    fun deleteScene(id: String) {
        persistScenes(_scenes.value.filterNot { it.id == id })
        connection.send(Protocol.sceneDelete(id))
        if (_activeScene.value == id) _activeScene.value = null
    }

    fun moveScene(id: String, delta: Int) {
        val list = _scenes.value.toMutableList()
        val i = list.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        persistScenes(list)
        connection.send(Protocol.sceneOrder(list.map { it.id }))
    }

    private fun persistScenes(list: List<Scene>) {
        _scenes.value = list
        scope.launch { store.saveScenes(list) }
    }
}
