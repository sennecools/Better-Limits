package com.betterlimits.ui;

import com.betterlimits.core.LimitGroup;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StacksTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Item icon(String... blocks) {
        return Stacks.item(new LimitGroup("group", "Group", new LinkedHashSet<>(List.of(blocks)), 1, 1));
    }

    @Test
    void iconIsTheFirstBlockThatHasAnItem() {
        assertEquals(Items.STONE, icon("minecraft:stone", "minecraft:dirt"));
        assertEquals(Items.DIRT, icon("missing:block", "minecraft:water", "minecraft:dirt"));
    }

    @Test
    void iconFallsBackToABarrier() {
        assertEquals(Items.BARRIER, icon("missing:block", "minecraft:water"));
    }
}
