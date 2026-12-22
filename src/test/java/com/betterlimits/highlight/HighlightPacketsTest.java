package com.betterlimits.highlight;

import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HighlightPacketsTest {
    @Test
    void nbtReachesTheSyncedEntityData() throws Exception {
        BlockState state = Blocks.LEVER.defaultBlockState().setValue(LeverBlock.POWERED, true);

        Display.BlockDisplay display = HighlightPackets.display(bareLevel(), state);
        CompoundTag saved = display.saveWithoutId(new CompoundTag());

        assertTrue(display.isCurrentlyGlowing());
        assertEquals(NbtUtils.writeBlockState(state), saved.getCompound("block_state"));
        assertEquals(HighlightPackets.AQUA, saved.getInt("glow_color_override"));
        assertEquals(HighlightPackets.VIEW_RANGE, saved.getFloat("view_range"));
        assertEquals(15, saved.getCompound("brightness").getInt("sky"));
        assertEquals(15, saved.getCompound("brightness").getInt("block"));
        CompoundTag transformation = saved.getCompound("transformation");
        assertEquals(1.01F, transformation.getList("scale", 5).getFloat(1), 1.0E-6F);
        assertEquals(-0.005F, transformation.getList("translation", 5).getFloat(1), 1.0E-6F);
    }

    @Test
    void theDataPacketCarriesEveryConfiguredValue() throws Exception {
        List<Object> sent = HighlightPackets.display(bareLevel(), Blocks.STONE.defaultBlockState()).getEntityData()
                .getNonDefaultValues().stream().<Object>map(value -> value.value()).toList();

        assertTrue(sent.contains((byte) (1 << 6)), "glowing flag in " + sent);
        assertTrue(sent.contains(Blocks.STONE.defaultBlockState()));
        assertTrue(sent.contains(HighlightPackets.AQUA));
        assertTrue(sent.contains(HighlightPackets.VIEW_RANGE));
        assertEquals(7, sent.size(), sent.toString());
    }

    @Test
    void blocksWithoutAModelAreShownAsGlass() {
        BlockState glass = Blocks.GLASS.defaultBlockState();
        assertSame(glass, HighlightPackets.outlined(Blocks.CHEST.defaultBlockState()));
        assertSame(glass, HighlightPackets.outlined(Blocks.AIR.defaultBlockState()));
        assertSame(Blocks.STONE.defaultBlockState(), HighlightPackets.outlined(Blocks.STONE.defaultBlockState()));
    }

    private static Level bareLevel() throws ReflectiveOperationException {
        Field unsafe = Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        return (Level) ((Unsafe) unsafe.get(null)).allocateInstance(BareLevel.class);
    }

    /** Allocated without its constructor, because a real level needs a running server. */
    private static final class BareLevel extends ServerLevel {
        private BareLevel() {
            super(null, null, null, null, null, null, null, false, 0L, null, false, null);
        }

        @Override
        public RegistryAccess registryAccess() {
            return RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        }

        @Override
        public FeatureFlagSet enabledFeatures() {
            return FeatureFlags.DEFAULT_FLAGS;
        }
    }
}
