package com.github.noamm9.mixin;

import com.github.noamm9.features.impl.eppopkaextras.MotionBlur;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The best possible hook: right before the finished main render target is
 * blitted to the screen. Nothing can overwrite the blurred image after this
 * point.
 *
 * This is the preferred hook; MixinMotionBlurFrame is the backup and the
 * RenderOverlayEvent is the last resort. MotionBlur#onFrameHook keeps whichever
 * one is latest in the frame and ignores the others, so the blur never runs
 * twice per frame even when all three are live.
 *
 * require = 0: skipped silently if the signature ever changes.
 */
@Mixin(Minecraft.class)
public abstract class MixinMotionBlurBlit {
    @Inject(
        method = "runTick(Z)V",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen()V"
        ),
        require = 0
    )
    private void na$motionBlurBeforeBlit(boolean renderLevel, CallbackInfo ci) {
        MotionBlur.onFrameHook(3);
    }
}
