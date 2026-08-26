package com.github.noamm9.features.impl.eppopkaextras

import com.github.noamm9.config.types.ColorSetting
import com.github.noamm9.config.types.DropdownSetting
import com.github.noamm9.config.types.SliderSetting
import com.github.noamm9.config.types.ToggleSetting
import com.github.noamm9.event.impl.DungeonEvent
import com.github.noamm9.event.impl.RenderWorldEvent
import com.github.noamm9.event.impl.WorldChangeEvent
import com.github.noamm9.features.Feature
import com.github.noamm9.utils.ChatUtils
import com.github.noamm9.utils.MathUtils.aabb
import com.github.noamm9.utils.NumbersUtils
import com.github.noamm9.utils.dungeons.map.handlers.DungeonScanner
import com.github.noamm9.utils.dungeons.map.handlers.ScoreCalculation
import com.github.noamm9.utils.dungeons.map.utils.ScanUtils
import com.github.noamm9.utils.location.LocationUtils
import com.github.noamm9.utils.render.Render2D.drawRect
import com.github.noamm9.utils.render.Render2D.drawString
import com.github.noamm9.utils.render.RenderHelper.width
import com.github.noamm9.utils.render.world.Render3D.renderBoxBounds
import gg.essential.universal.USound
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.core.BlockPos
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.phys.AABB
import java.awt.Color
import kotlin.math.ceil

/**
 * Ported from Odin (github.com/odtheking/Odin), original by odtheking.
 *
 * Three separate HUD elements - a full stats block, a compact secrets line and a
 * compact score line - plus the 300 score title and the blood portal highlight.
 * Each HUD element can be dragged and toggled on its own, exactly like in Odin.
 *
 * All the numbers come from the mod's own [ScoreCalculation] / [DungeonScanner]
 * instead of Odin's dungeon tracker, so the display always agrees with the score
 * the rest of the mod reports.
 */
