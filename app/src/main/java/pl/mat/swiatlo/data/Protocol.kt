package pl.mat.swiatlo.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Zamiana komend i zdarzeń API W0 (docs/API.md) na JSON i z powrotem. */
object Protocol {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun zoneFields(s: ZoneState): JsonObject = buildJsonObject {
        put("on", s.on)
        put("bri", s.bri)
        put("rgb", JsonArray(listOf(s.r, s.g, s.b).map { JsonPrimitive(it) }))
        put("white", s.white)
        put("cct", s.cct)
    }

    fun set(zone: String, s: ZoneState, fadeMs: Int): String = buildJsonObject {
        put("cmd", "set")
        put("zone", zone)
        zoneFields(s).forEach { (k, v) -> put(k, v) }
        put("fade", fadeMs)
    }.toString()

    fun setPower(zone: String, on: Boolean, fadeMs: Int): String = buildJsonObject {
        put("cmd", "set")
        put("zone", zone)
        put("on", on)
        put("fade", fadeMs)
    }.toString()

    fun get(): String = """{"cmd":"get"}"""
    fun scenes(): String = """{"cmd":"scenes"}"""

    fun sceneSave(scene: Scene): String = buildJsonObject {
        put("cmd", "scene_save")
        put("id", scene.id)
        put("name", scene.name)
        putJsonObject("zones") {
            scene.zones.forEach { (k, v) -> put(k, zoneFields(v)) }
        }
    }.toString()

    fun sceneDelete(id: String): String = buildJsonObject {
        put("cmd", "scene_delete")
        put("id", id)
    }.toString()

    fun sceneOrder(ids: List<String>): String = buildJsonObject {
        put("cmd", "scene_order")
        put("ids", JsonArray(ids.map { JsonPrimitive(it) }))
    }.toString()

    sealed interface Event {
        data class State(val room: RoomState, val hasSceneField: Boolean) : Event
        data class Scenes(val scenes: List<Scene>) : Event
        data class Error(val msg: String) : Event
    }

    fun parse(text: String, previous: RoomState, now: Long = System.currentTimeMillis()): Event? {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        return when (obj.str("evt")) {
            "state" -> parseState(obj, previous, now)
            "scenes" -> Event.Scenes(parseScenes(obj["scenes"]))
            "error" -> Event.Error(obj.str("msg") ?: "Nieznany błąd")
            // Odpowiedź REST /api/state może nie mieć pola evt.
            null -> if (obj["zones"] != null) parseState(obj, previous, now) else null
            else -> null
        }
    }

    fun parseState(obj: JsonObject, previous: RoomState, now: Long): Event.State {
        val zonesObj = obj["zones"] as? JsonObject
        val zones = Zone.entries.associateWith { zone ->
            val prev = previous.zones[zone] ?: ZoneStatus()
            val z = zonesObj?.get(zone.key) as? JsonObject ?: return@associateWith prev
            val online = z.bool("online") ?: true
            ZoneStatus(
                state = parseZone(z, prev.state),
                online = online,
                offlineSince = when {
                    online -> null
                    prev.offlineSince != null -> prev.offlineSince
                    else -> now
                },
            )
        }
        val remote = (obj["remote"] as? JsonObject)?.let {
            RemoteInfo(it.int("battery_mv") ?: 0, it.long("last_seen_s") ?: 0)
        }
        val nodes = (obj["nodes"] as? JsonObject)?.mapValues { (_, v) ->
            val n = v as? JsonObject ?: JsonObject(emptyMap())
            NodeInfo(n.int("rssi"), n.str("fw"), n.long("last_seen_s"), n.int("retries"))
        } ?: previous.nodes
        val hasScene = obj.containsKey("scene")
        return Event.State(
            RoomState(
                zones = zones,
                remote = remote ?: previous.remote,
                nodes = nodes,
                activeSceneFromW0 = if (hasScene) obj.str("scene") else null,
                apiVersion = obj.int("api") ?: previous.apiVersion,
            ),
            hasScene,
        )
    }

    fun parseZone(z: JsonObject, base: ZoneState = ZoneState()): ZoneState {
        val rgb = (z["rgb"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }
        return ZoneState(
            on = z.bool("on") ?: base.on,
            bri = z.int("bri") ?: base.bri,
            r = rgb?.getOrNull(0) ?: base.r,
            g = rgb?.getOrNull(1) ?: base.g,
            b = rgb?.getOrNull(2) ?: base.b,
            white = z.int("white") ?: base.white,
            cct = z.int("cct") ?: base.cct,
        )
    }

    fun parseScenes(el: JsonElement?): List<Scene> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val id = o.str("id") ?: return@mapNotNull null
            val zones = (o["zones"] as? JsonObject)?.mapNotNull { (k, v) ->
                val zo = v as? JsonObject
                if (Zone.fromKey(k) == null || zo == null) null else k to parseZone(zo)
            }?.toMap() ?: emptyMap()
            Scene(id, o.str("name") ?: id, zones)
        }
    }

    private fun JsonObject.prim(key: String) =
        this[key]?.takeIf { it !is JsonNull && it !is JsonObject && it !is JsonArray }?.jsonPrimitive

    private fun JsonObject.str(key: String) = prim(key)?.contentOrNull
    private fun JsonObject.int(key: String) = prim(key)?.intOrNull
    private fun JsonObject.long(key: String) = prim(key)?.longOrNull
    private fun JsonObject.bool(key: String) = prim(key)?.booleanOrNull
}
