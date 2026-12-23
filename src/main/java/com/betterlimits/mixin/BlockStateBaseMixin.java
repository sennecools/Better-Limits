package com.betterlimits.mixin;

import com.betterlimits.mc.PlacementGuard;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateBaseMixin {
    @WrapMethod(method = "useWithoutItem")
    private InteractionResult betterlimits$guardUnpacking(Level level, Player player, BlockHitResult hit,
                                                          Operation<InteractionResult> original) {
        // The client thread of an integrated server gets here too, and must not touch the server's guard.
        if (level.isClientSide) {
            return original.call(level, player, hit);
        }
        return PlacementGuard.mayUnpack(level, hit.getBlockPos(), player)
                ? PlacementGuard.attribute(player, () -> original.call(level, player, hit)) : InteractionResult.FAIL;
    }
}
