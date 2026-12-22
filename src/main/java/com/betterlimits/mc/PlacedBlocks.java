package com.betterlimits.mc;

import com.betterlimits.core.BlockKey;
import com.betterlimits.core.LimitGroup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Decides which changed positions count as newly placed limited blocks. */
final class PlacedBlocks {
    record Change(BlockPos pos, BlockState before, BlockState after) {
    }

    private PlacedBlocks() {
    }

    /** One position may change several times during a placement; only its first change knows the original block. */
    static Map<LimitGroup, Set<BlockKey>> group(String dimension, List<Change> changes,
                                                Function<String, LimitGroup> groupOf) {
        Map<LimitGroup, Set<BlockKey>> placed = new LinkedHashMap<>();
        Set<BlockPos> seen = new HashSet<>();
        for (Change change : changes) {
            BlockState after = change.after();
            if (!seen.add(change.pos()) || change.before().is(after.getBlock())
                    || !primary(change.pos(), after).equals(change.pos())) {
                continue;
            }
            LimitGroup group = groupOf.apply(id(after));
            if (group != null) {
                placed.computeIfAbsent(group, key -> new LinkedHashSet<>()).add(key(dimension, change.pos()));
            }
        }
        return placed;
    }

    /** The position that carries the record of a two-part block: the foot of a bed, the lower half of the others. */
    static BlockPos primary(BlockPos pos, BlockState state) {
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            return pos.below();
        }
        if (state.hasProperty(BlockStateProperties.BED_PART)
                && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                && state.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD) {
            return pos.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
        }
        return pos;
    }

    static String id(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    static String dimension(Level level) {
        return level.dimension().location().toString();
    }

    static BlockKey key(String dimension, BlockPos pos) {
        return new BlockKey(dimension, pos.getX(), pos.getY(), pos.getZ());
    }

    static BlockPos pos(BlockKey key) {
        return new BlockPos(key.x(), key.y(), key.z());
    }
}
