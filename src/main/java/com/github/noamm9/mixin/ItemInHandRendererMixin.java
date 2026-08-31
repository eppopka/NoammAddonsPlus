package com.github.noamm9.mixin;

import com.github.noamm9.features.impl.eppopkaextras.RotatingItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hook for the RotatingItem feature (eppopkaextras).
 *
 * applyItemArmTransform is the vanilla method that translates the PoseStack
 * to the held item's position in first person. Injecting at its TAIL means
 * the origin is exactly at the item's grip, so RotatingItem's rotations spin
 * the item MODEL in place instead of moving the whole arm around the screen.
 */
@Mixin(ItemInHandRenderer.class)
public class ItemInHandRendererMixin {
    @Inject(method = "applyItemArmTransform", at = @At("TAIL"))
    private void eppopkaextras$rotatingItem(PoseStack poseStack, HumanoidArm arm, float equippedProgress, CallbackInfo ci) {
        RotatingItem.applyTransform(poseStack, arm == HumanoidArm.LEFT);
    }
}
