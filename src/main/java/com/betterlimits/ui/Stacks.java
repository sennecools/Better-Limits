package com.betterlimits.ui;

import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Usage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Unit;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;
import java.util.Optional;

final class Stacks {
    private Stacks() {
    }

    static Component text(String value, ChatFormatting color) {
        return Component.literal(value).withStyle(style -> style.withItalic(false).withColor(color));
    }

    static ItemStack of(Item item, Component name, List<Component> lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, name);
        stack.set(DataComponents.LORE, new ItemLore(lore));
        stack.set(DataComponents.HIDE_ADDITIONAL_TOOLTIP, Unit.INSTANCE);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, stack
                .getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
                .withTooltip(false));
        return stack;
    }

    static ItemStack filler(Item pane) {
        ItemStack stack = new ItemStack(pane);
        stack.set(DataComponents.HIDE_TOOLTIP, Unit.INSTANCE);
        return stack;
    }

    static Item item(LimitGroup group) {
        return group.blocks().stream()
                .map(id -> BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)))
                .flatMap(Optional::stream)
                .map(block -> block.asItem())
                .filter(item -> item != Items.AIR)
                .findFirst()
                .orElse(Items.BARRIER);
    }

    static ChatFormatting color(Usage.Level level) {
        return switch (level) {
            case OK -> ChatFormatting.GREEN;
            case WARN -> ChatFormatting.YELLOW;
            case FULL -> ChatFormatting.RED;
        };
    }
}
