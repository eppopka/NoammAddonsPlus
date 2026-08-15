package com.github.noamm9.ui.clickgui

import com.github.noamm9.NoammAddons
import com.github.noamm9.config.Config
import com.github.noamm9.features.Feature
import com.github.noamm9.features.FeatureManager
import com.github.noamm9.features.impl.dev.ClickGui
import com.github.noamm9.features.impl.general.CommandShortcuts
import com.github.noamm9.features.impl.misc.sound.SoundManager
import com.github.noamm9.ui.clickgui.components.Setting
import com.github.noamm9.ui.clickgui.components.Style
import com.github.noamm9.ui.clickgui.components.impl.CategorySetting
import com.github.noamm9.ui.clickgui.components.impl.SeparatorSetting
import com.github.noamm9.ui.clickgui.enums.CategoryType
import com.github.noamm9.ui.gui.CommandShortcutsScreen
import com.github.noamm9.ui.gui.SoundManagerScreen
import com.github.noamm9.ui.utils.Animation
import com.github.noamm9.ui.utils.MouseHelper
import com.github.noamm9.ui.utils.Resolution
import com.github.noamm9.ui.utils.TextInputHandler
import com.github.noamm9.utils.ColorUtils.withAlpha
import com.github.noamm9.utils.render.Render2D
import com.github.noamm9.utils.render.Render2D.width
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import java.awt.Color
import kotlin.math.*
import kotlin.random.Random

/**
 * "Command Deck" ClickGui — v5.
 *
 * Everything from v4 (idle dial -> sidebar morph, card grid, glassy settings
 * panel, Ctrl+F search) plus:
 *
 *  - OPEN/CLOSE: the dial zooms in with a springy overshoot (staggered per
 *    category) and collapses back into the center before the screen closes.
 *  - LIVING BACKGROUND: drifting dust particles connected by faint
 *    "constellation" lines; they twinkle and scatter away from the cursor.
 *  - PARALLAX: every layer (dust, dial, grid, title) shifts slightly with
 *    the cursor at a different depth, giving the deck a 3D feel.
 *  - SHOCKWAVE: toggling a feature fires a ring that ripples across the
 *    grid — nearby cards bump up and flash as the wave passes through them.
 *  - GLOBAL SEARCH: typing with no category selected searches EVERY
 *    category at once; results show their category tag on the card.
 *  - SPRING PANEL: the settings panel opens with spring physics and lags
 *    slightly behind the cursor while dragged.
 */
object ClickGuiScreen : Screen(Component.literal("ClickGUI")) {

    // —— layout constants ——
    private const val colX = 20f
    private const val colW = 132f
    private const val colBtnH = 34f
    private const val colGap = 42f
    private const val colY0 = 82f
    private const val gridX0 = 182f
    private const val cardH = 34f
    private const val cardGap = 8f
    private const val CLOSE_MS = 260L
    private const val WAVE_MS = 650f

    // —— state ——
    private var openTime = 0L
    private var closeStart = 0L
    private var reallyClosing = false
    private var lastNs = 0L
    private var selCategory: CategoryType? = null
    private var selFeature: Feature? = null
    private var renderFeature: Feature? = null // kept while the close animation plays

    private val morphAnim = Animation(320)     // idle dial -> sidebar + grid
    private var categorySelectTime = 0L
    private val cardAppear = mutableMapOf<Feature, Animation>()

    private var gridScroll = 0f
    private var gridScrollTarget = 0f
    private var panelScroll = 0f
    private var panelScrollTarget = 0f

    var searchQuery = ""
    private val searchHandler = TextInputHandler(
        textProvider = { searchQuery },
        textSetter   = { if (it != searchQuery) { searchQuery = it; onQueryChanged() } }
    )

    // —— spring physics ——
    private class Spring(start: Float, private val stiffness: Float, private val damping: Float) {
        var value = start
        var target = start
        private var vel = 0f
        fun update(dt: Float): Float {
            // Integrate in small fixed substeps instead of one big jump.
            //
            // This is what made the whole GUI fly off screen after Alt+Tab: the first
            // frame back is a huge one, and with damping = 26 any step above ~1/26 s
            // makes (1 - damping * dt) go NEGATIVE, so the velocity flips sign and gets
            // amplified instead of damped. The panel launches away and then takes a
            // couple of seconds to oscillate back. Substepping keeps the integration
            // stable no matter how long the frame was.
            var remaining = dt.coerceIn(0f, 0.25f)
            while (remaining > 0f) {
                val step = if (remaining < MAX_STEP) remaining else MAX_STEP
                vel += (target - value) * stiffness * step
                vel *= (1f - damping * step).coerceAtLeast(0f)
                value += vel * step
                remaining -= step
            }
            return value
        }
        fun snap(v: Float) { value = v; target = v; vel = 0f }

        private companion object {
            /** 240 Hz substeps: stable for every stiffness/damping pair used here. */
            const val MAX_STEP = 1f / 240f
        }
    }

