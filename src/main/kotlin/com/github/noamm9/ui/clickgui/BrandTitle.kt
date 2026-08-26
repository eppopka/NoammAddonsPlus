package com.github.noamm9.ui.clickgui

import com.github.noamm9.features.impl.dev.ClickGui
import com.github.noamm9.utils.ColorUtils.withAlpha
import com.github.noamm9.utils.render.Render2D.drawRect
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
     * @param backdrop darkens whatever sits behind the letters. The Command Deck
     *   draws the wordmark twice (bloom + text) and only the bloom pass wants it.
     */
    fun drawCentered(
        ctx: GuiGraphicsExtractor,
        centerX: Float,
        y: Float,
        scale: Float = 1f,
        alpha: Float = 1f,
        shadow: Boolean = true,
        backdrop: Boolean = false
    ) = draw(ctx, centerX - totalWidth(scale) / 2f, y, scale, alpha, shadow, backdrop)

    /** Draws the wordmark with its left edge at [x]. Returns the width it took. */
    fun draw(
        ctx: GuiGraphicsExtractor,
        x: Float,
        y: Float,
        scale: Float = 1f,
        alpha: Float = 1f,
        shadow: Boolean = true,
        backdrop: Boolean = false
    ): Float {
        val bold = ClickGui.titleBold.value
        val time = System.currentTimeMillis() / 1000.0
        val full = if (ClickGui.titlePlus.value) WORD + PLUS else WORD

        if (backdrop && ClickGui.titleBackdrop.value) drawBackdrop(ctx, x, y, scale, alpha)

        // Letters are drawn one by one: a single string can only carry one colour,
        // and the whole point here is a per-letter gradient.
        //
        // Each letter is placed at the measured width of everything before it,
        // NOT by summing individual letter widths: Minecraft rounds every width
        // measurement up to a whole pixel, so summing per letter accumulates that
        // rounding and visibly pulls the word apart.
        val sweep = (time * ClickGui.titleSpeed.value).toFloat()
        for ((index, char) in WORD.withIndex()) {
            val color = shimmerColor(index, sweep)
            drawChar(ctx, char.toString(), x + measure(full.take(index), bold) * scale, y, scale, color, alpha, bold, shadow)
        }

        if (ClickGui.titlePlus.value) {
            val hue = ((time * ClickGui.chromaSpeed.value) % 1.0).toFloat()
            val chroma = Color(Color.HSBtoRGB(hue, 0.85f, 1f))
            drawChar(ctx, PLUS, x + measure(WORD, bold) * scale, y, scale, chroma, alpha, bold, shadow)
        }

        return totalWidth(scale)
    }

    fun totalWidth(scale: Float = 1f): Float {
        val text = if (ClickGui.titlePlus.value) WORD + PLUS else WORD
        return measure(text, ClickGui.titleBold.value) * scale
    }

    /**
     * Soft dark plate behind the letters, so the wordmark stays readable over the
     * drifting dust and the category buttons. Three nested rectangles fake a
     * feathered edge without needing a texture.
     *
     * Public so callers that draw the wordmark in several passes (the Command Deck
     * draws a bloom layer first) can put the plate underneath all of them.
     */
    fun drawBackdropCentered(ctx: GuiGraphicsExtractor, centerX: Float, y: Float, scale: Float = 1f, alpha: Float = 1f) =
        drawBackdrop(ctx, centerX - totalWidth(scale) / 2f, y, scale, alpha)

    private fun drawBackdrop(ctx: GuiGraphicsExtractor, x: Float, y: Float, scale: Float, alpha: Float) {
        val w = totalWidth(scale)
        val h = 9f * scale
        val strength = ClickGui.titleBackdropOpacity.value * alpha
        if (strength <= 0.01f) return

        val padX = 6f * scale
        val padY = 3f * scale

        for (step in 3 downTo 1) {
            val grow = step / 3f
            val a = (strength * 150f * (1f - grow * 0.55f)).toInt().coerceIn(0, 255)
            ctx.drawRect(
                x - padX * grow,
                y - padY * grow,
                w + padX * 2f * grow,
                h + padY * 2f * grow,
                Color(4, 5, 8, a)
            )
        }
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

    /** Draws one character at an already computed position. */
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
    ) {
        val text = if (bold) "§l$char" else char
        ctx.drawString(text, x, y, color.withAlpha(alpha), scale, shadow)
    }

    /**
     * Width of a whole string, measured in one call.
     *
     * Measuring the string as a unit is what keeps the spacing right: the font
     * rounds each measurement to whole pixels, so measuring letter by letter and
     * adding the results makes the word wider than it really is.
     */
    private fun measure(text: String, bold: Boolean): Float {
        if (text.isEmpty()) return 0f
        return (if (bold) "§l$text" else text).width().toFloat()
    }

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
        val full = prefix + first + mid + second

        if (ClickGui.titleBackdrop.value) {
            val strength = ClickGui.titleBackdropOpacity.value * alpha
            val plateA = (strength * 130f).toInt().coerceIn(0, 255)
            if (plateA > 2) {
                val w = full.width().toFloat()
                ctx.drawRect(centerX - w / 2f - 4f, y - 2f, w + 8f, 12f, Color(4, 5, 8, plateA))
            }
        }

        // Segments are positioned by measuring the prefix of the whole line, for
        // the same rounding reason as the wordmark above.
        val left = centerX - full.width() / 2f
        drawSegment(ctx, prefix, left, y, base)
        drawSegment(ctx, first, left + prefix.width(), y, nameA)
        drawSegment(ctx, mid, left + (prefix + first).width(), y, base)
        drawSegment(ctx, second, left + (prefix + first + mid).width(), y, nameB)
    }

    private fun drawSegment(ctx: GuiGraphicsExtractor, text: String, x: Float, y: Float, color: Color) {
        ctx.drawString(text, x, y, color, 1f, false)
    }
}
