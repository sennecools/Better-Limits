package com.betterlimits.highlight;

import com.betterlimits.core.BlockKey;
import com.mojang.math.Transformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.joml.Vector3f;

import java.util.UUID;

/** Sends highlights as packets to one player; the entity never exists in the world. */
public final class HighlightPackets implements HighlightTracker.Sink {
    static final int AQUA = 0x55FFFF;
    static final float SCALE = 1.01F;
    /** The client multiplies this by 64 blocks and by its entity distance setting, which can be as low as 0.5. */
    static final float VIEW_RANGE = 16.0F;

    private static final int NOT_SPAWNED = -1;
    private static final double BEAM_DISTANCE = 48.0;
    private static final int BEAM_HEIGHT = 12;

    private final MinecraftServer server;

    public HighlightPackets(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public int spawn(UUID viewer, BlockKey pos) {
        ServerPlayer player = viewerIn(viewer, pos);
        if (player == null) {
            return NOT_SPAWNED;
        }
        BlockPos at = blockPos(pos);
        Display.BlockDisplay display = display(player.serverLevel(), outlined(stateAt(player.serverLevel(), at)));
        player.connection.send(new ClientboundAddEntityPacket(display, 0, at));
        player.connection.send(new ClientboundSetEntityDataPacket(display.getId(),
                display.getEntityData().getNonDefaultValues()));
        return display.getId();
    }

    @Override
    public void remove(UUID viewer, int entityId) {
        ServerPlayer player = server.getPlayerList().getPlayer(viewer);
        if (player != null && entityId != NOT_SPAWNED) {
            player.connection.send(new ClientboundRemoveEntitiesPacket(entityId));
        }
    }

    @Override
    public void beam(UUID viewer, BlockKey pos) {
        ServerPlayer player = viewerIn(viewer, pos);
        BlockPos at = blockPos(pos);
        if (player == null || !player.blockPosition().closerThan(at, BEAM_DISTANCE)) {
            return;
        }
        for (int step = 1; step <= BEAM_HEIGHT; step++) {
            // Long distance, because the client drops normal particles beyond 32 blocks.
            player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, true,
                    at.getX() + 0.5, at.getY() + 0.5 + step, at.getZ() + 0.5, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    private ServerPlayer viewerIn(UUID viewer, BlockKey pos) {
        ServerPlayer player = server.getPlayerList().getPlayer(viewer);
        return player != null && player.serverLevel().dimension().location().toString().equals(pos.dimension())
                ? player : null;
    }

    private static BlockPos blockPos(BlockKey pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }

    private static BlockState stateAt(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
    }

    /** Only model blocks draw an outline in a block display. */
    static BlockState outlined(BlockState state) {
        return state.getRenderShape() == RenderShape.MODEL ? state : Blocks.GLASS.defaultBlockState();
    }

    static Display.BlockDisplay display(Level level, BlockState state) {
        Display.BlockDisplay display = new Display.BlockDisplay(EntityType.BLOCK_DISPLAY, level);
        display.load(nbt(state));
        return display;
    }

    private static CompoundTag nbt(BlockState state) {
        float offset = (1.0F - SCALE) / 2.0F;
        Transformation centred = new Transformation(new Vector3f(offset), null, new Vector3f(SCALE), null);
        CompoundTag tag = new CompoundTag();
        tag.put("block_state", NbtUtils.writeBlockState(state));
        tag.putBoolean("Glowing", true);
        tag.putInt("glow_color_override", AQUA);
        tag.putFloat("view_range", VIEW_RANGE);
        tag.put("brightness", Brightness.CODEC.encodeStart(NbtOps.INSTANCE, Brightness.FULL_BRIGHT).getOrThrow());
        tag.put("transformation", Transformation.CODEC.encodeStart(NbtOps.INSTANCE, centred).getOrThrow());
        return tag;
    }
}
