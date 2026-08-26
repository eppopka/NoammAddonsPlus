package com.github.noamm9.ui.clickgui

import com.github.noamm9.features.impl.dev.ClickGui
import com.github.noamm9.utils.ColorUtils.withAlpha
import com.github.noamm9.utils.render.Render2D.drawString
import com.github.noamm9.utils.render.RenderHelper.width
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.awt.Color
import kotlin.math.cos
import kotlin.math.pow

/**
 * The "noammaddons+" wordmark shared by both config menus.
 *
 * The word itself gets a soft white shimmer: a highlight travels across the
 * letters and each one is lerped between a dim base and a bright peak. The
 * trailing "+" is chroma, cycling through the full hue range on its own.
 *
 * Everything is driven by wall-clock time, so the animation is framerate
 * independent and identical in both menus. Colours and speeds live in the
 * [ClickGui] feature settings.
 */
object BrandTitle {
    private const val WORD = "noammaddons"
    private const val PLUS = "+"

    /** How far apart, in letters, the shimmer peaks sit. */
    private const val WAVE_WIDTH = 4.5f

    /**
     * Draws the wordmark centred on [centerX].
     *
     * @param alpha overall opacity, so callers can fade it in with their own animations.
     * @param shadow drop shadow; the glow layer in the Command Deck passes false.
     */
    fun drawCentered(
        ctx: GuiGraphicsExtractor,
        centerX: Float,
        y: Float,
        scale: Float = 1f,
        alpha: Float = 1f,
        shadow: Boolean = true
    ) = draw(ctx, centerX - totalWidth(scale) / 2f, y, scale, alpha, shadow)

    /** Draws the wordmark with its left edge at [x]. Returns the width it took. */
    fun draw(
        ctx: GuiGraphicsExtractor,
        x: Float,
        y: Float,
        scale: Float = 1f,
        alpha: Float = 1f,
        shadow: Boolean = true
    ): Float {
        val bold = ClickGui.titleBold.value
        val time = System.currentTimeMillis() / 1000.0
        var cursor = x

        // Letters are drawn one by one: a single string can only carry one colour,
        // and the whole point here is a per-letter gradient.
        val sweep = (time * ClickGui.titleSpeed.value).toFloat()
        for ((index, char) in WORD.withIndex()) {
            val color = shimmerColor(index, sweep)
            cursor += drawChar(ctx, char.toString(), cursor, y, scale, color, alpha, bold, shadow)
        }

        if (ClickGui.titlePlus.value) {
            val hue = ((time * ClickGui.chromaSpeed.value) % 1.0).toFloat()
            val chroma = Color(Color.HSBtoRGB(hue, 0.85f, 1f))
            cursor += drawChar(ctx, PLUS, cursor, y, scale, chroma, alpha, bold, shadow)
        }

        return cursor - x
    }

    fun totalWidth(scale: Float = 1f): Float {
        val text = if (ClickGui.titlePlus.value) WORD + PLUS else WORD
        val raw = if (ClickGui.titleBold.value) text.sumOf { boldWidth(it.toString()) } else text.width()
        return raw * scale
    }

    /**
     * Position of this letter inside the travelling highlight, as a 0..1 weight.
     * Raised to a power so the peak stays narrow and the rest of the word sits
     * calmly at the base colour instead of pulsing as a whole.
     */
    private fun shimmerColor(index: Int, sweep: Float): Color {
        val phase = (index / WAVE_WIDTH) - sweep
        val wave = ((cos(phase * 2.0 * Math.PI) + 1.0) / 2.0).toFloat().pow(3f)

        val base = ClickGui.titleBaseColor.value
        val peak = ClickGui.titlePeakColor.value

        return Color(
            lerp(base.red, peak.red, wave),
            lerp(base.green, peak.green, wave),
            lerp(base.blue, peak.blue, wave)
        )
    }

    private fun lerp(a: Int, b: Int, t: Float) = (a + (b - a) * t).toInt().coerceIn(0, 255)

    /** Draws one character and returns how much horizontal space it used. */
    private fun drawChar(
        ctx: GuiGraphicsExtractor,
        char: String,
        x: Float,
        y: Float,
        scale: Float,
        color: Color,
        alpha: Float,
        bold: Boolean,
        shadow: Boolean
    ): Float {
        val text = if (bold) "§l$char" else char
        ctx.drawString(text, x, y, color.withAlpha(alpha), scale, shadow)
        return (if (bold) boldWidth(char) else char.width()) * scale
    }

    /** Bold glyphs are one pixel wider, and §l is stripped before measuring. */
    private fun boldWidth(char: String) = char.width() + 1

    /** Credit line under the wordmark. */
    fun drawCredits(ctx: GuiGraphicsExtractor, centerX: Float, y: Float, alpha: Float) {
        val a = (alpha * 255).toInt().coerceIn(0, 255)
        if (a <= 4) return

        val accent = ClickGui.currentAccent
        val base = Color(120, 125, 132, a)
        val nameA = Color(accent.red, accent.green, accent.blue, a)
        val nameB = Color(218, 119, 86, a) // warm terracotta, Claude's brand tone

        val prefix = "modified by "
        val first = "3ppopka"
        val mid = " and "
        val second = "Claude"

        var cursor = centerX - (prefix.width() + first.width() + mid.width() + second.width()) / 2f
        cursor += drawSegment(ctx, prefix, cursor, y, base)
        cursor += drawSegment(ctx, first, cursor, y, nameA)
        cursor += drawSegment(ctx, mid, cursor, y, base)
        drawSegment(ctx, second, cursor, y, nameB)
    }

    private fun drawSegment(ctx: GuiGraphicsExtractor, text: String, x: Float, y: Float, color: Color): Float {
        ctx.drawString(text, x, y, color, 1f, false)
        return text.width().toFloat()
    }
}
