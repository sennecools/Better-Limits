package com.betterlimits.command;

import com.betterlimits.config.ConfigStore;
import com.betterlimits.core.BlockKey;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Placement;
import com.betterlimits.mc.Controller;
import com.betterlimits.ui.Menus;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class LimitsCommands {
    static final int MAX_LISTED = 20;
    private static final Logger LOGGER = LogUtils.getLogger();

    private LimitsCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, ConfigStore config,
                                Supplier<Controller> controller) {
        dispatcher.register(literal("limits")
                .executes(context -> {
                    Menus.open(context.getSource().getPlayerOrException(), controller.get());
                    return 1;
                })
                .then(literal("admin")
                        .requires(Permissions::admin)
                        .then(literal("reload")
                                .executes(context -> reload(context.getSource(), config, controller)))
                        .then(literal("inspect")
                                .then(argument("player", GameProfileArgument.gameProfile())
                                        .executes(context -> inspect(context.getSource(), controller.get(),
                                                GameProfileArgument.getGameProfiles(context, "player")))))
                        .then(literal("clean")
                                .executes(context -> clean(context.getSource(), controller.get())))));
    }

    private static int reload(CommandSourceStack source, ConfigStore config, Supplier<Controller> controller) {
        try {
            config.reload();
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.error("Could not reload the Better-Limits config", e);
            source.sendFailure(Component.literal("Config not reloaded, previous settings kept: " + e.getMessage()));
            return 0;
        }
        controller.get().warnUnknownBlocks();
        source.sendSuccess(() -> Component.literal("Better-Limits config reloaded."), true);
        return 1;
    }

    private static int inspect(CommandSourceStack source, Controller controller, Collection<GameProfile> profiles) {
        for (GameProfile profile : profiles) {
            List<String> lines = new ArrayList<>();
            lines.add("Limits of " + profile.getName() + ":");
            for (LimitGroup group : controller.settings().groups()) {
                lines.add(controller.engine().usage(profile.getId(), group).text());
                lines.addAll(positions(controller.engine().list(profile.getId(), group, false)));
            }
            source.sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        }
        return profiles.size();
    }

    static List<String> positions(List<Placement> placements) {
        List<String> lines = new ArrayList<>();
        for (Placement placement : placements.subList(0, Math.min(MAX_LISTED, placements.size()))) {
            BlockKey pos = placement.pos();
            lines.add("  " + pos.dimension() + " " + pos.x() + " " + pos.y() + " " + pos.z());
        }
        if (placements.size() > MAX_LISTED) {
            lines.add("  and " + (placements.size() - MAX_LISTED) + " more");
        }
        return lines;
    }

    private static int clean(CommandSourceStack source, Controller controller) {
        int removed = controller.engine().verifyAll();
        source.sendSuccess(() -> Component.literal("Removed " + removed + (removed == 1 ? " record" : " records")
                + " of blocks that are gone. Unloaded chunks were skipped."), true);
        return removed;
    }
}