    private val panelPop  = Spring(0f, 240f, 17f)  // panel zoom, slight overshoot
    private val panelPosX = Spring(0f, 380f, 26f)  // drag lag
    private val panelPosY = Spring(0f, 380f, 26f)

    // —— living background ——
    private class Dust(var x: Float, var y: Float, val vx: Float, val vy: Float, val size: Float, val phase: Float)
    private val dust = ArrayList<Dust>()

    // —— toggle shockwaves ——
    private class Wave(val x: Float, val y: Float, val born: Long, val on: Boolean)
    private val waves = ArrayList<Wave>()

    // —— parallax ——
    private var parX = 0f
    private var parY = 0f

    private data class Box(val x: Float, val y: Float, val w: Float, val h: Float) {
        fun hit(mx: Number, my: Number) = mx.toFloat() in x..(x + w) && my.toFloat() in y..(y + h)
    }
    private val catBoxes  = mutableMapOf<CategoryType, Box>()
    private val cardBoxes = mutableMapOf<Feature, Box>()
    private var panelBox: Box? = null
    private var panelHeaderBox: Box? = null

    // settings panel dragging (targets; springs chase them)
    private var panelOffX = 0f
    private var panelOffY = 0f
    private var panelDragStart: Pair<Float, Float>? = null
    private var panelDragOrigin = Pair(0f, 0f)
    private var panelDragMoved = false

    // —— compat with the rest of the mod ——
    var selectedFeature: Feature?
        get() = selFeature
        set(v) { if (v == null) selFeature = null else openFeatureWindow(v) }

    fun openFeatureWindow(feature: Feature, preferredX: Float? = null, preferredY: Float? = null) {
        if (selCategory != feature.category) selectCategory(feature.category)
        selFeature = feature
        renderFeature = feature
        panelScrollTarget = 0f
        panelScroll = 0f
        panelOffX = preferredX ?: 0f
        panelOffY = preferredY ?: 0f
        panelPosX.snap(panelOffX)
        panelPosY.snap(panelOffY)
        panelDragStart = null
        panelDragMoved = false
    }

    fun isMouseOverConfigWindow(mouseX: Int, mouseY: Int): Boolean {
        if (selFeature == null) return false
        return panelBox?.hit(mouseX, mouseY) == true
    }

    // —— helpers ——
    private fun elapsed() = (System.currentTimeMillis() - openTime) / 1000.0

