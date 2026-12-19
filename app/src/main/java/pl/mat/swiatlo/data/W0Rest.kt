package pl.mat.swiatlo.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Zapasowe REST W0 (GET /api/state, POST /api/set). Używa go kafelek Szybkich ustawień,
 * który potrzebuje jednego szybkiego strzału zamiast stałego połączenia.
 */
class W0Rest {
    private val client = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun getState(host: String): RoomState? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("http://$host/api/state").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val ev = Protocol.parse(resp.body?.string() ?: return@withContext null, RoomState())
                (ev as? Protocol.Event.State)?.room
            }
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** Wysyła treść komendy set; zwraca true przy odpowiedzi 2xx. */
    suspend fun postSet(host: String, body: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("http://$host/api/set")
                .post(body.toRequestBody(jsonType))
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (e: IOException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }
    }
}
