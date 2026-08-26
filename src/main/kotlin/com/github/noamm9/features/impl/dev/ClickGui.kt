package com.github.noamm9.features.impl.dev

import com.github.noamm9.config.types.*
import com.github.noamm9.event.impl.KeyboardEvent
import com.github.noamm9.event.impl.MouseClickEvent
import com.github.noamm9.features.Feature
import com.github.noamm9.ui.clickgui.ClickGuis
import com.github.noamm9.ui.hud.HudEditorScreen
import com.github.noamm9.utils.GuiUtils
import gg.essential.universal.UMinecraft
import org.lwjgl.glfw.GLFW
import java.awt.Color

object ClickGui: Feature("A feature used to change the ClickGui configuration.", toggled = true) {
    val menuStyle by DropdownSetting("Menu Style", 0, listOf("Command Deck", "Classic Panels"))
        .withDescription("Command Deck is the modified /na menu. Classic Panels is the original NoammAddons ClickGui.")

    val playClickSound by ToggleSetting("Click Sound", true)
        .withDescription("Toggle for the sound that plays when you click on a setting element.")

    val customFont by ToggleSetting("Custom Font", false)
        .withDescription("Renders all mod text with the custom TTF font from assets/noammaddons/font/eppopka.ttf.")

    val theme by DropdownSetting("Color Theme", 0, listOf("Custom", "Ocean", "Crimson", "Emerald", "Violet", "Gold", "Mono"))
        .withDescription("The color scheme used by the whole /na menu.")

    val accentColor by ColorSetting("Accent Color", Color(99, 176, 217), false)
        .withDescription("Custom accent color for the menu. Used when Color Theme is set to Custom.")
        .showIf { theme.value == 0 }

    val bgOpacity by SliderSetting("Background Opacity", 0.9f, 0f, 1f, 0.05f)
        .withDescription("The opacity of the Command Deck menu background.")

    val panelSorting by DropdownSetting("Sorting", 1, listOf("A-Z Sorting", "Width Sorting", "No Sorting"))
        .withDescription("The order of the features in the panels.")

    val titleBaseColor by ColorSetting("Title Base Color", Color(150, 154, 162), false)
        .section("Title")
        .withDescription("The dim color the 'noammaddons' wordmark sits at between shimmer passes.")

    val titlePeakColor by ColorSetting("Title Peak Color", Color.WHITE, false)
        .withDescription("The bright color the shimmer highlight reaches.")

    val titleSpeed by SliderSetting("Title Speed", 0.35f, 0f, 2f, 0.05f)
        .withDescription("How fast the white shimmer travels across the letters. 0 freezes it.")

    val titlePlus by ToggleSetting("Chroma Plus", true)
        .withDescription("Appends a rainbow '+' to the wordmark.")

    val chromaSpeed by SliderSetting("Chroma Speed", 0.25f, 0.05f, 2f, 0.05f)
        .withDescription("Hue cycling speed of the '+'.")
        .showIf { titlePlus.value }

    val titleBold by ToggleSetting("Title Bold", true)
        .withDescription("Draws the wordmark in bold.")

    val titleBackdrop by ToggleSetting("Title Backdrop", true)
        .withDescription("Darkens the area behind the title, so it stays readable over the animated background.")

    val titleBackdropOpacity by SliderSetting("Backdrop Opacity", 0.85f, 0f, 1f, 0.05f)
        .withDescription("How strong the plate behind the title is.")
        .showIf { titleBackdrop.value }

    val editGuiButton by ButtonSetting("Open HUD Editor") {
        ClickGuis.closeOpen()
        GuiUtils.setScreen(HudEditorScreen())
    }.withDescription("Opens the HUD Editor Screen where you can change you HUD elements size and position.")

    private val openKeybind by KeybindSetting("Open Keybind")

    val resetButton by ButtonSetting("Reset Settings") {
        playClickSound.value = true
        customFont.reset()
        accentColor.reset()
        theme.reset()
        bgOpacity.reset()
        titleBaseColor.reset()
        titlePeakColor.reset()
        titleSpeed.reset()
        titlePlus.reset()
        chromaSpeed.reset()
        titleBold.reset()
        titleBackdrop.reset()
        titleBackdropOpacity.reset()
    }.withDescription("Reverts settings back to their original values.")

    /** The accent color actually used by the menu, based on the selected theme. */
    val currentAccent: Color
        get() = when (theme.value) {
            1 -> Color(86, 160, 255) // Ocean
            2 -> Color(235, 84, 104) // Crimson
            3 -> Color(84, 220, 144) // Emerald
            4 -> Color(170, 112, 255) // Violet
            5 -> Color(242, 192, 84) // Gold
            6 -> Color(222, 224, 228) // Mono
            else -> accentColor.value
        }

    override fun init() {
        register<KeyboardEvent.KeyPressed> {
            if (UMinecraft.currentScreenObj != null || event.action != GLFW.GLFW_PRESS) return@register
            if (! openKeybind.matches(event.keyEvent.key, mouse = false)) return@register

            GuiUtils.setScreen(ClickGuis.newScreen())
            event.isCanceled = true
        }

        register<MouseClickEvent> {
            if (UMinecraft.currentScreenObj != null || event.action != GLFW.GLFW_PRESS) return@register
            if (! openKeybind.matches(event.button, mouse = true)) return@register

            GuiUtils.setScreen(ClickGuis.newScreen())
            event.isCanceled = true
        }
    }

    override fun toggle() = Unit
}
