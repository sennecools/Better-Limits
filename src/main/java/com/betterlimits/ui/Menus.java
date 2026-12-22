package com.betterlimits.ui;

import com.betterlimits.mc.Controller;
import net.minecraft.network.chat.Component;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;

public final class Menus {
    private Menus() {
    }

    public static void open(ServerPlayer player, Controller controller) {
        controller.engine().verifyTeam(player.getUUID());
        player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.literal("Block limits");
            }

            @Override
            public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player viewer) {
                return new LimitsMenu(containerId, inventory, controller);
            }

            // Without a close packet the client keeps the cursor where it is.
            @Override
            public boolean shouldTriggerClientSideContainerClosingOnOpen() {
                return false;
            }
        });
    }

    static void sound(ServerPlayer player, SoundEvent sound, float pitch) {
        player.playNotifySound(sound, SoundSource.MASTER, 0.5F, pitch);
    }

    // Closing a menu inside its own click packet would apply the slot predictions to the next one.
    static void later(ServerPlayer player, AbstractContainerMenu menu, Runnable task) {
        player.server.tell(new TickTask(player.server.getTickCount(), () -> {
            if (player.containerMenu == menu && !player.hasDisconnected()) {
                task.run();
            }
        }));
    }
}
