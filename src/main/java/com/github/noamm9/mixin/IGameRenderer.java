package com.github.noamm9.mixin;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Invoker for the private GameRenderer#setPostEffect (used by MotionBlur). */
@Mixin(GameRenderer.class)
public interface IGameRenderer {
    @Invoker("setPostEffect")
    void invokeSetPostEffect(Identifier id);
}
