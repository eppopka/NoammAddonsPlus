import com.github.noamm9.features.impl.eppopkaextras.OdinDungeonWaypoints.Waypoint
import com.github.noamm9.features.impl.eppopkaextras.waypoints.OdinWaypointCodec
import net.minecraft.core.BlockPos
import java.awt.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Odin route packs are shared as clipboard text, and old exports use field names
 * from several different mapping generations. These pin down that the importer
 * accepts all of them, and that a round trip through our own encoder survives.
 */
class OdinWaypointCodecTest {
    @Test
    fun `reads plain json with the modern field names`() {
        val json = """
            {
              "spider-1": [
                {
                  "blockPos": { "x": 3, "y": 70, "z": 12 },
                  "color": "#55FF55FF",
                  "filled": true,
                  "depth": false,
                  "title": "1",
                  "type": "SECRET",
                  "aabb": { "minX": 0.0, "minY": 0.0, "minZ": 0.0, "maxX": 1.0, "maxY": 1.0, "maxZ": 1.0 }
                }
              ]
            }
        """.trimIndent()

        val decoded = assertNotNull(OdinWaypointCodec.decode(json))
        val wp = decoded.getValue("spider-1").single()

        assertEquals(BlockPos(3, 70, 12), wp.pos)
        assertEquals("1", wp.title)
        assertTrue(wp.filled)
        assertEquals(OdinWaypointCodec.TYPE_NAMES.indexOf("Secret"), wp.type)
        assertEquals(85, wp.color.red)
        assertEquals(255, wp.color.green)
    }

    @Test
    fun `reads the obfuscated field names of older packs`() {
        val json = """
            {
              "room": [
                {
                  "x": 1, "y": 2, "z": 3,
                  "color": "#FF0000FF",
                  "filled": false,
                  "depth": true,
                  "secret": true,
                  "aabb": {
                    "field_1323": 0.0, "field_1322": 0.0, "field_1321": 0.0,
                    "field_1320": 1.0, "field_1325": 1.0, "field_1324": 1.0
                  }
                }
              ]
            }
        """.trimIndent()

        val wp = assertNotNull(OdinWaypointCodec.decode(json)).getValue("room").single()

        assertEquals(BlockPos(1, 2, 3), wp.pos)
        // No "type" field, so the legacy boolean has to decide it.
        assertEquals(OdinWaypointCodec.TYPE_NAMES.indexOf("Secret"), wp.type)
        assertEquals(255, wp.color.red)
        assertNotNull(wp.box)
    }

    @Test
    fun `survives a round trip through the gzip base64 form`() {
        val source = mapOf(
            "room-a" to listOf(
                Waypoint(
                    pos = BlockPos(4, 5, 6),
                    color = Color(10, 20, 30, 200),
                    filled = true,
                    depth = false,
                    type = 1,
                    title = "7",
                    box = Waypoint.BoxData(0.0, 0.0, 0.0, 0.5, 2.0, 0.5)
                )
            )
        )

        val encoded = assertNotNull(OdinWaypointCodec.encode(source))
        // Encoded output must not be raw json, otherwise it is not Odin compatible.
        assertTrue(! encoded.trimStart().startsWith("{"))

        val wp = assertNotNull(OdinWaypointCodec.decode(encoded)).getValue("room-a").single()

        assertEquals(BlockPos(4, 5, 6), wp.pos)
        assertEquals("7", wp.title)
        assertEquals(1, wp.type)
        assertEquals(200, wp.color.alpha)
        assertEquals(0.5, assertNotNull(wp.box).maxX)
        assertEquals(2.0, assertNotNull(wp.box).maxY)
    }

    @Test
    fun `rejects text that is not a pack`() {
        assertNull(OdinWaypointCodec.decode(""))
        assertNull(OdinWaypointCodec.decode("hello world"))
        assertNull(OdinWaypointCodec.decode("{}"))
    }
}
