package com.betterlimits.ui;

import com.betterlimits.core.BlockKey;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Placement;
import com.betterlimits.core.Usage;
import com.betterlimits.mc.Controller;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The group overview and the blocks of one group, redrawn inside one chest screen whose items are only buttons. */
final class LimitsMenu extends ChestMenu {
    private static final int ROWS = 6;
    private static final int SIZE = ROWS * 9;
    private static final int PER_PAGE = SIZE - 9;
    private static final int REFRESH_TICKS = 20;

    private final ServerPlayer player;
    private final Controller controller;
    private final ServerLevel level;
    private final ClickGuard guard;
    private final Map<Integer, Runnable> buttons = new HashMap<>();
    private String groupId;
    private boolean team;
    private int page;
    private int renderedAt;

    LimitsMenu(int containerId, Inventory inventory, Controller controller) {
        super(MenuType.GENERIC_9x6, containerId, inventory, new SimpleContainer(SIZE), ROWS);
        ButtonSlot.replace(slots, SIZE);
        this.player = (ServerPlayer) inventory.player;
        this.controller = controller;
        this.level = player.serverLevel();
        this.guard = new ClickGuard(player.server.getTickCount());
        render();
    }

    private void render() {
        renderedAt = player.server.getTickCount();
        buttons.clear();
        for (int slot = 0; slot < SIZE; slot++) {
            put(slot, Stacks.filler(slot >= PER_PAGE ? Items.CYAN_STAINED_GLASS_PANE : Items.GRAY_STAINED_GLASS_PANE));
        }
        LimitGroup group = groupId == null ? null : controller.settings().group(groupId);
        if (group == null) {
            groupId = null;
            drawGroups();
        } else {
            drawBlocks(group);
        }
        button(53, Stacks.of(Items.BARRIER, Stacks.text("Close", ChatFormatting.RED), List.of()),
                () -> leave(player::closeContainer));
    }

    private void drawGroups() {
        List<LimitGroup> groups = List.copyOf(controller.settings().groups());
        Pages pages = turnable(groups.size());
        for (int index = pages.from(); index < pages.to(); index++) {
            LimitGroup group = groups.get(index);
            button(index - pages.from(), summary(group), () -> show(group.id()));
        }
        if (groups.isEmpty()) {
            nothing("No blocks are limited");
        }
        put(49, pageInfo("Block limits", pages, groups.size() + (groups.size() == 1 ? " limit" : " limits")));
    }

    private void drawBlocks(LimitGroup group) {
        BlockPos at = player.blockPosition();
        BlockKey viewer = new BlockKey(level.dimension().location().toString(), at.getX(), at.getY(), at.getZ());
        List<Placement> placements = Entries.sorted(
                controller.engine().list(player.getUUID(), group, team), viewer);
        Item icon = Stacks.item(group);
        Pages pages = turnable(placements.size());
        for (int index = pages.from(); index < pages.to(); index++) {
            Placement placement = placements.get(index);
            button(index - pages.from(), entry(icon, placement, viewer), () -> highlight(placement));
        }
        if (placements.isEmpty()) {
            nothing("No blocks placed");
        }

        button(45, Stacks.of(Items.OAK_DOOR, Stacks.text("Back", ChatFormatting.WHITE), List.of()), () -> show(null));
        button(46, Stacks.of(team ? Items.WHITE_BANNER : Items.PLAYER_HEAD,
                Stacks.text("Showing: " + (team ? "Team" : "Mine"), ChatFormatting.LIGHT_PURPLE),
                List.of(Stacks.text("Click to show " + (team ? "only yours" : "the whole team"), ChatFormatting.GRAY))),
                this::toggle);
        put(49, pageInfo(group.name(), pages, placements.size() + (placements.size() == 1 ? " block" : " blocks")));
        drawVerify(placements, "Removes records of blocks that are gone");
    }

    private void drawVerify(List<Placement> placements, String info) {
        button(52, Stacks.of(Items.BRUSH, Stacks.text("Verify / Clean", ChatFormatting.AQUA),
                List.of(Stacks.text(info, ChatFormatting.GRAY),
                        Stacks.text("Unloaded chunks are skipped", ChatFormatting.DARK_GRAY))),
                () -> verify(placements));
    }

    private Pages turnable(int size) {
        Pages pages = Pages.of(size, PER_PAGE, page);
        page = pages.page();
        if (page > 0) {
            button(48, Stacks.of(Items.ARROW, Stacks.text("Previous page", ChatFormatting.WHITE), List.of()),
                    () -> turn(-1));
        }
        if (page < pages.count() - 1) {
            button(50, Stacks.of(Items.ARROW, Stacks.text("Next page", ChatFormatting.WHITE), List.of()),
                    () -> turn(1));
        }
        return pages;
    }

