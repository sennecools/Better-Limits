package com.betterlimits.mc;

import com.betterlimits.command.Permissions;
import com.betterlimits.config.Settings;
import com.betterlimits.core.BlockKey;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Placer;
import com.betterlimits.core.Usage;
import com.betterlimits.core.Verdict;
import com.betterlimits.mc.PlacedBlocks.Change;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.DataResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Checks and records every limited block written to a loaded chunk, whether NeoForge posts an event for it or not. */
public final class PlacementGuard {
    private static final Logger LOGGER = LogUtils.getLogger();
    // The mixins have no other way to reach the running server's state.
    private static PlacementGuard active;

    private record Grant(LimitGroup group, Verdict verdict, Set<BlockKey> positions) {
    }

    /** Who is behind the block writes of the running action; the entity is null for a machine. */
    private record Actor(Entity entity) {
    }

    /** A written block that is not recorded yet, because a place event may still revert it. */
    private record Captured(ServerLevel level, BlockPos pos, Entity entity, Grant grant) {
    }

    private record Index(Settings settings, Map<Block, LimitGroup> groups) {
    }

    private record Resync(ServerPlayer player, ServerLevel level, Set<BlockKey> positions) {
    }

    private final Controller controller;
    private final Feedback feedback;
    private final List<Resync> resyncs = new ArrayList<>();
    private final List<Captured> captured = new ArrayList<>();
    private Actor actor;
    private boolean captureRefused;
    private Index index;

    PlacementGuard(Controller controller, Feedback feedback) {
        this.controller = controller;
        this.feedback = feedback;
    }

    static void activate(PlacementGuard guard) {
        active = guard;
    }

    /** Runs a {@code BlockItem} placement in the name of its player, unless its block is refused up front. */
    public static boolean place(BlockPlaceContext context, BlockState state, BooleanSupplier placement) {
        PlacementGuard guard = active;
        if (guard == null || !(context.getLevel() instanceof ServerLevel level)) {
            return placement.getAsBoolean();
        }
        BlockPos pos = context.getClickedPos().immutable();
        Player player = context.getPlayer();
        return guard.admit(level, player, List.of(new Change(pos, level.getBlockState(pos), state))).isPresent()
                && guard.act(player, placement::getAsBoolean);
    }

    /** Runs an interaction whose block writes all count as placed by this entity. */
    public static <T> T attribute(Entity entity, Supplier<T> action) {
        PlacementGuard guard = active;
        return guard == null ? action.get() : guard.act(entity, action);
    }

    /** Asked before a packed block is unpacked, because Mekanism carries on after a refused write. */
    public static boolean mayUnpack(Level level, BlockPos pos, Player player) {
        PlacementGuard guard = active;
        if (guard == null || !(level instanceof ServerLevel server) || player == null || !player.isShiftKeyDown()) {
            return true;
        }
        Optional<DataResult<BlockState>> packed = PackedBlock.at(server, pos);
        if (packed.isEmpty()) {
            return true;
        }
        packed.get().ifError(error -> LOGGER.error("Kept the block at {} packed, because it cannot be read: {}",
                pos, error.message()));
        return packed.get().result()
                .flatMap(state -> guard.admit(server, player,
                        List.of(new Change(pos, server.getBlockState(pos), state))))
                .isPresent();
    }

    /** Keeps a piston from moving limited blocks, because a refused landing would destroy them. */
    public static boolean mayMove(Level level, PistonStructureResolver structure) {
        PlacementGuard guard = active;
        if (guard == null || !(level instanceof ServerLevel server) || structure.getToPush().stream()
                .allMatch(pos -> guard.groupOf(server.getBlockState(pos)) == null)) {
            return true;
        }
        // Clients carry out the pull of a retracting piston themselves, so they need the real blocks again.
        for (BlockPos pos : structure.getToPush()) {
            server.getChunkSource().blockChanged(pos);
            server.getChunkSource().blockChanged(pos.relative(structure.getPushDirection()));
        }
        return false;
    }

    /** Whether {@link #write} would let this block through now; for machines that lose it by ignoring a refusal. */
    public static boolean mayAutomate(Level level, BlockPos pos, BlockState state) {
        PlacementGuard guard = active;
        if (guard == null || !(level instanceof ServerLevel server) || !server.getServer().isSameThread()
                || guard.keeps(pos, server.getBlockState(pos), state)) {
            return true;
        }
        LimitGroup placed = guard.checkedGroup(server, pos, state);
        return placed == null || guard.admitWrite(server, pos, placed).isPresent();
    }

