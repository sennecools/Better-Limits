package com.betterlimits.mixin;

import com.betterlimits.mc.PlacementGuard;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LevelChunk.class)
abstract class LevelChunkMixin {
    @WrapMethod(method = "setBlockState")
    private BlockState betterlimits$guardWrite(BlockPos pos, BlockState state, boolean moved,
                                               Operation<BlockState> original) {
        return PlacementGuard.write((LevelChunk) (Object) this, pos, state,
                () -> original.call(pos, state, moved));
    }
}