    private ItemStack summary(LimitGroup group) {
        Usage usage = controller.engine().usage(player.getUUID(), group);
        ChatFormatting color = Stacks.color(usage.level());
        return Stacks.of(Stacks.item(group), Stacks.text(group.name(), ChatFormatting.WHITE), List.of(
                Stacks.text("You: " + Entries.count(usage.player(), group.perPlayer()), color),
                Stacks.text("Team: " + Entries.count(usage.team(), group.perTeam()), color),
                Stacks.text("Click to see the blocks", ChatFormatting.GRAY)));
    }

    private ItemStack entry(Item icon, Placement placement, BlockKey viewer) {
        BlockKey pos = placement.pos();
        return Stacks.of(icon, Stacks.text(controller.playerName(placement.owner()), ChatFormatting.WHITE), List.of(
                Stacks.text(pos.dimension(), ChatFormatting.DARK_GRAY),
                Stacks.text(pos.x() + " / " + pos.y() + " / " + pos.z(), ChatFormatting.AQUA),
                Stacks.text(Entries.distance(pos, viewer), ChatFormatting.GRAY),
                Stacks.text("[Highlight]", ChatFormatting.GREEN)));
    }

    private static ItemStack pageInfo(String name, Pages pages, String total) {
        return Stacks.of(Items.PAPER, Stacks.text(name, ChatFormatting.WHITE), List.of(
                Stacks.text("Page " + (pages.page() + 1) + " of " + pages.count(), ChatFormatting.GRAY),
                Stacks.text(total, ChatFormatting.GRAY)));
    }

    private void nothing(String reason) {
        put(22, Stacks.of(Items.BARRIER, Stacks.text(reason, ChatFormatting.GRAY), List.of()));
    }

    private void show(String nextGroup) {
        groupId = nextGroup;
        team = false;
        page = 0;
        Menus.sound(player, SoundEvents.UI_BUTTON_CLICK.value(), 1.0F);
        render();
    }

    private void toggle() {
        team = !team;
        page = 0;
        Menus.sound(player, SoundEvents.UI_BUTTON_CLICK.value(), 1.2F);
        render();
    }

    private void turn(int step) {
        page += step;
        Menus.sound(player, SoundEvents.BOOK_PAGE_TURN, 1.0F);
        render();
    }

    private void verify(List<Placement> placements) {
        int removed = controller.engine().verify(placements);
        Menus.sound(player, SoundEvents.UI_BUTTON_CLICK.value(), 1.0F);
        render();
        LimitGroup group = groupId == null ? null : controller.settings().group(groupId);
        if (group != null) {
            drawVerify(controller.engine().list(player.getUUID(), group, team),
                    "Removed " + removed + (removed == 1 ? " record" : " records"));
        }
    }

    private void highlight(Placement placement) {
        if (!Entries.visible(controller.engine(), controller.settings(), player.getUUID(), placement)) {
            Menus.sound(player, SoundEvents.VILLAGER_NO, 1.0F);
            render();
            return;
        }
        leave(() -> {
            player.closeContainer();
            controller.highlight(player, placement.pos());
        });
    }

    private void leave(Runnable task) {
        guard.seal();
        Menus.sound(player, SoundEvents.UI_BUTTON_CLICK.value(), 1.0F);
        Menus.later(player, this, task);
    }

    private void put(int slot, ItemStack icon) {
        getContainer().setItem(slot, icon);
    }

    private void button(int slot, ItemStack icon, Runnable action) {
        put(slot, icon);
        buttons.put(slot, action);
    }

    // Never calls super, so no click can move an item; vanilla then resyncs whatever the client predicted.
    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player clicker) {
        // The offhand is not part of this menu, so only an inventory resync undoes a predicted swap.
        if (clickType == ClickType.SWAP && button == Inventory.SLOT_OFFHAND) {
            player.inventoryMenu.sendAllDataToRemote();
        }
        Runnable action = buttons.get(slotId);
        if (action != null && clicker == player
                && guard.accept(clickType == ClickType.PICKUP, button, player.server.getTickCount())) {
            action.run();
        }
    }

    // The block list is not refreshed on its own: entries would move away under the cursor.
    @Override
    public void broadcastChanges() {
        if (groupId == null && player.server.getTickCount() - renderedAt >= REFRESH_TICKS) {
            render();
        }
        super.broadcastChanges();
    }

    @Override
    public ItemStack quickMoveStack(Player clicker, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return false;
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return false;
    }

    @Override
    public boolean stillValid(Player viewer) {
        return viewer == player && player.isAlive() && !player.hasDisconnected() && player.serverLevel() == level;
    }
}
