package com.github.noamm9.mixin;

import com.github.noamm9.features.impl.eppopkaextras.AlwaysWater;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Always Water (part 2/2):
 *  - ignores the motion-blocking heightmap, so rain columns render below roofs
 *  - forces RAIN precipitation, so it also works in dry biomes (deserts etc.)
 *
 * The regex method selector targets every method in the class, and require=0
 * keeps the game safe if Mojang moves things around - worst case the redirect
 * silently does nothing.
 */
@Mixin(WeatherEffectRenderer.class)
public class WeatherEffectRendererMixin {
    @Redirect(
        method = "/.*/",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"),
        require = 0, expect = 0
    )
    private int noammaddons$rainThroughRoof(Level level, Heightmap.Types type, int x, int z) {
        if (AlwaysWater.INSTANCE.enabled) return level.getMinY();
        return level.getHeight(type, x, z);
    }

    @Redirect(
        method = "/.*/",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/biome/Biome$Precipitation;"),
        require = 0, expect = 0
    )
    private Biome.Precipitation noammaddons$forceRainBiome(Biome biome, BlockPos pos, int seaLevel) {
        if (AlwaysWater.INSTANCE.enabled) return Biome.Precipitation.RAIN;
        return biome.getPrecipitationAt(pos, seaLevel);
    }
}
