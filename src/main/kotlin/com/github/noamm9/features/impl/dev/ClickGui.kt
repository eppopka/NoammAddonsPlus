package com.github.noamm9.features.impl.dev

import com.github.noamm9.NoammAddons
import com.github.noamm9.features.Feature
import com.github.noamm9.ui.clickgui.ClickGuiScreen
import com.github.noamm9.ui.clickgui.components.impl.ButtonSetting
import com.github.noamm9.ui.clickgui.components.impl.ColorSetting
import com.github.noamm9.ui.clickgui.components.impl.DropdownSetting
import com.github.noamm9.ui.clickgui.components.impl.SliderSetting
import com.github.noamm9.ui.clickgui.components.impl.ToggleSetting
import com.github.noamm9.ui.hud.HudEditorScreen
import java.awt.Color

object ClickGui: Feature("A feature used to change the ClickGui configuration.", toggled = true) {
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
        .withDescription("The opacity of the /na menu background.")

    val panelSorting by DropdownSetting("Sorting", 1, listOf("A-Z Sorting", "Width Sorting", "No Sorting"))
        .withDescription("The order of the features in the panels.")

    val editGuiButton by ButtonSetting("Open HUD Editor") {
        ClickGuiScreen.onClose()
        NoammAddons.screen = HudEditorScreen()
    }.withDescription("Opens the HUD Editor Screen where you can change you HUD elements size and position.")

    val resetButton by ButtonSetting("Reset Settings") {
        playClickSound.value = true
        customFont.value = false
        accentColor.value = accentColor.defaultValue
        theme.value = theme.defaultValue
        bgOpacity.value = bgOpacity.defaultValue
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

    override fun toggle() {}
}
