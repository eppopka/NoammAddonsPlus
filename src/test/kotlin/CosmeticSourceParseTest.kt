import com.github.noamm9.features.impl.dev.cosmetics.CosmeticData
import com.github.noamm9.utils.JsonUtils
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CosmeticSourceParseTest {
    /** Verbatim copy of the fork's badge.json, including its integer sizes. */
    private val forkSource = """
        {
        "679e1453-4332-415a-bb08-eed16ee29df2": {
        "name": "{\"text\":\"\",\"extra\":[{\"text\":\"m\",\"color\":\"#FF0000\"},{\"text\":\"i\",\"color\":\"#FF4700\"}]}",
        "sizeX": -3,
        "sizeY": -0.1,
        "sizeZ": -3
        }
        }
    """.trimIndent()

    @Test
    fun `parses the fork source`() {
        val parsed = JsonUtils.json.decodeFromString<Map<String, CosmeticData>>(forkSource)

        assertEquals(1, parsed.size)
        val entry = parsed.getValue("679e1453-4332-415a-bb08-eed16ee29df2")

        assertTrue(entry.hasCustomName)
        assertTrue(entry.hasCustomSize)
        // Integer literals in JSON must still land in the Float fields.
        assertEquals(- 3f, entry.sizeX)
        assertEquals(- 0.1f, entry.sizeY)
    }

    @Test
    fun `parses entries without any size`() {
        val parsed = JsonUtils.json.decodeFromString<Map<String, CosmeticData>>(
            """{"679e1453-4332-415a-bb08-eed16ee29df2":{"name":"&bTest"}}"""
        )

        val entry = parsed.values.single()
        assertTrue(entry.hasCustomName)
        assertTrue(! entry.hasCustomSize)
    }
}
