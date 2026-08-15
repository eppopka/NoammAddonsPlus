package com.github.noamm9.features.impl.eppopkaextras

import com.github.noamm9.NoammAddons
import com.github.noamm9.features.Feature
import com.github.noamm9.event.impl.RenderOverlayEvent
import com.github.noamm9.event.impl.WorldChangeEvent
import com.github.noamm9.ui.clickgui.components.impl.SliderSetting
import com.github.noamm9.ui.clickgui.components.impl.ToggleSetting
import com.github.noamm9.utils.ChatUtils
import com.mojang.blaze3d.buffers.GpuBuffer
import com.mojang.blaze3d.buffers.Std140Builder
import com.mojang.blaze3d.pipeline.RenderTarget
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.renderer.PostChain
import net.minecraft.resources.Identifier
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.math.pow

/**
 * Motion Blur v6.
 *
 * v5 proved the hard part works: the post chain loads, the pass list is found,
 * the uniform buffer is successfully hijacked and process() runs every frame
 * ("Uniform takeover: yes"). So the plumbing is correct and only the VALUE
 * being written or the shader itself can be at fault.
 *
 * v6 therefore strips everything that differed from the known-good reference
 * implementation (MotionBlurX), so this is now a 1:1 match of a setup that is
 * confirmed working on this exact Minecraft version, plus the framerate
 * independence on top:
 *  - Linear Blending is GONE. The uniform block is a single float again and the
 *    buffer is 4 bytes, exactly like the reference. A wrong std140 buffer size
 *    is silent - no error, no crash, just a uniform that never updates - and it
 *    was the only unexplained difference left.
 *  - "Test Pattern" toggle: forces a fixed 0.9 blend, ignoring all the smart
 *    math. If Test Pattern smears heavily, the chain is fine and the problem is
 *    the blend math. If it does nothing, the chain output never reaches the
 *    screen. Either answer pins the bug down immediately.
 *  - Debug now prints the live blend factor once a second instead of a single
 *    "Running" line, so we can see what is actually being sent to the GPU.
 *
 * Requires (three I* mixin interfaces must stay DELETED):
 *  - assets/noammaddons/post_effect/motion_blur.json  (updated, single uniform)
 *  - assets/noammaddons/shaders/post/motion_blur.fsh  (updated, single uniform)
 */
