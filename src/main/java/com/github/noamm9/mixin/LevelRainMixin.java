package com.github.noamm9.mixin;

import com.github.noamm9.features.impl.eppopkaextras.AlwaysWater;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Always Water (part 1/2): makes the client think it is always raining.
 * Guarded by isClientSide so an integrated (singleplayer) server is unaffected.
 */
@Mixin(Level.class)
public class LevelRainMixin {
    @Inject(method = "getRainLevel", at = @At("HEAD"), cancellable = true, require = 0, expect = 0)
    private void noammaddons$alwaysRain(float partialTick, CallbackInfoReturnable<Float> cir) {
        if (AlwaysWater.INSTANCE.enabled && ((Level) (Object) this).isClientSide()) {
            cir.setReturnValue(1.0F);
        }
    }
}
