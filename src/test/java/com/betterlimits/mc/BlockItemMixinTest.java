package com.betterlimits.mc;

import net.minecraft.world.item.BlockItem;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockItemMixinTest {
    @Test
    void guardsBlockItemPlacement() {
        assertTrue(Arrays.stream(BlockItem.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().contains("betterlimits$guardPlacement")));
    }
}
