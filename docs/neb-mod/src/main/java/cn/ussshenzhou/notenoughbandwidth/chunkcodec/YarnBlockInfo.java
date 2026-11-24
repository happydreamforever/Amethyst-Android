package cn.ussshenzhou.notenoughbandwidth.chunkcodec;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.world.Heightmap;

/** {@link BlockInfo} read from this client's own vanilla block-state registry and heightmap predicates. */
public final class YarnBlockInfo implements BlockInfo {
    private final boolean[] air;
    private final boolean[][] heightmap;

    public YarnBlockInfo() {
        int count = Block.STATE_IDS.size();
        Heightmap.Type[] types = Heightmap.Type.values();
        air = new boolean[count];
        heightmap = new boolean[types.length][count];
        for (int id = 0; id < count; id++) {
            BlockState state = Block.STATE_IDS.get(id);
            if (state == null) continue;
            air[id] = state.isAir();
            for (int type = 0; type < types.length; type++) heightmap[type][id] = types[type].getBlockPredicate().test(state);
        }
    }

    @Override public boolean isAir(int stateId) { return stateId >= 0 && stateId < air.length && air[stateId]; }

    @Override public boolean heightmapTest(int typeId, int stateId) {
        return typeId >= 0 && typeId < heightmap.length && stateId >= 0 && stateId < air.length && heightmap[typeId][stateId];
    }

    @Override public int stateCount() { return air.length; }
}
