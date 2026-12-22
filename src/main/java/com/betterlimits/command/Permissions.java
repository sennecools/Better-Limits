package com.betterlimits.command;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;

/** Permission nodes that fall back to operator level 2, also for the console and functions. */
public final class Permissions {
    private static final int OP_LEVEL = 2;
    private static final PermissionNode<Boolean> BYPASS = operators("bypass");
    private static final PermissionNode<Boolean> ADMIN = operators("admin");

    private Permissions() {
    }

    public static void register(PermissionGatherEvent.Nodes event) {
        event.addNodes(BYPASS, ADMIN);
    }

    public static boolean bypass(ServerPlayer player) {
        return PermissionAPI.getPermission(player, BYPASS);
    }

    public static boolean admin(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer player
                ? PermissionAPI.getPermission(player, ADMIN)
                : source.hasPermission(OP_LEVEL);
    }

    private static PermissionNode<Boolean> operators(String name) {
        return new PermissionNode<>("betterlimits", name, PermissionTypes.BOOLEAN,
                (player, uuid, context) -> player != null && player.hasPermissions(OP_LEVEL));
    }
}
