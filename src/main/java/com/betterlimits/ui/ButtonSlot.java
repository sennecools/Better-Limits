package com.betterlimits.ui;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** A slot that only shows its item. Inventory sorting mods move items between slots without a menu click. */
final class ButtonSlot extends Slot {
    private ButtonSlot(Container container, int slot, int x, int y) {
        super(container, slot, x, y);
    }

    /** Swaps the first slots of a menu for display-only ones. */
    static void replace(List<Slot> slots, int count) {
        for (int index = 0; index < count; index++) {
            Slot old = slots.get(index);
            Slot button = new ButtonSlot(old.container, old.getContainerSlot(), old.x, old.y);
            button.index = old.index;
            slots.set(index, button);
        }
    }

    @Override
    public boolean mayPickup(Player player) {
        return false;
    }

    @Override
    public boolean mayPlace(ItemStack stack) {
        return false;
    }
}
