package pl.mat.swiatlo.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * Stałe połączenie WebSocket z W0 (ws://<host>/ws) z automatycznym ponawianiem
 * co 1, 2, 4… s, najwyżej co 10 s. Po każdym połączeniu prosi o pełny stan i listę scen.
 */
class W0Connection(private val scope: CoroutineScope) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    private val _status = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var host: String? = null
    @Volatile private var generation = 0
    private var reconnectJob: Job? = null
    private var backoffMs = 1000L

    /** Uruchamia (albo przełącza na nowy adres) połączenie. */
    @Synchronized
    fun start(newHost: String) {
        if (newHost == host && (socket != null || reconnectJob?.isActive == true)) return
        stopInternal()
        host = newHost
        backoffMs = 1000L
        connect()
    }

    @Synchronized
    fun stop() {
        stopInternal()
        host = null
    }

    private fun stopInternal() {
        generation++
        reconnectJob?.cancel()
        reconnectJob = null
        socket?.close(1000, null)
        socket = null
        _status.value = ConnectionStatus.DISCONNECTED
    }

    /** Wysyła wiadomość; zwraca false, jeśli nie ma połączenia. */
    fun send(text: String): Boolean = socket?.send(text) ?: false

    @Synchronized
    private fun connect() {
        val h = host ?: return
        val gen = generation
        _status.value = ConnectionStatus.CONNECTING
        val request = try {
            Request.Builder().url("ws://$h/ws").build()
        } catch (e: IllegalArgumentException) {
            _status.value = ConnectionStatus.DISCONNECTED
            return
        }
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen != generation) return
                backoffMs = 1000L
                _status.value = ConnectionStatus.CONNECTED
                webSocket.send(Protocol.get())
                webSocket.send(Protocol.scenes())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (gen != generation) return
                _messages.tryEmit(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = lost(gen)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = lost(gen)
        })
    }

    @Synchronized
    private fun lost(gen: Int) {
        if (gen != generation) return
        socket = null
        _status.value = ConnectionStatus.CONNECTING
        val wait = backoffMs
        backoffMs = (backoffMs * 2).coerceAtMost(10_000L)
        reconnectJob = scope.launch {
            delay(wait)
            if (gen == generation) connect()
        }
    }
}
