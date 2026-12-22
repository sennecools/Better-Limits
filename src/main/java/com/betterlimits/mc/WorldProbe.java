package com.betterlimits.mc;

import com.betterlimits.core.BlockKey;
import com.betterlimits.core.BlockProbe;
import com.betterlimits.core.LimitGroup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;

final class WorldProbe implements BlockProbe {
    private final MinecraftServer server;

    WorldProbe(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public State probe(BlockKey pos, LimitGroup group) {
        ResourceLocation dimension = ResourceLocation.tryParse(pos.dimension());
        ServerLevel level = dimension == null
                ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        LevelChunk chunk = level == null ? null : level.getChunkSource().getChunkNow(pos.chunkX(), pos.chunkZ());
        if (chunk == null) {
            return State.UNLOADED;
        }
        String block = PlacedBlocks.id(chunk.getBlockState(PlacedBlocks.pos(pos)));
        return group.blocks().contains(block) ? State.PRESENT : State.GONE;
    }
}
