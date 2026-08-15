package com.github.noamm9.mixin;

import com.github.noamm9.features.impl.eppopkaextras.ItemAura;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Item Aura, v5 hooks.
 *
 * ItemInHandRenderer#renderHandsWithItems ends with:
 *
 *     renderArmWithItem(main hand ...);   // only SUBMITS the item model
 *     renderArmWithItem(off hand ...);    // only SUBMITS the item model
 *     minecraft.gameRenderer.getFeatureRenderDispatcher().renderAllFeatures();
 *     minecraft.renderBuffers().bufferSource().endBatch();
 *
 * So nothing at all is rasterized while renderArmWithItem runs, and the final
 * no-arg endBatch() flushes render types in the buffer source's own internal
 * order - which is why both the immediate-mode (v3) and the submitCustomGeometry
 * (v4) attempts ended up underneath the item model.
 *
 * v5 splits the work in two:
 *   1. inside renderArmWithItem, only SNAPSHOT the item's pose matrix;
 *   2. at the TAIL of renderHandsWithItems - after renderAllFeatures() and after
 *      endBatch() - actually draw the aura. The item is already on screen there,
 *      the hand projection is still bound, so the aura lands on top of it.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class MixinItemAuraInHand {
    /**
     * Snapshot the item's transform. Injection point copied 1:1 from the mod's
     * existing MixinItemInHandRenderer, so the descriptor is known good.
     */
    @Inject(
        method = "renderArmWithItem",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
            shift = At.Shift.AFTER
        )
    )
    private void na$captureItemAuraPose(
        AbstractClientPlayer player,
        float frameInterp,
        float xRot,
        InteractionHand hand,
        float attack,
        ItemStack itemStack,
        float inverseArmHeight,
        PoseStack poseStack,
        SubmitNodeCollector submitNodeCollector,
        int lightCoords,
        CallbackInfo ci
    ) {
        ItemAura.captureHand(poseStack, hand, itemStack);
    }

    /** Draw the aura after the whole hand pass has been flushed to the screen. */
    @Inject(
        method = "renderHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/player/LocalPlayer;I)V",
        at = @At("TAIL")
    )
    private void na$drawItemAura(
        float frameInterp,
        PoseStack poseStack,
        SubmitNodeCollector submitNodeCollector,
        LocalPlayer player,
        int lightCoords,
        CallbackInfo ci
    ) {
        ItemAura.drawCaptured();
    }
}
