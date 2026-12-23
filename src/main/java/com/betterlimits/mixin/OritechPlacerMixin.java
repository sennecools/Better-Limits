package com.betterlimits.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "rearth.oritech.block.entity.interaction.PlacerBlockEntity")
abstract class OritechPlacerMixin {
    // Oritech ignores a refused write and would still use up the item.
    @WrapOperation(method = "finishBlockWork", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;"
                    + "setBlockAndUpdate(Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean betterlimits$keepRefusedItem(Level level, BlockPos pos, BlockState state,
                                                 Operation<Boolean> original, @Cancellable CallbackInfo callback) {
        boolean placed = original.call(level, pos, state);
        if (!placed) {
            callback.cancel();
        }
        return placed;
    }
}