    /** Runs a chunk's block write; null, as for a write that changes nothing, when the block is refused. */
    public static BlockState write(LevelChunk chunk, BlockPos pos, BlockState state, Supplier<BlockState> write) {
        PlacementGuard guard = active;
        // Other threads only write while generating the world.
        if (guard == null || !(chunk.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return write.get();
        }
        BlockState before = chunk.getBlockState(pos);
        if (guard.keeps(pos, before, state)) {
            return write.get();
        }
        LimitGroup placed = guard.checkedGroup(level, pos, state);
        BlockState replaced = placed == null ? write.get()
                : guard.writeLimited(level, chunk, pos, placed, write);
        if (guard.groupOf(before) != null) {
            guard.controller.changed(level, pos, before);
        }
        return replaced;
    }

    /** Whether a write neither places nor removes a limited block. */
    private boolean keeps(BlockPos pos, BlockState before, BlockState state) {
        LimitGroup group = groupOf(state);
        return groupOf(before) == group && (group == null
                || PlacedBlocks.primary(pos, before).equals(PlacedBlocks.primary(pos, state)));
    }

    /** The group that has to allow a write, or null when the write needs no check. */
    private LimitGroup checkedGroup(ServerLevel level, BlockPos pos, BlockState state) {
        return level.restoringBlockSnapshots || !PlacedBlocks.primary(pos, state).equals(pos) ? null : groupOf(state);
    }

    private BlockState writeLimited(ServerLevel level, LevelChunk chunk, BlockPos pos, LimitGroup group,
                                    Supplier<BlockState> write) {
        boolean capturing = capturing(level);
        Optional<Grant> grant = admitWrite(level, pos, group);
        if (grant.isEmpty()) {
            return null;
        }
        BlockState replaced = write.get();
        if (replaced == null || groupOf(chunk.getBlockState(pos)) != group) {
            return replaced;
        }
        if (capturing) {
            captured.add(new Captured(level, pos.immutable(), actingEntity(), grant.get()));
        } else {
            record(actingEntity(), List.of(grant.get()));
        }
        return replaced;
    }

    /** What to record once the block is written, or empty when its group denies it to the running action. */
    private Optional<Grant> admitWrite(ServerLevel level, BlockPos pos, LimitGroup group) {
        Set<BlockKey> positions = Set.of(PlacedBlocks.key(PlacedBlocks.dimension(level), pos));
        Entity entity = actingEntity();
        Placer placer = placer(entity);
        Verdict verdict = check(placer, group, positions);
        if (!verdict.allowed()) {
            denied(level, entity, placer, group, verdict, positions);
            captureRefused |= capturing(level);
            return Optional.empty();
        }
        return Optional.of(new Grant(group, verdict, positions));
    }

    private Entity actingEntity() {
        return actor == null ? null : actor.entity();
    }

    private boolean capturing(ServerLevel level) {
        return actor != null && level.captureBlockSnapshots;
    }

    private <T> T act(Entity entity, Supplier<T> action) {
        Actor outer = actor;
        actor = new Actor(entity);
        try {
            return action.get();
        } finally {
            actor = outer;
            if (outer == null) {
                settleCaptured();
            }
        }
    }

    /** Records the captured blocks that still stand although no place event was posted for them. */
    private void settleCaptured() {
        captureRefused = false;
        List<Captured> eventless = captured.stream().filter(this::stands).toList();
        captured.clear();
        eventless.forEach(block -> record(block.entity(), List.of(block.grant())));
    }

    private boolean stands(Captured block) {
        return block.grant().group().equals(groupOf(block.level().getBlockState(block.pos())));
    }

    /** Also cancels when a part of the placement was refused while it was captured, so that no half of it stays. */
    void check(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        boolean refused = captureRefused;
        captureRefused = false;
        if (refused || admit(level, event.getEntity(), changes(level, event)).isEmpty()) {
            event.setCanceled(true);
        }
    }

    /** Admits again because a listener in between may have changed the blocks or revived a cancelled event. */
    void record(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Optional<List<Grant>> grants = admit(level, event.getEntity(), changes(level, event));
        if (grants.isEmpty()) {
            event.setCanceled(true);
        } else {
            record(event.getEntity(), grants.get());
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
            Verdict verdict = check(placer, entry.getKey(), entry.getValue());
            if (!verdict.allowed()) {
                denied(level, entity, placer, entry.getKey(), verdict, entry.getValue());
                return Optional.empty();
            }
            grants.add(new Grant(entry.getKey(), verdict, entry.getValue()));
        }
        return Optional.of(grants);
    }

    /** Captured blocks have no record yet, so they are checked together with the new ones. */
    private Verdict check(Placer placer, LimitGroup group, Set<BlockKey> positions) {
        Set<BlockKey> together = new HashSet<>(positions);
        for (Captured block : captured) {
            if (block.grant().group().equals(group) && stands(block)) {
                together.addAll(block.grant().positions());
            }
        }
        return controller.engine().check(placer, group, together);
    }

    private void record(Entity entity, List<Grant> grants) {
        for (Grant grant : grants) {
            captured.removeIf(block -> grant.positions().containsAll(block.grant().positions()));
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

    /** Runs for every block write, so it looks up the block itself instead of building its id. */
    private LimitGroup groupOf(BlockState state) {
        Settings settings = controller.settings();
        Index current = index;
        if (current == null || current.settings() != settings) {
            current = new Index(settings, index(settings));
            index = current;
        }
        return current.groups().get(state.getBlock());
    }

    static Map<Block, LimitGroup> index(Settings settings) {
        Map<Block, LimitGroup> groups = new IdentityHashMap<>();
        for (LimitGroup group : settings.groups()) {
            for (String block : group.blocks()) {
                BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(block))
                        .ifPresent(known -> groups.put(known, group));
            }
        }
        return groups;
    }

    private static Placer placer(Entity entity) {
        if (entity instanceof ServerPlayer player && isRealPlayer(player)) {
            return Placer.player(player.getUUID(), Permissions.bypass(player));
        }
        return entity instanceof Player ? Placer.fake() : Placer.other();
    }
}
