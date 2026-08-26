package com.github.noamm9.features.impl.eppopkaextras

import com.github.noamm9.config.PogObject
import com.github.noamm9.config.types.ButtonSetting
import com.github.noamm9.config.types.ColorSetting
import com.github.noamm9.config.types.DropdownSetting
import com.github.noamm9.config.types.KeybindSetting
import com.github.noamm9.config.types.SliderSetting
import com.github.noamm9.config.types.ToggleSetting
import com.github.noamm9.event.impl.DungeonEvent
import com.github.noamm9.event.impl.KeyboardEvent
import com.github.noamm9.event.impl.MouseClickEvent
import com.github.noamm9.event.impl.RenderWorldEvent
import com.github.noamm9.event.impl.WorldChangeEvent
import com.github.noamm9.features.Feature
import com.github.noamm9.utils.ChatUtils
import com.github.noamm9.utils.ColorUtils.withAlpha
import com.github.noamm9.utils.MathUtils.add
import com.github.noamm9.utils.NumbersUtils.toFixed
import com.github.noamm9.utils.PlayerUtils
import com.github.noamm9.utils.dungeons.map.utils.ScanUtils
import com.github.noamm9.utils.location.LocationUtils
import com.github.noamm9.utils.render.Render2D.drawCenteredString
import com.github.noamm9.utils.render.Render2D.drawString
import com.github.noamm9.utils.render.RenderHelper.width
import com.github.noamm9.utils.render.world.Render3D.renderBoxBounds
import com.github.noamm9.utils.render.world.Render3D.renderString
import gg.essential.universal.UKeyboard
import gg.essential.universal.UMinecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.lwjgl.glfw.GLFW
import java.awt.Color
import java.util.concurrent.*

/**
 * Ported from Odin (github.com/odtheking/Odin), original by Bonsai / odtheking.
 *
 * Waypoints are placed by right clicking a block while edit mode is on, and are
 * stored per room in room-local coordinates, so the same waypoint lands correctly
 * in every rotation of that room. Secret waypoints disappear once the secret is
 * collected and come back when the room is re-entered.
 *
 * The mod already ships its own `DungeonWaypoints` (with `/ndw`); this one is a
 * separate, self-contained feature so both can coexist.
 */
