package com.betterlimits.command;

import com.betterlimits.config.ConfigStore;
import com.betterlimits.core.BlockKey;
import com.betterlimits.core.Placement;
import com.betterlimits.mc.Controller;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LimitsCommandsTest {
    private final CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
    @TempDir
    private Path folder;

    private static CommandSourceStack console(int permissionLevel) {
        return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, permissionLevel, "test",
                Component.literal("test"), null, null);
    }

    private static Controller unexpected() {
        throw new AssertionError("The controller must not be used");
    }

    private static List<Placement> placements(int count) {
        return IntStream.range(0, count)
                .mapToObj(x -> new Placement(new BlockKey("minecraft:overworld", x, 64, -3), "surge",
                        new UUID(0, 1), x))
                .toList();
    }

    @BeforeEach
    void register() {
        LimitsCommands.register(dispatcher, new ConfigStore(folder.resolve("betterlimits.json")),
                LimitsCommandsTest::unexpected);
    }

    @Test
    void registersTheWholeTree() {
        CommandNode<CommandSourceStack> admin = dispatcher.getRoot().getChild("limits").getChild("admin");

        assertEquals(Set.of("reload", "inspect", "clean"),
                admin.getChildren().stream().map(CommandNode::getName).collect(Collectors.toSet()));
        assertTrue(admin.getChild("inspect").getChild("player").getCommand() != null);
    }

    @Test
    void onlyTheAdminBranchNeedsPermission() {
        CommandNode<CommandSourceStack> limits = dispatcher.getRoot().getChild("limits");

        assertTrue(limits.canUse(console(0)));
        assertFalse(limits.getChild("admin").canUse(console(1)));
        assertTrue(limits.getChild("admin").canUse(console(2)));
    }

    @Test
    void adminCommandsAreUnknownWithoutPermission() {
        for (String command : List.of("reload", "clean", "inspect Steve")) {
            assertThrows(CommandSyntaxException.class,
                    () -> dispatcher.execute("limits admin " + command, console(1)));
        }
    }

    @Test
    void menuIsForPlayersOnly() {
        assertThrows(CommandSyntaxException.class, () -> dispatcher.execute("limits", console(4)));
    }

    @Test
    void reloadReportsABrokenConfig() throws IOException, CommandSyntaxException {
        Files.writeString(folder.resolve("betterlimits.json"), "{ broken");

        assertEquals(0, dispatcher.execute("limits admin reload", console(2)));
    }

    @Test
    void longListIsCutOff() {
        assertEquals(List.of(), LimitsCommands.positions(List.of()));
        assertEquals("  minecraft:overworld 0 64 -3", LimitsCommands.positions(placements(1)).getFirst());
        assertEquals(LimitsCommands.MAX_LISTED, LimitsCommands.positions(placements(20)).size());

        List<String> cut = LimitsCommands.positions(placements(27));
        assertEquals(LimitsCommands.MAX_LISTED + 1, cut.size());
        assertEquals("  and 7 more", cut.getLast());
    }
}
