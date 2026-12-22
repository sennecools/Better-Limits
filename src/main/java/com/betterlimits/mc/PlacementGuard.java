package com.betterlimits.mc;

import com.betterlimits.command.Permissions;
import com.betterlimits.core.BlockKey;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Placer;
import com.betterlimits.core.Usage;
import com.betterlimits.core.Verdict;
import com.betterlimits.mc.PlacedBlocks.Change;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Checks and records every placement, whether NeoForge posts an event for it or not. */
public final class PlacementGuard {
    private static final Logger LOGGER = LogUtils.getLogger();
    // The mixin has no other way to reach the running server's state.
    private static PlacementGuard active;

    private record Grant(LimitGroup group, Verdict verdict, Set<BlockKey> positions) {
    }

    private record Resync(ServerPlayer player, ServerLevel level, Set<BlockKey> positions) {
    }

    private final Controller controller;
    private final Feedback feedback;
    private final List<Resync> resyncs = new ArrayList<>();

    PlacementGuard(Controller controller, Feedback feedback) {
        this.controller = controller;
        this.feedback = feedback;
    }

    static void activate(PlacementGuard guard) {
        active = guard;
    }

    /** Runs a {@code BlockItem} placement; while the level captures snapshots the place event handles it instead. */
    public static boolean place(BlockPlaceContext context, BlockState state, BooleanSupplier placement) {
        PlacementGuard guard = active;
        if (guard == null || !(context.getLevel() instanceof ServerLevel level) || level.captureBlockSnapshots) {
            return placement.getAsBoolean();
        }
        return guard.placeWithoutEvent(level, context, state, placement);
    }

    private boolean placeWithoutEvent(ServerLevel level, BlockPlaceContext context, BlockState state,
                                      BooleanSupplier placement) {
        BlockPos pos = context.getClickedPos().immutable();
        List<Change> changes = List.of(new Change(pos, level.getBlockState(pos), state));
        Optional<List<Grant>> grants = admit(level, context.getPlayer(), changes);
        if (grants.isEmpty() || !placement.getAsBoolean()) {
            return false;
        }
        String placed = PlacedBlocks.id(level.getBlockState(pos));
        record(level, context.getPlayer(), changes,
                grants.get().stream().filter(grant -> grant.group().blocks().contains(placed)).toList());
        return true;
    }

    void check(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level
                && admit(level, event.getEntity(), changes(level, event)).isEmpty()) {
            event.setCanceled(true);
        }
    }

    /** Admits again because a listener in between may have changed the blocks or revived a cancelled event. */
    void record(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        List<Change> changes = changes(level, event);
        Optional<List<Grant>> grants = admit(level, event.getEntity(), changes);
        if (grants.isEmpty()) {
            event.setCanceled(true);
        } else {
            record(level, event.getEntity(), changes, grants.get());
        }
    }

    /** Runs at the end of the tick, when a denied placement has been reverted in the world. */
    void resyncClients() {
        for (Resync resync : resyncs) {
            ServerPlayer player = resync.player();
            if (player.hasDisconnected() || player.level() != resync.level()) {
                continue;
            }
            player.inventoryMenu.sendAllDataToRemote();
            for (BlockKey key : resync.positions()) {
                player.connection.send(new ClientboundBlockUpdatePacket(resync.level(), PlacedBlocks.pos(key)));
            }
        }
        resyncs.clear();
    }

    static boolean isRealPlayer(ServerPlayer player) {
        return !(player instanceof FakePlayer) && player.server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private static List<Change> changes(ServerLevel level, BlockEvent.EntityPlaceEvent event) {
        List<BlockSnapshot> snapshots = event instanceof BlockEvent.EntityMultiPlaceEvent multi
                ? multi.getReplacedBlockSnapshots() : List.of(event.getBlockSnapshot());
        return snapshots.stream()
                .map(old -> new Change(old.getPos(), old.getState(), level.getBlockState(old.getPos())))
                .toList();
    }

    /** What to record once the blocks stand, or empty when any group denies the placement as a whole. */
    private Optional<List<Grant>> admit(ServerLevel level, Entity entity, List<Change> changes) {
        Map<LimitGroup, Set<BlockKey>> placed = PlacedBlocks.group(
                PlacedBlocks.dimension(level), changes, controller.settings()::groupOf);
        if (placed.isEmpty()) {
            return Optional.of(List.of());
        }
        Placer placer = placer(entity);
        List<Grant> grants = new ArrayList<>();
        for (Map.Entry<LimitGroup, Set<BlockKey>> entry : placed.entrySet()) {
            Verdict verdict = controller.engine().check(placer, entry.getKey(), entry.getValue());
            if (!verdict.allowed()) {
                denied(level, entity, placer, entry.getKey(), verdict, entry.getValue());
                return Optional.empty();
            }
            grants.add(new Grant(entry.getKey(), verdict, entry.getValue()));
        }
        return Optional.of(grants);
    }

    private void record(ServerLevel level, Entity entity, List<Change> changes, List<Grant> grants) {
        changes.forEach(change -> controller.changed(level, change.pos(), change.before()));
        for (Grant grant : grants) {
            Usage usage = controller.engine().record(
                    grant.verdict().owner(), grant.group(), grant.positions(), System.currentTimeMillis());
            if (entity instanceof ServerPlayer player && isRealPlayer(player)) {
                feedback.placed(player, usage);
            }
        }
    }

    private void denied(ServerLevel level, Entity entity, Placer placer, LimitGroup group, Verdict verdict,
                        Set<BlockKey> positions) {
        if (placer.kind() == Placer.Kind.PLAYER) {
            ServerPlayer player = (ServerPlayer) entity;
            feedback.denied(player, verdict, controller.now());
            resyncs.add(new Resync(player, level, positions));
        } else {
            LOGGER.debug("Denied {} by {} at {}: {}", group.id(), entity, positions, verdict.outcome());
        }
    }

    private static Placer placer(Entity entity) {
        if (entity instanceof ServerPlayer player && isRealPlayer(player)) {
            return Placer.player(player.getUUID(), Permissions.bypass(player));
        }
        return entity instanceof Player ? Placer.fake() : Placer.other();
    }
}
