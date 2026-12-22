package com.betterlimits.mc;

import com.betterlimits.core.BlockKey;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.mc.PlacedBlocks.Change;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlacedBlocksTest {
    private static final String WORLD = "minecraft:overworld";
    private static final BlockPos POS = new BlockPos(1, 64, -3);
    private static final LimitGroup FURNITURE = new LimitGroup("furniture", "Furniture",
            Set.of("minecraft:oak_door", "minecraft:red_bed", "minecraft:stone_slab"), 8, 16);
    private static final LimitGroup BEACONS = new LimitGroup("beacons", "Beacons", Set.of("minecraft:beacon"), 1, 2);

    private static BlockState air;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        air = Blocks.AIR.defaultBlockState();
    }

    private static Map<LimitGroup, Set<BlockKey>> group(Change... changes) {
        return PlacedBlocks.group(WORLD, List.of(changes), block -> FURNITURE.blocks().contains(block)
                ? FURNITURE : BEACONS.blocks().contains(block) ? BEACONS : null);
    }

    private static Set<BlockKey> keys(BlockPos pos) {
        return Set.of(PlacedBlocks.key(WORLD, pos));
    }

    @Test
    void groupsLimitedBlocksAndIgnoresTheRest() {
        BlockState beacon = Blocks.BEACON.defaultBlockState();
        BlockState slab = Blocks.STONE_SLAB.defaultBlockState();
        assertEquals(Map.of(BEACONS, keys(POS), FURNITURE, keys(POS.east())), group(
                new Change(POS, air, beacon),
                new Change(POS.east(), air, slab),
                new Change(POS.west(), air, Blocks.STONE.defaultBlockState())));
    }

    @Test
    void aStateChangeOfTheSameBlockIsNoPlacement() {
        BlockState slab = Blocks.STONE_SLAB.defaultBlockState();
        assertEquals(Map.of(), group(
                new Change(POS, slab, slab.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE))));
    }

    @Test
    void aPositionChangedTwiceIsJudgedByItsOriginalBlock() {
        BlockState beacon = Blocks.BEACON.defaultBlockState();
        assertEquals(Map.of(BEACONS, keys(POS)),
                group(new Change(POS, air, beacon), new Change(POS, beacon, beacon)));
        assertEquals(Map.of(), group(new Change(POS, beacon, beacon), new Change(POS, air, beacon)));
    }

    @Test
    void aDoorCountsOnceAtItsLowerHalf() {
        BlockState lower = Blocks.OAK_DOOR.defaultBlockState();
        BlockState upper = lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
        assertEquals(Map.of(FURNITURE, keys(POS)),
                group(new Change(POS, air, lower), new Change(POS.above(), air, upper)));
        assertEquals(POS, PlacedBlocks.primary(POS.above(), upper));
    }

    @Test
    void aBedCountsOnceAtItsFoot() {
        BlockState foot = Blocks.RED_BED.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        BlockState head = foot.setValue(BlockStateProperties.BED_PART, BedPart.HEAD);
        assertEquals(Map.of(FURNITURE, keys(POS)),
                group(new Change(POS, air, foot), new Change(POS.east(), air, head)));
        assertEquals(POS, PlacedBlocks.primary(POS.east(), head));
    }
}
