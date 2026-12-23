package com.betterlimits.mixin;

import com.betterlimits.mc.PlacementGuard;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.direwolf20.buildinggadgets2.common.blockentities.RenderBlockBE")
abstract class RenderBlockBEMixin {
    @Unique
    private static final int betterlimits$RETRY_TICKS = 20;

    @Unique
    private long betterlimits$retryAt;

    // Building Gadgets ignores a refused write and would load the stored machine into this render block, losing it.
    @Inject(method = "setRealBlock(Lnet/minecraft/world/level/block/state/BlockState;)V", cancellable = true,
            at = @At(value = "INVOKE_ASSIGN", target = "Lnet/minecraft/world/level/block/Block;"
                    + "updateFromNeighbourShapes(Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;)"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"))
    private void betterlimits$keepRefusedBlock(CallbackInfo callback, @Local(ordinal = 1) BlockState placed) {
        BlockEntity self = (BlockEntity) (Object) this;
        Level level = self.getLevel();
        long now = level.getGameTime();
        // The render block asks again every tick, and a check that denies scans all records.
        if (now >= betterlimits$retryAt) {
            if (PlacementGuard.mayAutomate(level, self.getBlockPos(), placed)) {
                return;
            }
            betterlimits$retryAt = now + betterlimits$RETRY_TICKS;
        }
        callback.cancel();
    }
}