    private fun rgba(a: Int, r: Int, g: Int, b: Int) =
        Color(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255), a.coerceIn(0, 255))

    private fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun easeOutCubic(t: Float) = 1f - (1f - t).pow(3)

    private fun easeOutBack(t: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val u = t - 1f
        return 1f + c3 * u * u * u + c1 * u * u
    }

    private fun label(cat: CategoryType) = when (cat) {
        CategoryType.FLOOR7 -> "Floor 7"
        CategoryType.EPPOPKAEXTRAS -> "eppopka extras"
        // Enum constants are SCREAMING_CASE (e.g. GENERAL, DUNGEON) - turn those into
        // normal Title Case instead of showing them in raw all-caps.
        else -> cat.name.split("_").joinToString(" ") { part -> part.lowercase().replaceFirstChar { it.titlecase() } }
    }

    private fun visibleFeatures(cat: CategoryType?): List<Feature> {
        cat ?: return emptyList()
        val all = FeatureManager.getFeaturesByCategory(cat)
        return if (searchQuery.isBlank()) all else all.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }

    private fun globalSearchResults(): List<Feature> =
        if (searchQuery.isBlank()) emptyList()
        else CategoryType.entries
            .flatMap { FeatureManager.getFeaturesByCategory(it) }
            .filter { it.name.contains(searchQuery, ignoreCase = true) }
            .distinct()

    private fun visibleSettings(f: Feature): List<Setting<*>> =
        f.configSettings.filter { it.visibility.invoke() && it !is CategorySetting && it !is SeparatorSetting }

    private fun selectCategory(cat: CategoryType) {
        selCategory = cat
        selFeature = null
        categorySelectTime = System.currentTimeMillis()
        gridScroll = 0f
        gridScrollTarget = 0f
        FeatureManager.getFeaturesByCategory(cat).forEach { cardAppear.getOrPut(it) { Animation(230) }.set(0f) }
    }

    private fun deselectAll() {
        selCategory = null
        selFeature = null
        gridScrollTarget = 0f
    }

    private fun onQueryChanged() {
        categorySelectTime = System.currentTimeMillis()
        gridScroll = 0f
        gridScrollTarget = 0f
        val affected = if (selCategory != null) visibleFeatures(selCategory) else globalSearchResults()
        affected.forEach { cardAppear.getOrPut(it) { Animation(230) }.set(0f) }
    }

    /** Starts the closing animation (the real close happens when it ends). */
    private fun beginClose() {
        if (closeStart == 0L) closeStart = System.currentTimeMillis()
    }

    // —— render ——
    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val now = System.currentTimeMillis()
        if (openTime == 0L) {
            openTime = now
            closeStart = 0L
            reallyClosing = false
            lastNs = 0L
            panelPop.snap(0f)
        }
        if (closeStart > 0L && now - closeStart >= CLOSE_MS) {
            reallyClosing = true
            onClose()
            return
        }

        // frame delta for physics (springs / particles), clamped against hitches
        val ns = System.nanoTime()
        // Alt+Tab, a lag spike or a resource reload can leave a multi-second gap here.
        // Clamp hard so time-independent animations do not leap, and let the springs
        // substep internally so they stay stable.
        val rawDt = if (lastNs == 0L) 0.016f else (ns - lastNs) / 1e9f
        val dt = rawDt.coerceIn(0.001f, 0.05f)
        lastNs = ns

        // Coming back from Alt+Tab: Minecraft stops rendering while the window sits in
        // the background, so the first frame back carries a multi-second gap. Without
        // this, every animation starts replaying from its beginning and the buttons
        // slowly fly in again - which is exactly the "wait a few seconds for the
        // buttons" annoyance. Fast-forward everything to its settled state instead:
        // nothing travels across the screen, it is simply already in place.
        if (rawDt > 0.2f) {
            val settled = now - 2000L
            if (openTime > settled) openTime = settled
            if (categorySelectTime > settled) categorySelectTime = settled
            morphAnim.set(if (selCategory != null || searchQuery.isNotBlank()) 1f else 0f)
            cardAppear.values.forEach { it.set(1f) }
            panelPop.snap(if (selFeature != null) 1f else 0f)
            panelPosX.snap(panelOffX)
            panelPosY.snap(panelOffY)
            waves.clear()
        }

        Resolution.refresh()
        Resolution.push(context)

        val mX = Resolution.getMouseX(mouseX.toDouble())
        val mY = Resolution.getMouseY(mouseY.toDouble())
        TooltipManager.reset()
        catBoxes.clear()
        cardBoxes.clear()
        panelBox = null
        panelHeaderBox = null

        val W = Resolution.width
        val H = Resolution.height
        val cx = W / 2f
        val cy = H / 2f
        val t = elapsed()
        val ac = Style.accentColor

        // open / close envelope
        val openLin = ((now - openTime).coerceAtMost(600L)) / 600f
        val closeLin = if (closeStart > 0L) ((now - closeStart) / CLOSE_MS.toFloat()).coerceIn(0f, 1f) else 0f
        val fade = easeOutCubic(openLin) * (1f - closeLin * closeLin)
        val dialZoom = easeOutBack(openLin) * (1f - closeLin * closeLin * closeLin)

        // parallax follows the cursor smoothly, each layer at its own depth
        val pk = (dt * 8f).coerceAtMost(1f)
        parX += ((mX.toFloat() / W * 2f - 1f) - parX) * pk
        parY += ((mY.toFloat() / H * 2f - 1f) - parY) * pk

        val searching = selCategory == null && searchQuery.isNotBlank()
        morphAnim.update(if (selCategory != null || searching) 1f else 0f)
        panelPop.target = if (selFeature != null) 1f else 0f
        val p = panelPop.update(dt).coerceIn(0f, 1.15f)
        val pA = p.coerceIn(0f, 1f)
        if (selFeature != null) renderFeature = selFeature
        val m = morphAnim.value

        gridScroll += (gridScrollTarget - gridScroll) * 0.25f
        panelScroll += (panelScrollTarget - panelScroll) * 0.25f

        waves.removeAll { now - it.born > WAVE_MS }
        fun waveKick(x: Float, y: Float): Float {
            var k = 0f
            waves.forEach { w ->
                val age = (now - w.born) / WAVE_MS
                val r = age * 440f
                val d = sqrt((x - w.x) * (x - w.x) + (y - w.y) * (y - w.y))
                k += exp(-((d - r) * (d - r)) / (2f * 26f * 26f)) * (1f - age)
            }
            return k.coerceIn(0f, 1f)
        }

        // background: opacity + color tint follow the ClickGui feature settings
        val bgA = fade * ClickGui.bgOpacity.value
        context.fillGradient(
            0, 0, W.toInt(), H.toInt(),
            rgba((235 * bgA).toInt(), 6 + (ac.red * 0.055f).toInt(), 8 + (ac.green * 0.055f).toInt(), 11 + (ac.blue * 0.055f).toInt()).rgb,
            rgba((250 * bgA).toInt(), 3 + (ac.red * 0.03f).toInt(), 4 + (ac.green * 0.03f).toInt(), 6 + (ac.blue * 0.03f).toInt()).rgb
        )

        // living dust: drifts, wraps around edges, scatters away from cursor
        if (dust.isEmpty()) repeat(70) {
            dust += Dust(
                Random.nextFloat() * W, Random.nextFloat() * H,
                Random.nextFloat() * 16f - 8f, Random.nextFloat() * 16f - 8f,
                1f + Random.nextFloat() * 1.6f, Random.nextFloat() * 6.283f
            )
        }
        dust.forEach { d ->
            d.x += d.vx * dt
            d.y += d.vy * dt
            if (d.x < -6f) d.x += W + 12f
            if (d.x > W + 6f) d.x -= W + 12f
            if (d.y < -6f) d.y += H + 12f
            if (d.y > H + 6f) d.y -= H + 12f
            val ddx = d.x - mX.toFloat()
            val ddy = d.y - mY.toFloat()
            val dist = sqrt(ddx * ddx + ddy * ddy)
            if (dist in 0.5f..90f) {
                val push = (90f - dist) / 90f * 55f * dt
                d.x += ddx / dist * push
                d.y += ddy / dist * push
            }
        }
        // deeper (bigger) particles get more parallax
        fun dustX(d: Dust) = d.x - parX * (3f + d.size * 2.5f)
        fun dustY(d: Dust) = d.y - parY * (2f + d.size * 2f)
        // faint constellation lines between close particles
        for (i in dust.indices) {
            val a = dust[i]
            for (j in i + 1 until min(dust.size, i + 7)) {
                val b = dust[j]
                val dx = dustX(b) - dustX(a)
                val dy = dustY(b) - dustY(a)
                val dsq = dx * dx + dy * dy
                if (dsq > 55f * 55f) continue
                val la = ((1f - sqrt(dsq) / 55f) * 34f * fade).toInt()
                if (la <= 3) continue
                for (s in 1..4) {
                    val pr = s / 5f
                    Render2D.drawRect(context, dustX(a) + dx * pr - 0.5f, dustY(a) + dy * pr - 0.5f, 1f, 1f, ac.withAlpha(la))
                }
            }
        }
        dust.forEach { d ->
            val tw = (sin(t * 1.3 + d.phase) * 0.5 + 0.5).toFloat()
            Render2D.drawRect(context, dustX(d), dustY(d), d.size, d.size, ac.withAlpha(((26 + 74 * tw) * fade).toInt()))
        }

        // satellite dots orbiting the title (idle only)
        val dotAlpha = ((1f - m) * fade * 90).toInt()
        if (dotAlpha > 4) {
            for (i in 0 until 14) {
                val a = Math.toRadians(t * 24 + i * (360.0 / 14))
                Render2D.drawRect(
                    context,
                    cx - parX * 10f + cos(a).toFloat() * 132f * dialZoom,
                    cy - parY * 8f + sin(a).toFloat() * 84f * dialZoom,
                    2f, 2f, ac.withAlpha(dotAlpha)
                )
            }
        }

        // title: center (idle) -> docked top (focus), pops in with the open anim
        val titleX = lerpF(cx, gridX0 + (W - gridX0 - 24f) / 2f, m) - parX * lerpF(8f, 3f, m)
        val titleY = lerpF(cy - 10f, 34f, m) + (1f - easeOutCubic(openLin)) * 14f
        val titleScale = lerpF(2f, 1.3f, m) * (0.85f + 0.15f * easeOutBack(openLin))
        val pulse = (sin(t * 1.5) * 0.5 + 0.5).toFloat()
        Render2D.drawCenteredString(context, "§lnoammaddons", titleX, titleY - 1f, ac.withAlpha(((60 + 50 * pulse) * fade).toInt()), titleScale + 0.25f, false)
        Render2D.drawCenteredString(context, "§lnoammaddons", titleX, titleY, rgba((250 * fade).toInt(), 240, 242, 246), titleScale)
        val subA = ((1f - m) * fade * 160).toInt()
        if (subA > 4) {
            // colored credit line: "modified by <accent>3ppopka and <claude-orange>Claude Fable 5"
            val subBase = rgba(subA, 120, 125, 132)
            val subName1 = rgba(subA, ac.red, ac.green, ac.blue)      // your own theme accent color
            val subName2 = rgba(subA, 218, 119, 86)                    // warm terracotta, Claude's brand tone
            val prefix = "modified by "
            val name1 = "3ppopka"
            val mid = " and "
            val name2 = "Claude Fable 5"
            var sx = cx - (prefix.width() + name1.width() + mid.width() + name2.width()) / 2f
            Render2D.drawString(context, prefix, sx, cy + 15f, subBase, 1f, false); sx += prefix.width()
            Render2D.drawString(context, name1, sx, cy + 15f, subName1, 1f, false); sx += name1.width()
            Render2D.drawString(context, mid, sx, cy + 15f, subBase, 1f, false); sx += mid.width()
            Render2D.drawString(context, name2, sx, cy + 15f, subName2, 1f, false)
        }

        // categories: orbit (idle) -> left sidebar (focus), staggered fly-in
        val cats = CategoryType.entries.toList()
        cats.forEachIndexed { i, cat ->
            val catOpen = easeOutBack(((now - openTime - i * 40L).coerceIn(0L, 420L)) / 420f) *
                (1f - closeLin * closeLin * closeLin)
            val catA = catOpen.coerceIn(0f, 1f)

            val ang = Math.toRadians(-90.0 + i * (360.0 / cats.size) + t * 7.0)
            val orbitX = cx - parX * 12f + cos(ang).toFloat() * 205f * catOpen
            val orbitY = cy - parY * 9f + sin(ang).toFloat() * 128f * catOpen
            val dockX = colX + colW / 2f
            val dockY = colY0 + i * colGap + colBtnH / 2f

            val x = lerpF(orbitX, dockX, m)
            val y = lerpF(orbitY, dockY, m)
            val w = lerpF(118f, colW, m)
            val h = lerpF(30f, colBtnH, m)
            val bx = x - w / 2f
            val by = y - h / 2f

            val isSel = cat == selCategory
            val hover = Box(bx, by, w, h).hit(mX, mY)
            catBoxes[cat] = Box(bx, by, w, h)

            val f2 = fade * lerpF(catA, 1f, m)

            // connector line in idle mode
            val lineA = ((1f - m) * f2 * 55).toInt()
            if (lineA > 4) {
                val steps = 14
                for (sIdx in 0..steps) {
                    if (sIdx % 2 == 0) continue
                    val pr = sIdx / steps.toFloat()
                    Render2D.drawRect(context, lerpF(cx, x, pr) - 1f, lerpF(cy, y, pr) - 1f, 2f, 2f, ac.withAlpha(lineA))
                }
            }

            val bgA2 = (f2 * if (isSel) 235 else if (hover) 215 else 175).toInt()
            Render2D.drawRect(context, bx, by, w, h, if (isSel) rgba(bgA2, 16, 24, 32) else rgba(bgA2, 13, 15, 19))
            val border = if (isSel || hover) ac.withAlpha((f2 * 255).toInt()) else rgba((f2 * 90).toInt(), 85, 95, 105)
            Render2D.drawBorder(context, bx, by, w, h, border)
            if (isSel) Render2D.drawRect(context, bx, by, 3f, h, ac.withAlpha((f2 * 255).toInt()))
            Render2D.drawRect(context, bx, by, w, 1.5f, ac.withAlpha((f2 * if (isSel || hover) 220 else 70).toInt()))

            val txtCol = if (isSel) Color.WHITE else rgba(230, 205, 210, 216)
            Render2D.drawCenteredString(context, "§l${label(cat)}", x, y - 5f, txtCol.withAlpha((255 * f2).toInt()), 1.15f)
        }

        // feature card grid (category view OR global search results)
        val gridFeatures: List<Feature> = when {
            selCategory != null -> visibleFeatures(selCategory)
            searching -> globalSearchResults()
            else -> emptyList()
        }
        if ((selCategory != null || searching) && m > 0.05f) {
            val gx0 = gridX0
            val gx1 = W - 24f
            val gy0 = 62f
            val gy1 = H - 52f
            val areaW = gx1 - gx0

            val cols = max(2, (areaW / 165f).toInt())
            val cardW = (areaW - (cols - 1) * cardGap) / cols
            val rows = ceil(gridFeatures.size / cols.toFloat()).toInt()
            val contentH = rows * (cardH + cardGap)
            val maxScroll = max(0f, contentH - (gy1 - gy0))
            gridScrollTarget = gridScrollTarget.coerceIn(0f, maxScroll)

            val gridDim = 1f - 0.65f * pA

            if (searching && gridFeatures.isEmpty()) {
                Render2D.drawCenteredString(context, "§8nothing found", gx0 + areaW / 2f, (gy0 + gy1) / 2f, Color.GRAY, 1.1f, false)
            }

            gridFeatures.forEachIndexed { i, feature ->
                val appear = cardAppear.getOrPut(feature) { Animation(230) }
                appear.update(if (now - categorySelectTime >= i * 16L) 1f else 0f)
                val av = appear.value * m
                if (av <= 0.05f) return@forEachIndexed

                val col = i % cols
                val row = i / cols
                val px = gx0 + col * (cardW + cardGap) - parX * 4f
                val pyBase = gy0 + row * (cardH + cardGap) - gridScroll + (1f - appear.value) * 20f - parY * 3f
                val kick = waveKick(px + cardW / 2f, pyBase + cardH / 2f)
                val py = pyBase - kick * 4f

                if (py + cardH < gy0 - 4f || py > gy1 + 4f) return@forEachIndexed
                val edge = min(((py + cardH - gy0) / 12f).coerceIn(0f, 1f), ((gy1 - py) / 12f).coerceIn(0f, 1f))
                val aMul = av * edge * gridDim * fade
                if (aMul <= 0.05f) return@forEachIndexed
                val a255 = (255 * aMul).toInt()

                val hover = pA < 0.5f && Box(px, py, cardW, cardH).hit(mX, mY) && mY >= gy0 && mY <= gy1
                cardBoxes[feature] = Box(px, py, cardW, cardH)

                Render2D.drawRect(context, px, py, cardW, cardH, rgba((a255 * 0.82f).toInt(), 14, 16, 21))
                val bCol = when {
                    feature.enabled -> ac.withAlpha(a255)
                    hover -> rgba(a255, 140, 150, 160)
                    else -> rgba((a255 * 0.45f).toInt(), 80, 90, 100)
                }
                Render2D.drawBorder(context, px, py, cardW, cardH, bCol)
                if (kick > 0.04f) Render2D.drawBorder(context, px, py, cardW, cardH, ac.withAlpha((a255 * kick).toInt()))
                if (feature.enabled) Render2D.drawRect(context, px, py, 3f, cardH, ac.withAlpha(a255))

                // status dot + name
                val dotCol = if (feature.enabled) ac.withAlpha(a255) else rgba((a255 * 0.5f).toInt(), 110, 115, 122)
                Render2D.drawRect(context, px + 9f, py + cardH / 2f - 2f, 4f, 4f, dotCol)
                val nameCol = if (feature.enabled) rgba(a255, 240, 243, 247) else rgba((a255 * 0.8f).toInt(), 185, 190, 198)
                Render2D.drawString(context, feature.name, px + 19f, py + cardH / 2f - 4f, nameCol)

                if (searching) {
                    val tag = label(feature.category)
                    Render2D.drawString(context, tag, px + cardW - tag.width() * 0.8f - 9f, py + cardH / 2f - 3f, rgba((a255 * 0.5f).toInt(), 130, 138, 148), 0.8f, false)
                } else if (feature.configSettings.isNotEmpty())
                    Render2D.drawString(context, "›", px + cardW - 11f, py + cardH / 2f - 4f, rgba((a255 * 0.7f).toInt(), 150, 158, 168))

                if (hover) TooltipManager.hover(feature.description, mX, mY)
            }

            // scroll bar
            if (maxScroll > 0f && pA < 0.5f) {
                val trackH = gy1 - gy0
                val thumbH = max(24f, trackH * (trackH / contentH))
                val thumbY = gy0 + (trackH - thumbH) * (gridScroll / maxScroll)
                Render2D.drawRect(context, gx1 + 6f, gy0, 3f, trackH, rgba((40 * fade).toInt(), 255, 255, 255))
                Render2D.drawRect(context, gx1 + 6f, thumbY, 3f, thumbH, ac.withAlpha((160 * fade).toInt()))
            }
        }

        // toggle shockwave rings
        waves.forEach { w ->
            val age = (now - w.born) / WAVE_MS
            val r = age * 440f
            val wa = ((1f - age) * 110f * fade).toInt()
            if (wa <= 3) return@forEach
            val col = if (w.on) ac else Color(150, 155, 165)
            for (i in 0 until 56) {
                val ang = i * (Math.PI * 2 / 56)
                val rx = w.x + cos(ang).toFloat() * r
                val ry = w.y + sin(ang).toFloat() * r
                if (rx < 0f || rx > W || ry < 0f || ry > H) continue
                Render2D.drawRect(context, rx - 1f, ry - 1f, 2f, 2f, col.withAlpha(wa))
            }
        }

        // settings panel (spring physics: pops open, lags behind the cursor)
        val feat = renderFeature
        if (feat != null && p > 0.01f) {
            Render2D.drawRect(context, 0f, 0f, W, H, rgba((150 * pA * fade).toInt(), 0, 0, 0))

            val settings = visibleSettings(feat)
            val pw = min(380f, W - 120f)
            val listH = settings.sumOf { it.height + 8 }.toFloat()
            val ph = min(H - 90f, listH + 66f)
            panelDragStart?.let { start ->
                panelOffX = panelDragOrigin.first + (mX.toFloat() - start.first)
                panelOffY = panelDragOrigin.second + (mY.toFloat() - start.second)
                if (abs(mX.toFloat() - start.first) + abs(mY.toFloat() - start.second) > 3f) panelDragMoved = true
            }
            panelOffX = panelOffX.coerceIn(- (cx - pw / 2f) + 4f, W - pw - (cx - pw / 2f) - 4f)
            panelOffY = panelOffY.coerceIn(- (cy - ph / 2f) + 4f, H - ph - (cy - ph / 2f) - 4f)
            panelPosX.target = panelOffX
            panelPosY.target = panelOffY
            val pxx = cx - pw / 2f + panelPosX.update(dt)
            val pyy = cy - ph / 2f + (1f - p) * 26f + panelPosY.update(dt)
            val pa = (255 * pA * fade).toInt()

            panelBox = Box(pxx, pyy, pw, ph)

            Render2D.drawRect(context, pxx, pyy, pw, ph, rgba((pa * 0.94f).toInt(), 11, 13, 17))
            Render2D.drawBorder(context, pxx, pyy, pw, ph, ac.withAlpha(pa))
            Render2D.drawRect(context, pxx, pyy, pw, 2f, ac.withAlpha(pa))

            // header
            panelHeaderBox = Box(pxx, pyy, pw, 44f)
            Render2D.drawString(context, "§l${feat.name}", pxx + 14f, pyy + 10f, rgba(pa, 242, 245, 249), 1.25f)
            val stateTxt = if (feat.enabled) "ON" else "OFF"
            val stateCol = if (feat.enabled) ac.withAlpha(pa) else rgba((pa * 0.6f).toInt(), 130, 138, 148)
            val stw = stateTxt.width() + 14f
            Render2D.drawBorder(context, pxx + pw - stw - 12f, pyy + 9f, stw, 16f, stateCol)
            Render2D.drawCenteredString(context, stateTxt, pxx + pw - stw / 2f - 12f, pyy + 13f, stateCol)
            Render2D.drawString(context, "§8click header to toggle • drag to move • esc to close", pxx + 14f, pyy + 30f, rgba((pa * 0.55f).toInt(), 140, 146, 154), 0.9f, false)
            Render2D.drawRect(context, pxx + 10f, pyy + 44f, pw - 20f, 1f, rgba((pa * 0.35f).toInt(), 255, 255, 255))

            // settings list (with its own smooth scroll)
            val ly0 = pyy + 52f
            val ly1 = pyy + ph - 10f
            val maxPScroll = max(0f, listH - (ly1 - ly0))
            panelScrollTarget = panelScrollTarget.coerceIn(0f, maxPScroll)

            var yCursor = ly0 - panelScroll
            settings.forEach { st ->
                st.width = (pw - 36f).toInt()
                st.x = (pxx + 14f).toInt()
                st.y = yCursor.toInt()
                if (yCursor + st.height >= ly0 - 2f && yCursor <= ly1 + 2f) {
                    st.draw(context, mX, mY)
                    val sHov = mX >= st.x && mX <= st.x + st.width && mY >= st.y && mY <= st.y + st.height
                    if (sHov) TooltipManager.hover(st.description, mX, mY)
                }
                yCursor += st.height + 8f
            }

            if (maxPScroll > 0f) {
                val trackH = ly1 - ly0
                val thumbH = max(20f, trackH * (trackH / listH))
                val thumbY = ly0 + (trackH - thumbH) * (panelScroll / maxPScroll)
                Render2D.drawRect(context, pxx + pw - 7f, ly0, 3f, trackH, rgba((40 * fade).toInt(), 255, 255, 255))
                Render2D.drawRect(context, pxx + pw - 7f, thumbY, 3f, thumbH, ac.withAlpha((170 * fade).toInt()))
            }

            if (settings.isEmpty())
                Render2D.drawCenteredString(context, "§8no settings", cx, pyy + ph / 2f, Color.GRAY, 1f, false)
        }

        drawSearchBar(context, mX.toFloat(), mY.toFloat(), fade, searching, gridFeatures.size)
        TooltipManager.draw(context, W, H)
        Resolution.pop(context)
    }

    private fun drawSearchBar(ctx: GuiGraphicsExtractor, mX: Float, mY: Float, fade: Float, searching: Boolean, results: Int) {
        val bw = 150f
        val bh = 22f
        val bx = Resolution.width / 2 - bw / 2
        val by = Resolution.height - 32f
        Render2D.drawRect(ctx, bx, by, bw, bh, rgba((200 * fade).toInt(), 15, 15, 15))
        Render2D.drawRect(ctx, bx, by + bh - 2f, bw, 2f, if (searchHandler.listening) Style.accentColor else rgba((30 * fade).toInt(), 255, 255, 255))
        searchHandler.x = bx; searchHandler.y = by; searchHandler.width = bw; searchHandler.height = bh
        if (searchQuery.isEmpty() && !searchHandler.listening)
            Render2D.drawCenteredString(ctx, "§8Search everywhere... (Ctrl+F)", Resolution.width / 2, by + 7f, Color.GRAY, shadow = false)
        else searchHandler.draw(ctx, mX, mY)
        if (searching)
            Render2D.drawString(ctx, "§8$results found", bx + bw + 8f, by + 7f, rgba((140 * fade).toInt(), 130, 138, 148), 0.9f, false)
    }

    // —— input ——
    override fun mouseClicked(ev: MouseButtonEvent, bl: Boolean): Boolean {
        val mx = Resolution.getMouseX(ev.x)
        val my = Resolution.getMouseY(ev.y)
        val btn = ev.button()

        // level 2: settings panel
        val f = selFeature
        if (f != null) {
            visibleSettings(f).forEach { if (it.mouseClicked(mx.toDouble(), my.toDouble(), btn)) { searchHandler.listening = false; return true } }
            panelHeaderBox?.let {
                if (it.hit(mx, my)) {
                    panelDragStart = Pair(mx.toFloat(), my.toFloat())
                    panelDragOrigin = Pair(panelOffX, panelOffY)
                    panelDragMoved = false
                    return true
                }
            }
            panelBox?.let { if (it.hit(mx, my)) return true }
            selFeature = null
            Style.playClickSound(0.8f)
            return true
        }

        // level 1: feature cards
        for ((feature, box) in cardBoxes.entries.reversed()) {
            if (box.hit(mx, my)) {
                searchHandler.listening = false
                if (btn == 0) {
                    feature.toggle()
                    Style.playClickSound(1f)
                    waves += Wave(box.x + box.w / 2f, box.y + box.h / 2f, System.currentTimeMillis(), feature.enabled)
                }
                else if (btn == 1) {
                    when (feature) {
                        is SoundManager     -> NoammAddons.screen = SoundManagerScreen()
                        is CommandShortcuts -> NoammAddons.screen = CommandShortcutsScreen()
                        else -> {
                            selFeature = feature
                            renderFeature = feature
                            panelScroll = 0f
                            panelScrollTarget = 0f
                            panelOffX = 0f
                            panelOffY = 0f
                            panelPosX.snap(0f)
                            panelPosY.snap(0f)
                            panelDragStart = null
                            panelDragMoved = false
                            Style.playClickSound(1.1f)
                        }
                    }
                }
                return true
            }
        }

        // categories (works in both idle and focus modes)
        for ((cat, box) in catBoxes.entries.reversed()) {
            if (box.hit(mx, my)) {
                searchHandler.listening = false
                if (selCategory == cat) { deselectAll(); Style.playClickSound(0.8f) }
                else { selectCategory(cat); Style.playClickSound(1.1f) }
                return true
            }
        }

        if (searchHandler.mouseClicked(mx.toFloat(), my.toFloat(), ev)) return true

        // click on empty space in focus mode -> back to the dial
        if (selCategory != null) { deselectAll(); Style.playClickSound(0.8f); return true }
        return super.mouseClicked(ev, bl)
    }

    override fun mouseReleased(ev: MouseButtonEvent): Boolean {
        panelDragStart?.let {
            panelDragStart = null
            if (! panelDragMoved) {
                selFeature?.toggle()
                Style.playClickSound(1f)
                panelHeaderBox?.let { hb -> waves += Wave(hb.x + hb.w / 2f, hb.y + hb.h / 2f, System.currentTimeMillis(), selFeature?.enabled == true) }
            }
        }
        searchHandler.mouseReleased()
        selFeature?.let { f -> visibleSettings(f).forEach { it.mouseReleased(ev.button()) } }
        return super.mouseReleased(ev)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontal: Double, vertical: Double): Boolean {
        val mx = Resolution.getMouseX(mouseX)
        val my = Resolution.getMouseY(mouseY)
        if (selFeature != null) {
            visibleSettings(selFeature!!).forEach { if (it.mouseScrolled(mx, my, vertical)) return true }
            panelScrollTarget -= (vertical * 22).toFloat()
            return true
        }
        if (selCategory != null || searchQuery.isNotBlank()) {
            gridScrollTarget -= (vertical * 26).toFloat()
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical)
    }

    override fun charTyped(ev: CharacterEvent): Boolean {
        selFeature?.let { f -> visibleSettings(f).forEach { if (it.charTyped(ev.codepoint.toChar())) return true } }
        if (searchHandler.keyTyped(ev)) return true
        return super.charTyped(ev)
    }

    override fun keyPressed(ev: KeyEvent): Boolean {
        selFeature?.let { f -> visibleSettings(f).forEach { if (it.keyPressed(ev.key, ev.scancode, ev.modifiers)) return true } }
        if (ev.key == InputConstants.KEY_ESCAPE) {
            when {
                selFeature != null -> { selFeature = null; return true }
                selCategory != null -> { deselectAll(); return true }
                searchHandler.listening || searchQuery.isNotBlank() -> {
                    searchHandler.listening = false
                    if (searchQuery.isNotBlank()) { searchQuery = ""; onQueryChanged() }
                    return true
                }
            }
        }
        if (searchHandler.keyPressed(ev)) return true
        if (ev.hasControlDown() && ev.input() == GLFW.GLFW_KEY_F) { searchHandler.listening = !searchHandler.listening; return true }
        return super.keyPressed(ev)
    }

    override fun onClose() {
        // first ESC starts the closing animation; the real close happens when it ends
        if (! reallyClosing) {
            beginClose()
            return
        }
        openTime = 0L
        closeStart = 0L
        reallyClosing = false
        searchHandler.listening = false
        MouseHelper.resetCursor()
        Config.save()
        super.onClose()
    }
}
