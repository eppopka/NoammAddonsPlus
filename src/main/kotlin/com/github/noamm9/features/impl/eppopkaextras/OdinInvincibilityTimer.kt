package com.github.noamm9.features.impl.eppopkaextras

import com.github.noamm9.config.types.ColorSetting
import com.github.noamm9.config.types.DropdownSetting
import com.github.noamm9.config.types.ToggleSetting
import com.github.noamm9.event.impl.ChatMessageEvent
import com.github.noamm9.event.impl.TickEvent
import com.github.noamm9.event.impl.WorldChangeEvent
import com.github.noamm9.features.Feature
import com.github.noamm9.utils.ChatUtils
import com.github.noamm9.utils.NumbersUtils.toFixed
import com.github.noamm9.utils.items.ItemUtils.skyblockId
import com.github.noamm9.utils.location.LocationUtils
import com.github.noamm9.utils.render.Render2D.drawRect
import com.github.noamm9.utils.render.Render2D.drawString
import com.github.noamm9.utils.render.RenderHelper.width
import com.github.noamm9.utils.items.skullStack
import com.github.noamm9.utils.equalsOneOf
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.item.ItemStack
import java.awt.Color

/**
 * Ported from Odin (github.com/odtheking/Odin), original by odtheking.
 *
 * Tracks the three "cheat death" items: how long the invincibility window is
 * still up and how long until each one can save you again. Both timers are
 * driven by server ticks, so they stay honest through lag.
 */
