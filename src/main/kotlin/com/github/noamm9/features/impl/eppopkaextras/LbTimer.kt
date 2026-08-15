package com.github.noamm9.features.impl.floor7

import com.github.noamm9.event.EventListener
import com.github.noamm9.event.EventPriority
import com.github.noamm9.event.impl.ChatMessageEvent
import com.github.noamm9.event.impl.TickEvent
import com.github.noamm9.event.impl.WorldChangeEvent
import com.github.noamm9.features.Feature
import com.github.noamm9.ui.clickgui.components.impl.DropdownSetting
import com.github.noamm9.ui.clickgui.components.impl.ToggleSetting
import com.github.noamm9.utils.NumbersUtils
import com.github.noamm9.utils.location.LocationUtils
import com.github.noamm9.utils.render.Render2D
import com.github.noamm9.utils.render.RenderHelper
import net.minecraft.client.gui.GuiGraphicsExtractor

object LbTimer : Feature("LB PY Helper", "LB Timer", false, 4, null) {

    private val showPrefix by ToggleSetting("Prefix", true).section("Settings")
    private val showSuffix by ToggleSetting("Suffix", true)
    private val format by DropdownSetting("Format", 0, listOf("Seconds", "Ticks"))
    private val pyLbToggle by ToggleSetting("PY LB Timer", false, 2, null).section("Main")

    private var lbTickTime = -1

    init {
        hudElement(
            "LB Timer",
            null,
            { isInF7Boss() },
            true,
            { ctx, example -> renderTimer(ctx, example) }
        )

        listeners.add(EventListener(WorldChangeEvent::class.java, EventPriority.NORMAL) {
            reset()
        })

        listeners.add(EventListener(ChatMessageEvent::class.java, EventPriority.NORMAL) { ctx ->
            if (!pyLbToggle.value || !isInF7Boss()) return@EventListener
            val event = ctx.event as ChatMessageEvent
            when (event.unformattedText) {
                "[BOSS] Storm: ENERGY HEED MY CALL!",
                "[BOSS] Storm: THUNDER LET ME BE YOUR CATALYST!" -> {
                    lbTickTime = 142
                }
                "[BOSS] Storm: I should have known that I stood no chance." -> {
                    reset()
                }
            }
        })

        listeners.add(EventListener(TickEvent.Server::class.java, EventPriority.NORMAL) {
            if (!pyLbToggle.value || !isInF7Boss()) return@EventListener
            if (lbTickTime >= 0) {
                lbTickTime--
                if (lbTickTime < 0) lbTickTime = -1
            }
        })
    }

    private fun isInF7Boss(): Boolean {
        return LocationUtils.inDungeon && LocationUtils.inBoss && LocationUtils.dungeonFloorNumber == 7
    }

    private fun reset() {
        lbTickTime = -1
    }

    private fun renderTimer(ctx: GuiGraphicsExtractor, example: Boolean): Pair<Float, Float> {
        val text = if (example) {
            "§b PY: 142"
        } else {
            if (lbTickTime == -1) return 0.0f to 0.0f
            formatTimer(lbTickTime, 142, "§bPY:")
        }
        Render2D.drawCenteredString(Render2D.INSTANCE, ctx, text, 0f, 0f, null, null, false, 56, null)
        return RenderHelper.INSTANCE.width(text).toFloat() to 9.0f
    }

    private fun formatTimer(time: Int, max: Int, prefixText: String): String {
        val color = when {
            time >= max * 0.66 -> "§a"
            time >= max * 0.33 -> "§6"
            else -> "§c"
        }
        val timeDisplay = if (format.value == 1) {
            time.toString()
        } else {
            NumbersUtils.INSTANCE.toFixed(time / 20.0f, 2)
        }
        val prefix = if (showPrefix.value) "$prefixText " else ""
        val suffix = if (showSuffix.value) {
            if (format.value == 1) "t" else "s"
        } else ""
        return prefix + color + timeDisplay + suffix
    }
}