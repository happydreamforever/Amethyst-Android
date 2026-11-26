package cn.ussshenzhou.notenoughbandwidth.mixin;

import cn.ussshenzhou.notenoughbandwidth.genspike.BaselineServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.LightType;
import net.minecraft.world.StructureWorldAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Makes the hidden baseline world generate as the Paper server's does. During terrain generation Paper
 * answers a light query with darkness until the chunk has been lit; vanilla answers with whatever its light
 * engine holds, so plants that look at the light (mushrooms, and through the random numbers they use, what is
 * placed after them) came out differently. Only {@link BaselineServer} worlds are changed; every other world
 * keeps vanilla behaviour.
 */
@Mixin(ChunkRegion.class)
public abstract class BaselineRegionLightMixin implements StructureWorldAccess {
    @Override
    public int getLightLevel(LightType type, BlockPos pos) {
        if (nebUnlit(pos)) return 0;
        return this.getLightingProvider().get(type).getLightLevel(pos);
    }

    @Override
    public int getBaseLightLevel(BlockPos pos, int ambientDarkness) {
        if (nebUnlit(pos)) return 0;
        return this.getLightingProvider().getLight(pos, ambientDarkness);
    }

    @Unique
    private boolean nebUnlit(BlockPos pos) {
        return this.getServer() instanceof BaselineServer && !this.getChunk(pos.getX() >> 4, pos.getZ() >> 4).isLightOn();
    }
}