object OdinInvincibilityTimer: Feature(
    description = "Odin: provides visual information about your invincibility items (Spirit/Bonzo Mask, Phoenix Pet).",
    name = "Odin: Invincibility Timer"
) {
    private val onlyInDungeons by ToggleSetting("Only In Dungeons", true)
        .section("General")
        .withDescription("Only track procs while you are in a dungeon.")

    private val showOnlyInBoss by ToggleSetting("Only In Boss", false)
        .withDescription("Only draw the HUD during the boss fight.")

    private val showWhen by DropdownSetting("Show", 0, listOf("Always", "Active or Cooldown", "When Active", "On Cooldown"))
        .withDescription("Controls which items are listed in the HUD.")

    private val showSpirit by ToggleSetting("Show Spirit Mask", true).section("Items")
    private val showBonzo by ToggleSetting("Show Bonzo Mask", true)
    private val showPhoenix by ToggleSetting("Show Phoenix Pet", true)

    private val equippedMaskColor by ColorSetting("Equipped Mask", Color(170, 0, 170), false)
        .section("Colors")
        .withDescription("Marker drawn next to the mask you are currently wearing.")

    private val invincibilityAlert by ToggleSetting("Proc Alert", true)
        .section("Alerts")
        .withDescription("Plays a sound the moment one of the items procs.")

    private val alertSound = createSoundSettings("Proc Sound", SoundEvents.NOTE_BLOCK_PLING.value()) { invincibilityAlert.value }

    private val invincibilityAnnounce by ToggleSetting("Announce In Party", false)
        .withDescription("Sends a party chat message when an item procs, with how many are now on cooldown.")

    /** Item textures and timings, copied from Odin. */
    private enum class InvincibilityType(
        val regex: Regex,
        private val maxInvincibilityTime: Int,
        val maxCooldownTime: Int,
        val skullTexture: String
    ) {
        SPIRIT(
            Regex("^Second Wind Activated! Your Spirit Mask saved your life!$"),
            60, 600,
            "9bbe721d7ad8ab965f08cbec0b834f779b5197f79da4aea3d13d253ece9dec2"
        ),
        BONZO(
            Regex("^Your (?:. )?Bonzo's Mask saved your life!$"),
            60, 3600,
            "12716ecbf5b8da00b05f316ec6af61e8bd02805b21eb8e440151468dc656549c"
        ),
        PHOENIX(
            Regex("^Your Phoenix Pet saved you from certain death!$"),
            80, 1200,
            "66b1b59bc890c9c97527787dde20600c8b86f6b9912d51a6bfcdb0e4c2aa3c97"
        );

        /** Built lazily: item stacks cannot be created before the registries load. */
        val itemStack: ItemStack by lazy { skullStack(skullTexture) }

        val displayName = name.lowercase().replaceFirstChar { it.titlecase() }

        var activeTime = 0
            private set
        var currentCooldown = 0
            private set

        fun proc() {
            activeTime = maxInvincibilityTime
            currentCooldown = maxCooldownTime
        }

        fun tick() {
            if (currentCooldown > 0) currentCooldown --
            if (activeTime > 0) activeTime --
        }

        fun reset() {
            currentCooldown = 0
            activeTime = 0
        }
    }

    override fun init() {
        hudElement("Odin Invincibility Timer") { ctx, example -> drawHud(ctx, example) }

        register<TickEvent.Server> {
            InvincibilityType.entries.forEach(InvincibilityType::tick)
        }

        register<ChatMessageEvent> {
            if (onlyInDungeons.value && ! LocationUtils.inDungeon) return@register
            val message = event.unformattedText
            val type = InvincibilityType.entries.firstOrNull { message.matches(it.regex) } ?: return@register

            type.proc()

            if (invincibilityAlert.value) alertSound.action.invoke()
            if (invincibilityAnnounce.value) {
                val used = InvincibilityType.entries.count { it.currentCooldown > 0 }
                ChatUtils.sendPartyMessage("${type.displayName} Procced! ($used/${InvincibilityType.entries.size})")
            }
        }

        register<WorldChangeEvent> {
            InvincibilityType.entries.forEach(InvincibilityType::reset)
        }
    }

    private fun drawHud(ctx: GuiGraphicsExtractor, example: Boolean): Pair<Float, Float> {
        if (! example) {
            if (onlyInDungeons.value && ! LocationUtils.inDungeon) return 0f to 0f
            if (showOnlyInBoss.value && ! LocationUtils.inBoss) return 0f to 0f
        }

        val visible = InvincibilityType.entries.filter { type ->
            if (example) return@filter true

            val itemEnabled = when (type) {
                InvincibilityType.SPIRIT -> showSpirit.value
                InvincibilityType.BONZO -> showBonzo.value
                InvincibilityType.PHOENIX -> showPhoenix.value
            }

            itemEnabled && when (showWhen.value) {
                1 -> type.activeTime > 0 || type.currentCooldown > 0
                2 -> type.activeTime > 0
                3 -> type.currentCooldown > 0
                else -> true
            }
        }

        if (visible.isEmpty()) return 0f to 0f

        val equippedHead = mc.player?.getItemBySlot(EquipmentSlot.HEAD)?.skyblockId
        var textWidth = 0f

        visible.forEachIndexed { index, type ->
            val y = index * 14f
            // Vanilla's own item call, not the mod's batching helper: the batched
            // renderer ignores the translation already sitting in the pose, so the
            // icons stayed behind while the text moved with the HUD element.
            ctx.item(type.itemStack, 0, (y - 1f).toInt())

            val equipped = when (type) {
                InvincibilityType.BONZO -> equippedHead.equalsOneOf("BONZO_MASK", "STARRED_BONZO_MASK")
                InvincibilityType.SPIRIT -> equippedHead.equalsOneOf("SPIRIT_MASK", "STARRED_SPIRIT_MASK")
                else -> false
            }
            if (equipped) ctx.drawRect(14f, y + 3f, 1f, 9f, equippedMaskColor.value)

            val text = when {
                type.activeTime > 0 -> "${(type.activeTime / 20f).toFixed(1)}s"
                type.currentCooldown > 0 -> "${(type.currentCooldown / 20f).toFixed(1)}s"
                // Plain ASCII on purpose: Minecraft's font has no glyph for a check
                // mark, so anything fancier renders as an empty box.
                else -> "OK"
            }
            val color = when {
                type.activeTime > 0 -> Color(255, 170, 0)      // gold: invincible right now
                type.currentCooldown > 0 -> Color(255, 85, 85) // red: still charging
                else -> Color(85, 255, 85)                     // green: ready
            }

            ctx.drawString(text, 16f, y + 3f, color)
            textWidth = maxOf(textWidth, text.width().toFloat())
        }

        return (textWidth + 20f) to (visible.size * 14f)
    }
}