object MotionBlur: Feature(
    name = "Motion Blur",
    description = "Smooth temporal motion blur with framerate independent trail length."
) {
    private val strength by SliderSetting("Strength", 55, 0, 95, 1)
        .withDescription("How much of the previous frame is kept. 40-65 feels cinematic, 80+ is very smeary.")
    private val frameIndependent by ToggleSetting("Frame Rate Independent")
        .withDescription("Keeps the blur trail the same LENGTH IN TIME no matter your FPS.")
    private val referenceFps by SliderSetting("Reference FPS", 60, 30, 240, 5)
        .withDescription("The framerate the Strength value is calibrated against.")
        .showIf { frameIndependent.value }
    private val disableInGui by ToggleSetting("Disable In GUI")
        .withDescription("Turns the blur off while a screen (inventory, chest, ClickGui) is open.")
    private val testPattern by ToggleSetting("Test Pattern")
        .withDescription("Diagnostic: forces a very heavy fixed blur. If you see nothing with this on, the post chain output is not reaching the screen.")
    private val debug by ToggleSetting("Debug")
        .withDescription("Prints the live blend factor to chat once a second.")

    private const val UNIFORM_GROUP = "MotionBlurConfig"
    private val effectId: Identifier = Identifier.fromNamespaceAndPath(NoammAddons.MOD_ID, "motion_blur")

    private var chain: PostChain? = null
    private var blendBuffer: GpuBuffer? = null
    private var ownsUniforms = false
    private var primed = false
    private var loadFailed = false
    private var lastWidth = - 1
    private var lastHeight = - 1
    private var lastFrameNanos = 0L
    private var lastDebugMs = 0L

    private var poolField: Field? = null
    private var poolFieldResolved = false
    private var processMethod: Method? = null

    private val reported = HashSet<String>()

    /**
     * Which frame hook is in charge. Higher wins, and once a better one has fired
     * the worse ones are ignored, so the blur runs exactly once per frame:
     *   3 = right before the main target is blitted to the screen (best)
     *   2 = end of GameRenderer#render
     *   1 = RenderOverlayEvent (fallback, fires too early on this MC version)
     */
    private var hookSource = 0

    init {
        register<RenderOverlayEvent> { onFrameHook(1) }
        register<WorldChangeEvent> { resetHistory() }
    }

    /** Entry point for both the mixins and the event fallback. */
    @JvmStatic
    fun onFrameHook(source: Int) {
        if (source < hookSource) return
        if (source > hookSource) {
            hookSource = source
            report(
                "hook", "&7Frame hook: " + when (source) {
                    3 -> "before blit to screen (best)"
                    2 -> "end of GameRenderer#render"
                    else -> "&eRenderOverlayEvent fallback - both mixins failed to apply"
                }
            )
        }

        renderBlur()
    }

    private fun report(key: String, msg: String) {
        if (! debug.value) return
        if (! reported.add(key)) return
        ChatUtils.modMessage("&7[MotionBlur] $msg")
    }

    private fun tick(msg: String) {
        if (! debug.value) return
        val now = System.currentTimeMillis()
        if (now - lastDebugMs < 1000L) return
        lastDebugMs = now
        ChatUtils.modMessage("&7[MotionBlur] $msg")
    }

    private fun resetHistory() {
        primed = false
        lastWidth = - 1
        lastHeight = - 1
        lastFrameNanos = 0L
    }

    private fun invalidate() {
        chain = null
        blendBuffer = null
        ownsUniforms = false
        loadFailed = false
        reported.clear()
        resetHistory()
    }

    private fun renderBlur() {
        if (! enabled) return
        if (strength.value <= 0 && ! testPattern.value) return
        if (mc.player == null || mc.level == null) return resetHistory()
        if (disableInGui.value && mc.screen != null) {
            resetHistory()
            return
        }

        val effect = getChain() ?: return
        val buffer = blendBuffer
        val target = mc.mainRenderTarget
        val pool = resourcePool() ?: run {
            report("pool", "&cCould not find the GameRenderer resource pool.")
            loadFailed = true
            return
        }

        if (target.width != lastWidth || target.height != lastHeight) {
            lastWidth = target.width
            lastHeight = target.height
            primed = false
        }

        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.0 else (now - lastFrameNanos) / 1_000_000_000.0
        lastFrameNanos = now
        if (dt <= 0.0 || dt > 0.5) primed = false

        val base = (strength.value / 100.0).coerceIn(0.0, 0.95)
        val blend = when {
            testPattern.value -> 0.9
            ! primed -> 0.0
            frameIndependent.value -> base.pow(dt * referenceFps.value.toDouble()).coerceIn(0.0, 0.99)
            else -> base
        }

        try {
            if (buffer != null && ownsUniforms) writeUniform(buffer, blend.toFloat())

            if (! invokeProcess(effect, target, pool)) {
                report("process", "&cCould not find PostChain#process(RenderTarget, ResourcePool).")
                loadFailed = true
                return
            }

            tick(
                "blend=${"%.3f".format(blend)} fps~${if (dt > 0) (1.0 / dt).toInt() else 0} " +
                    "target=${target.width}x${target.height} takeover=$ownsUniforms" +
                    if (testPattern.value) " &e[TEST]" else ""
            )
        }
        catch (e: Throwable) {
            report("exception", "&cCrashed while processing: ${e.javaClass.simpleName}: ${e.message}")
            loadFailed = true
            resetHistory()
            return
        }

        primed = true
    }

    private fun getChain(): PostChain? {
        blendBuffer?.let { if (it.isClosed) invalidate() }

        chain?.let { return it }
        if (loadFailed) return null

        return try {
            val loaded = mc.shaderManager.getPostChain(effectId, setOf(PostChain.MAIN_TARGET_ID))
            if (loaded == null) {
                report("asset", "&cPost effect '$effectId' did not load - check the asset paths and the log.")
                loadFailed = true
                return null
            }

            // 4 bytes = exactly one float, matching the single-float std140 block
            // in motion_blur.fsh. Do not change this without changing the shader.
            val buffer = RenderSystem.getDevice().createBuffer(
                { "noammaddons motion blur" },
                GpuBuffer.USAGE_UNIFORM or GpuBuffer.USAGE_MAP_WRITE,
                4
            )

            ownsUniforms = patchUniforms(loaded, buffer)
            if (! ownsUniforms) runCatching { buffer.close() }

            chain = loaded
            blendBuffer = if (ownsUniforms) buffer else null
            loaded
        }
        catch (e: Throwable) {
            report("loadException", "&cFailed to build the chain: ${e.javaClass.simpleName}: ${e.message}")
            loadFailed = true
            null
        }
    }

    /** Swaps the chain's static uniform buffer for one we can rewrite every frame. */
    private fun patchUniforms(effect: PostChain, buffer: GpuBuffer): Boolean {
        var patched = false

        for (pass in collectPasses(effect)) {
            for (field in declaredFieldsDeep(pass.javaClass)) {
                if (! Map::class.java.isAssignableFrom(field.type)) continue

                val map = runCatching { field.get(pass) }.getOrNull() as? Map<*, *> ?: continue
                if (! map.containsKey(UNIFORM_GROUP)) continue
                if (map[UNIFORM_GROUP] !is GpuBuffer) continue

                @Suppress("UNCHECKED_CAST")
                val mutable = map as MutableMap<Any?, Any?>

                if (runCatching { mutable[UNIFORM_GROUP] = buffer }.isSuccess) {
                    patched = true
                    continue
                }

                val copy = HashMap<Any?, Any?>(map)
                copy[UNIFORM_GROUP] = buffer
                if (runCatching { field.set(pass, copy) }.isSuccess) patched = true
            }
        }

        return patched
    }

    private fun collectPasses(effect: PostChain): List<Any> {
        val out = ArrayList<Any>()
        for (field in declaredFieldsDeep(effect.javaClass)) {
            if (! Collection::class.java.isAssignableFrom(field.type)) continue
            val value = runCatching { field.get(effect) }.getOrNull() as? Collection<*> ?: continue
            value.filterNotNullTo(out)
        }
        return out
    }

    private fun resourcePool(): Any? {
        val renderer = mc.gameRenderer ?: return null

        if (! poolFieldResolved) {
            poolFieldResolved = true
            poolField = declaredFieldsDeep(renderer.javaClass).firstOrNull {
                it.type.simpleName.contains("Pool", ignoreCase = true)
            }
        }

        return runCatching { poolField?.get(renderer) }.getOrNull()
    }

    private fun invokeProcess(effect: PostChain, target: RenderTarget, pool: Any): Boolean {
        val method = processMethod ?: effect.javaClass.methods.firstOrNull { m ->
            m.parameterCount == 2 &&
                m.parameterTypes[0].isInstance(target) &&
                m.parameterTypes[1].isInstance(pool)
        }?.also {
            it.isAccessible = true
            processMethod = it
        } ?: return false

        method.invoke(effect, target, pool)
        return true
    }

    private fun declaredFieldsDeep(start: Class<*>): List<Field> {
        val out = ArrayList<Field>()
        var current: Class<*>? = start
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (runCatching { field.isAccessible = true }.isFailure) continue
                out.add(field)
            }
            current = current.superclass
        }
        return out
    }

    private fun writeUniform(buffer: GpuBuffer, blend: Float) {
        RenderSystem.getDevice().createCommandEncoder().mapBuffer(buffer, false, true).use { view ->
            Std140Builder.intoBuffer(view.data()).putFloat(blend)
        }
    }
}
