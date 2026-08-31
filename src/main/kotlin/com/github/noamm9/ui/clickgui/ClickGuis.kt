package com.github.noamm9.ui.clickgui

import com.github.noamm9.features.Feature
import com.github.noamm9.features.impl.dev.ClickGui
import net.minecraft.client.gui.screens.Screen

/**
 * Entry point for the config menu.
 *
 * Two menus live side by side:
 *  - [CommandDeckScreen] - the modified "Command Deck" menu (default);
 *  - [ClickGuiScreen] - the classic upstream NoammAddons panel ClickGui.
 *
 * Everything that used to talk to a single screen object goes through here, so
 * both implementations stay interchangeable and neither has to know about the
 * other.
 */
object ClickGuis {
    /** Whichever config screen is currently open, or null. */
    val open: ConfigScreen? get() = CommandDeckScreen.INSTANCE ?: ClickGuiScreen.INSTANCE

    fun newScreen(): Screen = if (ClickGui.menuStyle.value == 1) ClickGuiScreen() else CommandDeckScreen()

    fun closeOpen() = open?.let { (it as Screen).onClose() }

    /** Common surface the rest of the mod uses, no matter which menu is open. */
    interface ConfigScreen {
        var selectedFeature: Feature?
        fun openFeatureWindow(feature: Feature, preferredX: Float? = null, preferredY: Float? = null)
        fun isMouseOverConfigWindow(mouseX: Int, mouseY: Int): Boolean
    }
}
