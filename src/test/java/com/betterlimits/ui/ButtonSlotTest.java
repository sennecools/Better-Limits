package com.betterlimits.ui;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ButtonSlotTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void menuSlotsRefuseItemsBothWaysAndPlayerSlotsStayUsable() {
        SimpleContainer icons = new SimpleContainer(54);
        ChestMenu menu = new ChestMenu(MenuType.GENERIC_9x6, 1, new Inventory(null), icons, 6);
        ButtonSlot.replace(menu.slots, 54);
        ItemStack stack = new ItemStack(Items.STONE, 5);

        for (int index = 0; index < menu.slots.size(); index++) {
            Slot slot = menu.slots.get(index);
            boolean button = index < 54;
            assertEquals(index, slot.index);
            assertEquals(!button, slot.mayPickup(null));
            assertEquals(!button, slot.mayPlace(stack));
        }

        icons.setItem(3, stack);
        Slot shown = menu.getSlot(3);
        assertEquals(5, shown.getItem().getCount());
        assertTrue(shown.tryRemove(5, 5, null).isEmpty());
        assertEquals(1, shown.safeInsert(new ItemStack(Items.STONE)).getCount());
        assertEquals(5, icons.getItem(3).getCount());
        assertFalse(shown.allowModification(null));
    }
}
