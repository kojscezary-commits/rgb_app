package pl.mat.swiatlo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {
    @Test
    fun parsesStateFromSpec() {
        val text = """
            {"evt": "state",
             "zones": {
               "biurko": {"on": true, "bri": 800, "rgb": [255, 140, 40], "white": 300, "cct": 3000, "online": true},
               "szafa": {"on": false, "bri": 500, "rgb": [0, 0, 255], "white": 0, "cct": 4000, "online": true},
               "lozko": {"on": false, "bri": 200, "rgb": [255, 60, 0], "white": 0, "cct": 2700, "online": false}},
             "remote": {"battery_mv": 3950, "last_seen_s": 42}}
        """.trimIndent()
        val ev = Protocol.parse(text, RoomState(), now = 1000L) as Protocol.Event.State
        val room = ev.room
        assertEquals(ZoneState(true, 800, 255, 140, 40, 300, 3000), room.zones[Zone.BIURKO]!!.state)
        assertFalse(room.zones[Zone.LOZKO]!!.online)
        assertEquals(1000L, room.zones[Zone.LOZKO]!!.offlineSince)
        assertEquals(3950, room.remote!!.batteryMv)
        assertTrue(room.anyOn)
        assertEquals(1, room.onCount)
        assertFalse(ev.hasSceneField)
    }

    @Test
    fun keepsOfflineSinceAcrossUpdates() {
        val first = Protocol.parse("""{"evt":"state","zones":{"lozko":{"online":false}}}""", RoomState(), 1000L) as Protocol.Event.State
        val second = Protocol.parse("""{"evt":"state","zones":{"lozko":{"online":false}}}""", first.room, 5000L) as Protocol.Event.State
        assertEquals(1000L, second.room.zones[Zone.LOZKO]!!.offlineSince)
    }

    @Test
    fun nullSceneMeansManualChange() {
        val ev = Protocol.parse("""{"evt":"state","scene":null,"zones":{}}""", RoomState()) as Protocol.Event.State
        assertTrue(ev.hasSceneField)
        assertNull(ev.room.activeSceneFromW0)
    }

    @Test
    fun sceneRoundTrip() {
        val scene = Scene("s1", "Film", mapOf("szafa" to ZoneState(true, 300, 0, 0, 255, 0, 4000)))
        val saved = Protocol.json.parseToJsonElement(Protocol.sceneSave(scene))
        val list = Protocol.parse("""{"evt":"scenes","scenes":[$saved]}""", RoomState()) as Protocol.Event.Scenes
        assertEquals(listOf(scene), list.scenes)
    }

    @Test
    fun setMatchesSpecFormat() {
        val msg = Protocol.set("biurko", ZoneState(true, 800, 255, 140, 40, 300, 3000), 400)
        assertEquals(
            """{"cmd":"set","zone":"biurko","on":true,"bri":800,"rgb":[255,140,40],"white":300,"cct":3000,"fade":400}""",
            msg,
        )
    }

    @Test
    fun ignoresGarbage() {
        assertNull(Protocol.parse("nie json", RoomState()))
        assertNull(Protocol.parse("""{"evt":"cos_nowego"}""", RoomState()))
    }
}
