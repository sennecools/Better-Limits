package com.betterlimits.mc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;

/** Reads the block inside a Mekanism cardboard box through its data component, so Mekanism stays optional. */
final class PackedBlock {
    private static final ResourceLocation COMPONENT = ResourceLocation.fromNamespaceAndPath("mekanism", "block_data");
    private static final Codec<BlockState> STATE = BlockState.CODEC.fieldOf("state").codec();

    private PackedBlock() {
    }

    /** Empty when no block is packed here, an error when it cannot be read. */
    static Optional<DataResult<BlockState>> at(ServerLevel level, BlockPos pos) {
        DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(COMPONENT);
        BlockEntity box = type == null ? null : level.getBlockEntity(pos);
        return box == null ? Optional.empty() : read(box.components(), type, level.registryAccess());
    }

    static <T> Optional<DataResult<BlockState>> read(DataComponentMap components, DataComponentType<T> type,
                                                     HolderLookup.Provider registries) {
        var ops = registries.createSerializationContext(NbtOps.INSTANCE);
        return Optional.ofNullable(components.get(type))
                .map(packed -> type.codecOrThrow().encodeStart(ops, packed).flatMap(tag -> STATE.parse(ops, tag)));
    }
}