object OdinDungeonWaypoints: Feature(
    description = "Odin: custom waypoints for dungeon rooms. Right click a block with edit mode on to place one.",
    name = "Odin: Dungeon Waypoints"
) {
    private val editKeybind by KeybindSetting("Toggle Edit Mode", UKeyboard.KEY_NONE)
        .section("Editing")
        .withDescription("Turns edit mode on and off. Works even outside the menu.")

    private val allowEdits by ToggleSetting("Allow Edits", false)
        .withDescription("While on, right clicking a block places or removes a waypoint instead of using the item.")

    private val showEditorHud by ToggleSetting("Editor HUD", true)
        .withDescription("Shows what the next waypoint will look like, or details of the one you are looking at.")

    private val titleScale by SliderSetting("Title Scale", 1f, 0.1f, 4f, 0.1f)
        .withDescription("Scale of waypoint titles rendered in the world.")

    private val globalPhase by ToggleSetting("Global Through Walls", false)
        .withDescription("Forces every waypoint to render through walls, ignoring its own setting.")

    private val nextType by DropdownSetting("Waypoint Type", 1, TYPE_NAMES)
        .section("Next Waypoint")
        .withDescription("Secret waypoints hide themselves once you collect the secret; the others always stay.")

    private val nextColor by ColorSetting("Color", Color(85, 255, 85), true)
        .withDescription("Colour of the next waypoint you place.")

    private val nextFilled by ToggleSetting("Filled", false)
        .withDescription("Fill the box instead of only drawing its outline.")

    private val nextDepth by ToggleSetting("Depth Check", false)
        .withDescription("On: hidden behind blocks. Off: visible through walls.")

    private val useBlockSize by ToggleSetting("Use Block Size", true)
        .withDescription("Match the box to the shape of the block you clicked.")

    private val sizeX by SliderSetting("Size X", 1.0f, 0.1f, 5f, 0.05f).showIf { ! useBlockSize.value }
    private val sizeY by SliderSetting("Size Y", 1.0f, 0.1f, 5f, 0.05f).showIf { ! useBlockSize.value }
    private val sizeZ by SliderSetting("Size Z", 1.0f, 0.1f, 5f, 0.05f).showIf { ! useBlockSize.value }

    private val resetRoom by ButtonSetting("Reset Current Room") {
        val room = roomKey() ?: return@ButtonSetting ChatUtils.modMessage("&cYou must be in a dungeon room!")
        if (storage.get().remove(room) == null) return@ButtonSetting ChatUtils.modMessage("&cNo waypoints in this room.")
        storage.save()
        active.clear()
        ChatUtils.modMessage("&aCleared every waypoint in &e$room&a.")
    }.section("Management").withDescription("Deletes all waypoints of the room you are standing in.")

    private val resetAll by ButtonSetting("Reset All Rooms") {
        storage.set(mutableMapOf())
        active.clear()
        ChatUtils.modMessage("&aCleared every saved waypoint.")
    }.withDescription("Deletes every saved waypoint in every room.")

    /** Room-local waypoint as it is written to disk. */
    data class Waypoint(
        val pos: BlockPos,
        val color: Color,
        val filled: Boolean,
        val depth: Boolean,
        val type: Int,
        val title: String? = null,
        val sizeX: Float = 1f,
        val sizeY: Float = 1f,
        val sizeZ: Float = 1f
    )

    /** A waypoint resolved into world coordinates for the room we are in. */
    private class Active(val worldPos: BlockPos, val relPos: BlockPos, val data: Waypoint) {
        var collected = false

        /** Box centred on the block, grown to the configured size. */
        val box: AABB = AABB(worldPos).let { base ->
            base.inflate(
                (data.sizeX - 1.0) / 2.0,
                (data.sizeY - 1.0) / 2.0,
                (data.sizeZ - 1.0) / 2.0
            )
        }
    }

    private val storage = PogObject("odinDungeonWaypoints", mutableMapOf<String, MutableList<Waypoint>>())
    private val active = CopyOnWriteArrayList<Active>()

    override fun init() {
        hudElement("Odin Waypoint Editor", enabled = { showEditorHud.value }, shouldDraw = { allowEdits.value }) { ctx, e ->
            drawEditorHud(ctx, e)
        }

        register<KeyboardEvent.KeyPressed> {
            if (UMinecraft.currentScreenObj != null || event.action != GLFW.GLFW_PRESS) return@register
            if (! editKeybind.matches(event.keyEvent.key, mouse = false)) return@register
            toggleEdits()
            event.isCanceled = true
        }

        // Placing has to eat the click, otherwise you also swing/use the held item.
        register<MouseClickEvent> {
            if (! allowEdits.value) return@register
            if (UMinecraft.currentScreenObj != null) return@register
            if (event.button != 1 || event.action != GLFW.GLFW_PRESS) return@register
            if (! LocationUtils.inDungeon) return@register

            if (handlePlacement()) event.isCanceled = true
        }

        register<DungeonEvent.RoomEvent.onEnter> { reload() }
        register<DungeonEvent.BossEnterEvent> { reload() }

        register<DungeonEvent.SecretEvent> {
            // Secret waypoints vanish as soon as the secret they mark is taken.
            val nearest = active.asSequence()
                .filter { it.data.type == TYPE_SECRET && ! it.collected }
                .minByOrNull { it.worldPos.distSqr(event.pos) }
                ?: return@register

            if (nearest.worldPos.distSqr(event.pos) <= 36) nearest.collected = true
        }

        register<RenderWorldEvent> {
            if (! LocationUtils.inDungeon) return@register

            for (wp in active) {
                if (wp.collected) continue
                val phase = globalPhase.value || ! wp.data.depth

                event.ctx.renderBoxBounds(
                    wp.box,
                    wp.data.color,
                    wp.data.color.withAlpha((wp.data.color.alpha * 0.4f).toInt()),
                    outline = true,
                    fill = wp.data.filled,
                    phase = phase
                )

                wp.data.title?.takeIf(String::isNotBlank)?.let { title ->
                    val center = Vec3(wp.box.minX, wp.box.minY, wp.box.minZ)
                        .add(x = (wp.box.maxX - wp.box.minX) / 2, z = (wp.box.maxZ - wp.box.minZ) / 2)
                        .add(y = (wp.box.maxY - wp.box.minY) + 0.3)

                    event.ctx.renderString(title, center, wp.data.color, titleScale.value, phase)
                }
            }

            // Preview of the block you are aiming at while editing.
            if (! allowEdits.value) return@register
            val target = PlayerUtils.getSelectionBlock() ?: return@register
            if (active.any { it.worldPos == target }) return@register

            event.ctx.renderBoxBounds(
                previewBox(target),
                nextColor.value,
                nextColor.value.withAlpha(70),
                outline = true,
                fill = nextFilled.value,
                phase = true
            )
        }

        register<WorldChangeEvent> { active.clear() }
    }

    private fun toggleEdits() {
        allowEdits.value = ! allowEdits.value
        ChatUtils.modMessage("Waypoint editing ${if (allowEdits.value) "&aenabled" else "&cdisabled"}&f.")
    }

    /** Room identifier used as the storage key; boss rooms get one key per floor. */
    private fun roomKey(): String? {
        val floor = LocationUtils.dungeonFloorNumber ?: return null
        if (LocationUtils.inBoss) return "B$floor"
        return ScanUtils.currentRoom?.name
    }

    /** Corner and rotation needed to convert between world and room-local coords. */
    private fun roomTransform(): Pair<BlockPos, Int>? {
        if (LocationUtils.inBoss) return BlockPos.ZERO to 0
        val room = ScanUtils.currentRoom ?: return null
        return (room.clayPos ?: BlockPos.ZERO) to (360 - (room.rotation ?: 0))
    }

    /** Rebuilds [active] from what is saved for the room we just entered. */
    private fun reload() {
        active.clear()
        val key = roomKey() ?: return
        val (corner, rotation) = roomTransform() ?: return
        val saved = storage.get()[key] ?: return

        for (wp in saved) {
            val world = ScanUtils.getRealCoord(wp.pos, corner, rotation)
            active.add(Active(world, wp.pos, wp))
        }
    }

    /** Right click while editing: toggles a waypoint on the block being looked at. */
    private fun handlePlacement(): Boolean {
        val key = roomKey() ?: return false
        val (corner, rotation) = roomTransform() ?: return false
        val target = PlayerUtils.getSelectionBlock() ?: return false
        val relative = ScanUtils.getRelativeCoord(target, corner, rotation)

        val list = storage.get().getOrPut(key) { mutableListOf() }

        if (list.removeIf { it.pos == relative }) {
            active.removeIf { it.worldPos == target }
            storage.save()
            ChatUtils.modMessage("&cRemoved waypoint at ${target.toShortString()}.")
            return true
        }

        val box = previewBox(target)
        val waypoint = Waypoint(
            pos = relative,
            color = nextColor.value,
            filled = nextFilled.value,
            depth = nextDepth.value,
            type = nextType.value,
            sizeX = (box.maxX - box.minX).toFloat(),
            sizeY = (box.maxY - box.minY).toFloat(),
            sizeZ = (box.maxZ - box.minZ).toFloat()
        )

        list.add(waypoint)
        storage.save()
        active.add(Active(target, relative, waypoint))
        ChatUtils.modMessage("&aAdded ${TYPE_NAMES[nextType.value]} waypoint at ${target.toShortString()}.")
        return true
    }

    /**
     * Box the next waypoint would occupy: either the real shape of the block, or
     * a manually sized box centred on it.
     */
    private fun previewBox(pos: BlockPos): AABB {
        if (! useBlockSize.value) {
            return AABB(pos).inflate(
                (sizeX.value - 1.0) / 2.0,
                (sizeY.value - 1.0) / 2.0,
                (sizeZ.value - 1.0) / 2.0
            )
        }

        val level = mc.level ?: return AABB(pos)
        val shape = level.getBlockState(pos).getShape(level, pos)
        return if (shape.isEmpty) AABB(pos) else shape.bounds().move(pos)
    }

    private fun drawEditorHud(ctx: GuiGraphicsExtractor, example: Boolean): Pair<Float, Float> {
        val hovered = if (example) null
        else PlayerUtils.getSelectionBlock()?.let { target -> active.firstOrNull { it.worldPos == target } }

        val title = "&fEditing Waypoints &8| &f${if (hovered == null) "Placing" else "Viewing"}"
        val text = when {
            example -> "&fType: &dNormal&7, &2Filled&7, &cThrough Walls&7, &2Block Size"
            hovered != null -> describe(hovered.data)
            else -> describeNext()
        }

        val width = maxOf(title.width(), text.width()).toFloat()
        ctx.drawCenteredString(title, width / 2f, 0f)
        ctx.drawString(text, 0f, 10f, if (hovered != null) hovered.data.color else nextColor.value)
        return width to 19f
    }

    private fun describeNext() = buildString {
        append("&fType: &d${TYPE_NAMES[nextType.value]}")
        append("&7, ${if (nextFilled.value) "&2Filled" else "&3Outline"}")
        append("&7, ${if (nextDepth.value) "&2Depth Check" else "&cThrough Walls"}")
        append("&7, ")
        append(
            if (useBlockSize.value) "&2Block Size"
            else "&3Size: ${sizeX.value.toFixed(2)}x${sizeY.value.toFixed(2)}x${sizeZ.value.toFixed(2)}"
        )
    }

    private fun describe(wp: Waypoint) = buildString {
        append("&fType: &d${TYPE_NAMES.getOrElse(wp.type) { "None" }}")
        wp.title?.takeIf(String::isNotBlank)?.let { append("&7, &fTitle: &a$it") }
        append("&7, ${if (wp.filled) "&2Filled" else "&3Outline"}")
        append("&7, ${if (wp.depth) "&2Depth Check" else "&cThrough Walls"}")
        append("&7, &3Size: ${wp.sizeX.toFixed(2)}x${wp.sizeY.toFixed(2)}x${wp.sizeZ.toFixed(2)}")
    }
}

private const val TYPE_SECRET = 2
private val TYPE_NAMES = listOf("None", "Normal", "Secret", "Etherwarp")
