package com.github.noamm9.mixin;

import com.github.noamm9.features.impl.eppopkaextras.MotionBlur;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs the motion blur post chain at the very end of the frame, once the world
 * AND the GUI have both been composited into the main render target.
 *
 * The old hook was the mod's RenderOverlayEvent, which fires while the GUI is
 * still being SUBMITTED - anything drawn into the main target afterwards simply
 * overwrote the blurred result, which is why the blend factor looked correct in
 * chat while the screen never changed.
 *
 * require = 0 on purpose: if this exact signature does not exist in a future
 * version, the injection is skipped instead of crashing the game, and the
 * feature falls back to the older hook automatically.
 */
@Mixin(GameRenderer.class)
public abstract class MixinMotionBlurFrame {
    @Inject(
        method = "render(Lnet/minecraft/client/DeltaTracker;Z)V",
        at = @At("TAIL"),
        require = 0
    )
    private void na$motionBlurFrameEnd(CallbackInfo ci) {
        MotionBlur.onFrameHook(2);
    }
}
