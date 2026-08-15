package com.github.noamm9.utils

import com.github.noamm9.NoammAddons.mc
import net.minecraft.world.entity.Entity
import kotlin.math.abs
import kotlin.math.exp

/**
 * Smoothed player hitbox / eye height values for cosmetic renders (Halo, China Hat, etc).
 *
 * Vanilla snaps the hitbox and eye height instantly when you sneak, unsneak,
 * start swimming, crawl or mount something. Anything anchored to the top of the
 * player therefore teleports up and down, which is ugly and distracting while
 * shift-walking.
 *
 * This util keeps an exponentially smoothed copy of those values. The easing is
 * framerate independent (driven by real elapsed time, not by frames), so the
 * glide takes the same amount of time at 60 and at 400 FPS. Each key tracks its
 * own timer, so several features can smooth their own values in the same frame
 * without stealing each other's delta time.
 */
object SmoothHeight {
    /** Default easing rate. Higher = snappier. 8-10 is a soft glide, 20+ is nearly instant. */
    var speed = 9.0

    /** Above this difference the value snaps instead of gliding (respawn, teleport, dimension change). */
    var snapThreshold = 1.75

    private class State(var value: Double, var lastNanos: Long)

    private val states = HashMap<String, State>()

    /**
     * Exponentially eases the stored value for [key] towards [target].
     * Call once per frame per key.
     *
     * @param rate easing rate for this key; values <= 0 disable smoothing.
     */
    fun smooth(key: String, target: Double, rate: Double = speed): Double {
        if (rate <= 0.0) {
            states.remove(key)
            return target
        }

        val now = System.nanoTime()
        val state = states[key]

        if (state == null || abs(target - state.value) > snapThreshold) {
            states[key] = State(target, now)
            return target
        }

        var dt = (now - state.lastNanos) / 1_000_000_000.0
        state.lastNanos = now

        // First frame, frame spike or paused game: hold, do not glide across the gap.
        if (dt <= 0.0 || dt > 0.5) dt = 0.0
        if (dt == 0.0) return state.value

        // Framerate independent exponential easing.
        val alpha = 1.0 - exp(- rate * dt)
        state.value += (target - state.value) * alpha
        return state.value
    }

    /** Smoothed eye height of the local player. */
    fun eyeHeight(rate: Double = speed): Double {
        val player = mc.player ?: return 0.0
        return smooth("eyeHeight", player.eyeHeight.toDouble(), rate)
    }

    /** Smoothed hitbox height (feet to top of head) of the local player. */
    fun bbHeight(rate: Double = speed): Double {
        val player = mc.player ?: return 0.0
        return smooth("bbHeight", player.bbHeight.toDouble(), rate)
    }

    /** Smoothed eye height for any entity, keyed per entity id. */
    fun eyeHeightOf(entity: Entity, rate: Double = speed): Double =
        smooth("eye_" + entity.id, entity.eyeHeight.toDouble(), rate)

    /** Smoothed hitbox height for any entity, keyed per entity id. */
    fun bbHeightOf(entity: Entity, rate: Double = speed): Double =
        smooth("bb_" + entity.id, entity.bbHeight.toDouble(), rate)

    /** Drops all cached values. */
    fun reset() = states.clear()
}
