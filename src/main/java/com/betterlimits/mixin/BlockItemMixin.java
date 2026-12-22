package com.betterlimits.mixin;

import com.betterlimits.mc.PlacementGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockItem.class)
abstract class BlockItemMixin {
    @WrapOperation(method = "place", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/BlockItem;"
            + "placeBlock(Lnet/minecraft/world/item/context/BlockPlaceContext;"
            + "Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean betterlimits$guardPlacement(BlockItem item, BlockPlaceContext context, BlockState state,
                                                Operation<Boolean> original) {
        return PlacementGuard.place(context, state, () -> original.call(item, context, state));
    }
}
