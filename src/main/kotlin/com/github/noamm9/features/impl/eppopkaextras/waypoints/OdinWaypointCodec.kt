package com.github.noamm9.features.impl.eppopkaextras.waypoints

import com.github.noamm9.features.impl.eppopkaextras.OdinDungeonWaypoints.Waypoint
import com.github.noamm9.utils.catch
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.core.BlockPos
import java.awt.Color
import java.io.ByteArrayOutputStream
import java.util.*
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Reads and writes Odin's dungeon waypoint format, so route packs shared in the
 * community can be imported here as-is.
 *
 * The payload is a `roomName -> [waypoint]` map, either as plain JSON or as
 * gzipped JSON in Base64 (what Odin's `/dwp export` puts on the clipboard).
 * Waypoint fields have changed over the years and old packs are still floating
 * around, so every field is read defensively, including the obfuscated names left
 * behind by packs exported from mapped-name builds.
 */
object OdinWaypointCodec {
    /** Parses whatever is on the clipboard. Returns null if it is not a pack. */
    fun decode(raw: String): Map<String, List<Waypoint>>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val json = if (trimmed.startsWith("{") || trimmed.startsWith("[")) trimmed
        else catch { decompress(Base64.getDecoder().decode(trimmed)) } ?: return null

        val root = catch { JsonParser.parseString(json) }?.takeIf { it.isJsonObject }?.asJsonObject ?: return null

        val result = LinkedHashMap<String, List<Waypoint>>()
        for ((room, element) in root.entrySet()) {
            if (! element.isJsonArray) continue
            val waypoints = element.asJsonArray.mapNotNull { catch { readWaypoint(it.asJsonObject) } }
            if (waypoints.isNotEmpty()) result[room] = waypoints
        }

        return result.takeIf { it.isNotEmpty() }
    }

    /** Writes a pack in Odin's own gzipped Base64 form, ready to paste into Odin. */
    fun encode(waypoints: Map<String, List<Waypoint>>): String? = catch {
        val root = JsonObject()

        for ((room, list) in waypoints) {
            val array = com.google.gson.JsonArray()
            for (wp in list) array.add(writeWaypoint(wp))
            root.add(room, array)
        }

        Base64.getEncoder().encodeToString(compress(root.toString()))
    }

    private fun readWaypoint(obj: JsonObject): Waypoint {
        val pos = readBlockPos(obj)
        val box = readRelativeBox(obj)

        return Waypoint(
            pos = pos,
            color = readColor(obj["color"]),
            filled = obj["filled"]?.asBooleanOrNull() ?: false,
            depth = obj["depth"]?.asBooleanOrNull() ?: false,
            type = readType(obj),
            title = obj["title"]?.asStringOrNull()?.takeIf(String::isNotBlank),
            box = box
        )
    }

    private fun writeWaypoint(wp: Waypoint) = JsonObject().apply {
        add("blockPos", JsonObject().apply {
            addProperty("x", wp.pos.x)
            addProperty("y", wp.pos.y)
            addProperty("z", wp.pos.z)
        })
        // Odin stores colours as "#RRGGBBAA".
        addProperty("color", "#%02X%02X%02X%02X".format(wp.color.red, wp.color.green, wp.color.blue, wp.color.alpha))
        addProperty("filled", wp.filled)
        addProperty("depth", wp.depth)
        wp.title?.let { addProperty("title", it) }
        addProperty("type", TYPE_NAMES.getOrElse(wp.type) { "NONE" })

        val box = wp.box ?: Waypoint.BoxData()
        add("aabb", JsonObject().apply {
            addProperty("minX", box.minX)
            addProperty("minY", box.minY)
            addProperty("minZ", box.minZ)
            addProperty("maxX", box.maxX)
            addProperty("maxY", box.maxY)
            addProperty("maxZ", box.maxZ)
        })
    }

    /** `blockPos` object, bare x/y/z, or the obfuscated field names of old packs. */
    private fun readBlockPos(obj: JsonObject): BlockPos {
        obj["blockPos"]?.takeIf { it.isJsonObject }?.asJsonObject?.let { inner ->
            readXyz(inner, "x", "y", "z")?.let { return it }
            readXyz(inner, "field_11175", "field_11174", "field_11173")?.let { return it }
        }

        readXyz(obj, "x", "y", "z")?.let { return it }
        return BlockPos.ZERO
    }

    private fun readXyz(obj: JsonObject, xKey: String, yKey: String, zKey: String): BlockPos? {
        val x = obj[xKey]?.asIntOrNull() ?: return null
        val y = obj[yKey]?.asIntOrNull() ?: return null
        val z = obj[zKey]?.asIntOrNull() ?: return null
        return BlockPos(x, y, z)
    }

    /**
     * Odin's `aabb` holds offsets relative to the block, which is exactly what we
     * store, so it can be copied across as is.
     */
    private fun readRelativeBox(obj: JsonObject): Waypoint.BoxData? {
        val aabb = obj["aabb"]?.takeIf { it.isJsonObject }?.asJsonObject ?: return null

        readBox(aabb, "minX", "minY", "minZ", "maxX", "maxY", "maxZ")?.let { return it }
        readBox(aabb, "field_1323", "field_1322", "field_1321", "field_1320", "field_1325", "field_1324")?.let { return it }
        readBox(aabb, "field_72340_a", "field_72338_b", "field_72339_c", "field_72336_d", "field_72337_e", "field_72334_f")?.let { return it }

        return null
    }

    private fun readBox(obj: JsonObject, vararg keys: String): Waypoint.BoxData? {
        val values = keys.map { obj[it]?.asDoubleOrNull() ?: return null }
        val box = Waypoint.BoxData(values[0], values[1], values[2], values[3], values[4], values[5])

        // A degenerate box would make the waypoint invisible; fall back to the block.
        if (box.maxX - box.minX <= 0.0 || box.maxY - box.minY <= 0.0 || box.maxZ - box.minZ <= 0.0) return null
        return box
    }

    /** `type` as a name, or the old boolean `secret` flag. */
    private fun readType(obj: JsonObject): Int {
        obj["type"]?.asStringOrNull()?.let { name ->
            val index = TYPE_NAMES.indexOfFirst { it.equals(name, ignoreCase = true) }
            if (index >= 0) return index
        }

        if (obj["secret"]?.asBooleanOrNull() == true) return TYPE_NAMES.indexOf("Secret")
        return TYPE_NAMES.indexOf("Normal")
    }

    /** Accepts "#RRGGBBAA", "RRGGBBAA", "#RRGGBB" and a packed ARGB int. */
    private fun readColor(element: JsonElement?): Color {
        val fallback = Color(85, 255, 85, 255)
        element ?: return fallback

        element.asStringOrNull()?.let { raw ->
            val hex = raw.removePrefix("#")
            return catch {
                when (hex.length) {
                    8 -> Color(
                        hex.substring(0, 2).toInt(16),
                        hex.substring(2, 4).toInt(16),
                        hex.substring(4, 6).toInt(16),
                        hex.substring(6, 8).toInt(16)
                    )

                    6 -> Color(
                        hex.substring(0, 2).toInt(16),
                        hex.substring(2, 4).toInt(16),
                        hex.substring(4, 6).toInt(16)
                    )

                    else -> null
                }
            } ?: fallback
        }

        element.asIntOrNull()?.let { return Color(it, true) }

        // Some builds serialise the whole Color object instead of a hex string.
        if (element.isJsonObject) {
            val obj = element.asJsonObject
            obj["rgba"]?.asIntOrNull()?.let { return Color(it, true) }

            val r = obj["red"]?.asIntOrNull()
            val g = obj["green"]?.asIntOrNull()
            val b = obj["blue"]?.asIntOrNull()
            if (r != null && g != null && b != null) {
                return Color(r, g, b, obj["alpha"]?.asIntOrNull() ?: 255)
            }
        }

        return fallback
    }

    // Gson throws on type mismatches, which one bad field should not turn into a
    // failed import; these keep every read optional.
    private fun JsonElement.asStringOrNull() = catch { if (isJsonPrimitive && asJsonPrimitive.isString) asString else null }
    private fun JsonElement.asIntOrNull() = catch { if (isJsonPrimitive && asJsonPrimitive.isNumber) asInt else null }
    private fun JsonElement.asDoubleOrNull() = catch { if (isJsonPrimitive && asJsonPrimitive.isNumber) asDouble else null }
    private fun JsonElement.asBooleanOrNull() = catch { if (isJsonPrimitive && asJsonPrimitive.isBoolean) asBoolean else null }

    private fun compress(input: String): ByteArray = ByteArrayOutputStream().use { out ->
        GZIPOutputStream(out).use { it.write(input.toByteArray()) }
        out.toByteArray()
    }

    private fun decompress(bytes: ByteArray): String =
        GZIPInputStream(bytes.inputStream()).bufferedReader().use { it.readText() }

    val TYPE_NAMES = listOf("None", "Normal", "Secret", "Etherwarp")
}
