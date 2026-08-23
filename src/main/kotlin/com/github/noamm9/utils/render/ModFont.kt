package com.github.noamm9.utils.render

import com.github.noamm9.NoammAddons.MOD_ID
import com.github.noamm9.features.impl.dev.ClickGui
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FontDescription
import net.minecraft.resources.Identifier

/**
 * Optional custom TTF font for every string the mod renders.
 *
 * The font itself lives in assets/noammaddons/font/custom.json, which points at
 * assets/noammaddons/font/eppopka.ttf. It is opt-in through the "Custom Font"
 * setting in the ClickGui feature; when it is off, everything falls back to the
 * plain vanilla font, exactly like upstream.
 */
object ModFont {
    private val CUSTOM_FONT = FontDescription.Resource(Identifier.fromNamespaceAndPath(MOD_ID, "custom"))

    val enabled get() = ClickGui.customFont.value

    /**
     * Wraps a legacy-color-coded string into a component, applying the custom
     * font when it is enabled.
     */
    fun styled(str: String): Component {
        if (! enabled) return Component.literal(str)
        // Bold (§l) has no matching TTF face, so it renders broken. Strip it.
        val cleaned = str.replace("§l", "").replace("§L", "")
        return Component.literal(cleaned).withStyle { it.withFont(CUSTOM_FONT) }
    }
}