object OdinMapInfo: Feature(
    description = "Odin: displays dungeon stats such as score, secrets, crypts and deaths.",
    name = "Odin: Map Info"
) {
    private val disableInBoss by ToggleSetting("Disable In Boss", true)
        .section("General")
        .withDescription("Hides every element while you are in the boss fight.")

    private val fullHudEnabled by ToggleSetting("Full Hud", true)
        .section("Full Hud")
        .withDescription("Score, secrets, crypts, deaths and the mimic/prince/bat trackers in one block.")

    private val flipCryptsAndScore by ToggleSetting("Flip Crypts And Score", false)
        .withDescription("Swaps which of the two sits on the top right.")
        .showIf { fullHudEnabled.value }

    private val fullWidth by SliderSetting("Width", 160, 120, 220, 1)
        .withDescription("Width of the full hud, used to right-align its columns.")
        .showIf { fullHudEnabled.value }

    private val deathsOrUnfound by DropdownSetting("Bottom Left", 0, listOf("Deaths", "Unfound Secrets"))
        .withDescription("Unfound secrets are the ones in rooms nobody has entered yet.")
        .showIf { fullHudEnabled.value }

    private val fullBackground by ToggleSetting("Background", false).showIf { fullHudEnabled.value }
    private val fullBackgroundColor by ColorSetting("Background Color", Color(0, 0, 0, 120), true)
        .showIf { fullHudEnabled.value && fullBackground.value }

    private val compactSecretsEnabled by ToggleSetting("Compact Secrets", false)
        .section("Compact Secrets")
        .withDescription("A single line with just the secret counters.")

    private val compactScoreEnabled by ToggleSetting("Compact Score", false)
        .section("Compact Score")
        .withDescription("A single line with the score, plus how much the missing mimic/prince/bat are worth.")

    private val roomSecretsEnabled by ToggleSetting("Room Secrets", false)
        .section("Room Secrets")
        .withDescription("Found/total secrets of the room you are standing in.")

    private val scoreTitle by ToggleSetting("300 Score Title", true)
        .section("300 Score")
        .withDescription("Shows a title the moment 300 score is reached.")

    private val printWhenScore by ToggleSetting("Print Score Time", true)
        .withDescription("Sends the elapsed run time to chat on 300 score.")

    private val highlightPortal by ToggleSetting("Highlight Portal", true)
        .withDescription("Highlights the blood room portal once you hit 300 score.")

    private val portalColor by ColorSetting("Portal Color", Color(85, 255, 85, 128), true)
        .showIf { highlightPortal.value }

    private var portalBox: AABB? = null
    private var shownTitle = false

    override fun init() {
        hudElement("Odin Full Hud", enabled = { fullHudEnabled.value }, shouldDraw = ::shouldDraw) { ctx, e -> drawFullHud(ctx, e) }
        hudElement("Odin Compact Secrets", enabled = { compactSecretsEnabled.value }, shouldDraw = ::shouldDraw) { ctx, e -> drawLine(ctx, secretText(e)) }
        hudElement("Odin Compact Score", enabled = { compactScoreEnabled.value }, shouldDraw = ::shouldDraw) { ctx, e -> drawLine(ctx, compactScoreText(e)) }
        hudElement("Odin Room Secrets", enabled = { roomSecretsEnabled.value }, shouldDraw = ::shouldDraw) { ctx, e -> drawLine(ctx, roomSecretText(e)) }

        register<DungeonEvent.Score> {
            if (shownTitle || event.score < 300) return@register
            if (! scoreTitle.value && ! printWhenScore.value) return@register
            shownTitle = true

            if (scoreTitle.value) {
                ChatUtils.showTitle("&c300 Score!")
                USound.playSoundStatic(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.25f, 1f)
            }

            if (printWhenScore.value) {
                val time = NumbersUtils.formatTime(ScoreCalculation.secondsElapsed * 1000).ifEmpty { "0s" }
                val floor = LocationUtils.dungeonFloor ?: "?"
                ChatUtils.modMessage("&b${event.score} &ascore reached in &6$time &8|| &e$floor.")
            }
        }

        register<DungeonEvent.RoomEvent.onEnter> {
            val room = event.room
            if (! room.name.contains("Blood", ignoreCase = true)) return@register

            // The portal sits at a fixed spot inside the blood room; the room's own
            // corner and rotation turn those room-local coords into world coords.
            val corner = room.clayPos ?: return@register
            val rotation = 360 - (room.rotation ?: 0)
            val a = ScanUtils.getRealCoord(BlockPos(16, 69, 29), corner, rotation)
            val b = ScanUtils.getRealCoord(BlockPos(14, 69, 29), corner, rotation)

            portalBox = aabb(
                minOf(a.x, b.x), a.y - 4, minOf(a.z, b.z),
                maxOf(a.x, b.x) + 1, a.y + 5, maxOf(a.z, b.z) + 1
            )
        }

        register<RenderWorldEvent> {
            if (! highlightPortal.value || ! LocationUtils.inDungeon || LocationUtils.inBoss) return@register
            if (ScoreCalculation.score < 300) return@register
            val box = portalBox ?: return@register
            event.ctx.renderBoxBounds(box, portalColor.value, portalColor.value, outline = true, fill = true, phase = false)
        }

        register<WorldChangeEvent> {
            shownTitle = false
            portalBox = null
        }
    }

    private fun shouldDraw() = LocationUtils.inDungeon && ! (disableInBoss.value && LocationUtils.inBoss)

    // —— text builders ——

    private val neededSecrets
        get() = DungeonScanner.secretCount.let { total ->
            val required = requiredSecretRatio()
            if (required <= 0.0) total else ceil(total * required).toInt()
        }

    /** Fraction of the room secrets needed for full secret score on this floor. */
    private fun requiredSecretRatio() = when (LocationUtils.dungeonFloor) {
        "E", "F1" -> 0.3
        "F2" -> 0.4
        "F3" -> 0.5
        "F4" -> 0.6
        "F5" -> 0.7
        "F6" -> 0.85
        else -> 1.0
    }

    private fun secretText(example: Boolean): String {
        if (example) return "&7Secrets: &b12&7-&e24&7-&c31"

        val found = ScoreCalculation.foundSecrets
        val needed = neededSecrets
        val total = DungeonScanner.secretCount

        return "&7Secrets: &b$found&7-&e${(needed - found).coerceAtLeast(0)}&7-&c$total"
    }

    private fun scoreText(example: Boolean) =
        if (example) "&7Score: &a300" else "&7Score: " + colorizeScore(ScoreCalculation.score)

    private fun cryptText(example: Boolean) =
        if (example) "&7Crypts: &a5" else "&7Crypts: " + colorizeCrypts(ScoreCalculation.cryptsCount.coerceAtMost(5))

    private fun compactScoreText(example: Boolean): String {
        if (example) return "&7Score: &a300 &7(&6+4?&7)"

        // What the still-missing bonus objectives are worth, so you know how much
        // score is one mimic away.
        val missing = (if (ScoreCalculation.mimicKilled) 0 else 2) +
            (if (ScoreCalculation.princeKilled) 0 else 1) +
            (if (ScoreCalculation.batKilled) 0 else 1)

        return buildString {
            append("&7Score: ")
            append(colorizeScore(ScoreCalculation.score))
            if (missing > 0) append(" &7(&6+$missing?&7)")
        }
    }

    private fun roomSecretText(example: Boolean): String {
        if (example) return "&a2&7/&a2"

        val room = ScanUtils.currentRoom ?: return ""
        val found = room.foundSecrets
        val max = room.data.secrets

        val color = when {
            found * 2 < max -> "&c"
            found * 4 < max * 3 -> "&e"
            else -> "&a"
        }
        return "$color$found&7/$color$max"
    }

    private fun bottomLeftText(example: Boolean): String {
        if (example) return "&7Deaths: &a0"

        return if (deathsOrUnfound.value == 0) "&7Deaths: " + colorizeDeaths(ScoreCalculation.deathCount)
        else {
            // Secrets in rooms nobody has scanned yet: total minus what the known
            // rooms account for.
            val known = DungeonScanner.uniqueRooms.values.sumOf { it.data.secrets }
            "&7Unfound: &e${(DungeonScanner.secretCount - known).coerceAtLeast(0)}"
        }
    }

    private fun mimicText(example: Boolean): String {
        val mimic = if (example || ScoreCalculation.mimicKilled) "&a" else "&c"
        val prince = if (example || ScoreCalculation.princeKilled) "&a" else "&c"
        val bat = if (example || ScoreCalculation.batKilled) "&a" else "&c"
        // Odin uses emoji here, but Minecraft's font has no glyphs for them and they
        // come out as empty boxes. Short ASCII labels instead.
        return "${mimic}Mim &8| ${prince}Pri &8| ${bat}Bat"
    }

    // —— drawing ——

    /** One-line HUD elements all share this body. */
    private fun drawLine(ctx: GuiGraphicsExtractor, text: String): Pair<Float, Float> {
        if (text.isEmpty()) return 0f to 0f
        ctx.drawString(text, 0f, 0f)
        return text.width().toFloat() to 9f
    }

    private fun drawFullHud(ctx: GuiGraphicsExtractor, example: Boolean): Pair<Float, Float> {
        val width = fullWidth.value.toFloat()

        val topRight = if (flipCryptsAndScore.value) cryptText(example) else scoreText(example)
        val bottomRight = if (flipCryptsAndScore.value) scoreText(example) else cryptText(example)
        val secrets = secretText(example)
        val bottomLeft = bottomLeftText(example)
        val mimic = mimicText(example)

        if (fullBackground.value) ctx.drawRect(0f, 0f, width, 19f, fullBackgroundColor.value)

        ctx.drawString(secrets, 0f, 0f)
        ctx.drawString(topRight, width - 1f - topRight.width(), 1f)
        ctx.drawString(bottomLeft, 1f, 10f)
        ctx.drawString(bottomRight, width - 1f - bottomRight.width(), 10f)

        // Centre the tracker row in whatever gap the two bottom columns leave.
        val leftEdge = 1f + bottomLeft.width()
        val rightEdge = width - 1f - bottomRight.width()
        val centerX = leftEdge + (rightEdge - leftEdge) / 2f - mimic.width() / 2f
        ctx.drawString(mimic, centerX.coerceAtLeast(leftEdge), 10f)

        return width to 19f
    }

    // —— colours, same thresholds Odin uses ——

    private fun colorizeScore(score: Int) = when {
        score < 270 -> "&c$score"
        score < 300 -> "&e$score"
        else -> "&a$score"
    }

    private fun colorizeCrypts(count: Int) = when {
        count < 3 -> "&c$count"
        count < 5 -> "&e$count"
        else -> "&a$count"
    }

    private fun colorizeDeaths(count: Int): String {
        val floor = LocationUtils.dungeonFloorNumber ?: 0
        val warn = if (floor < 6) 2 else 3
        return when {
            count == 0 -> "&a0"
            count <= warn -> "&e$count"
            count == warn + 1 -> "&c$count"
            else -> "&4$count"
        }
    }
}
