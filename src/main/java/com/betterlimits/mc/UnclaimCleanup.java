package com.betterlimits.mc;

import com.betterlimits.config.Settings;
import com.betterlimits.core.BlockKey;
import com.betterlimits.core.BlockProbe;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Placement;
import com.betterlimits.core.Placements;
import com.betterlimits.storage.CleanupQueue;
import com.betterlimits.storage.CleanupQueue.Job;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Drops the limited blocks of unclaimed chunks as items, as soon as their chunk is loaded anyway. */
final class UnclaimCleanup {
    static final int RETRY_TICKS = 100;
    static final int UNLOADED_RETRY_TICKS = 1200;
    private static final Logger LOGGER = LogUtils.getLogger();

    @FunctionalInterface
    interface Dropper {
        /** Turns a block in a loaded chunk into its drops; false when it was left standing untouched. */
        boolean drop(BlockKey pos);
    }

    @FunctionalInterface
    interface Notifier {
        /** False when the player is offline. */
        boolean tell(UUID player, int dropped);
    }

    record Chunk(String dimension, int x, int z) {
        static Chunk of(BlockKey pos) {
            return new Chunk(pos.dimension(), pos.chunkX(), pos.chunkZ());
        }
    }

    private final Supplier<Settings> settings;
    private final Placements placements;
    private final CleanupQueue queue;
    private final BlockProbe probe;
    private final Dropper dropper;
    private final Notifier notifier;
    private final Map<Chunk, Long> scheduled = new LinkedHashMap<>();
    private long ticks;

    UnclaimCleanup(MinecraftServer server, Supplier<Settings> settings, Placements placements, CleanupQueue queue) {
        this(settings, placements, queue, new WorldProbe(server), pos -> drop(server, pos),
                (player, dropped) -> tell(server, player, dropped));
    }

    UnclaimCleanup(Supplier<Settings> settings, Placements placements, CleanupQueue queue, BlockProbe probe,
                   Dropper dropper, Notifier notifier) {
        this.settings = settings;
        this.placements = placements;
        this.queue = queue;
        this.probe = probe;
        this.dropper = dropper;
        this.notifier = notifier;
        // Chunks that loaded before this existed never reach loaded().
        scheduleAll();
    }

    /** Queues every recorded block in the chunk. Without an {@code ownerPlayer} each block's own owner is told. */
    void unclaimed(String dimension, int chunkX, int chunkZ, UUID teamId, UUID ownerPlayer) {
        Chunk chunk = new Chunk(dimension, chunkX, chunkZ);
        List<Placement> found = placements.all().stream()
                .filter(placement -> Chunk.of(placement.pos()).equals(chunk))
                .toList();
        if (!found.isEmpty()) {
            found.forEach(placement -> queue.enqueue(
                    List.of(placement), ownerPlayer == null ? placement.owner() : ownerPlayer));
            scheduled.put(chunk, ticks);
            LOGGER.info("Team {} unclaimed chunk {} {} in {}: {} limited blocks will be dropped",
                    teamId, chunkX, chunkZ, dimension, found.size());
        }
    }

    void loaded(String dimension, int chunkX, int chunkZ) {
        if (!queue.inChunk(dimension, chunkX, chunkZ).isEmpty()) {
            scheduled.put(new Chunk(dimension, chunkX, chunkZ), ticks);
        }
    }

    void tick() {
        ticks++;
        // A chunk that stayed in memory can become accessible again without another load event.
        if (ticks % UNLOADED_RETRY_TICKS == 0) {
            scheduleAll();
        }
        // Taken out first: a drop can load or unclaim chunks, which then wait for the next tick.
        List<Chunk> ready = scheduled.entrySet().stream()
                .filter(entry -> entry.getValue() <= ticks).map(Map.Entry::getKey).toList();
        ready.forEach(scheduled::remove);
        ready.forEach(this::process);
        queue.notices().forEach((player, dropped) -> {
            if (notifier.tell(player, dropped)) {
                queue.notified(player);
            }
        });
    }

    private void scheduleAll() {
        queue.jobs().forEach(job -> scheduled.putIfAbsent(Chunk.of(job.pos()), ticks));
    }

    private void process(Chunk chunk) {
        for (Job job : queue.inChunk(chunk.dimension(), chunk.x(), chunk.z())) {
            if (!process(job)) {
                scheduled.putIfAbsent(chunk, ticks + RETRY_TICKS);
            }
        }
    }

    /** False when the block still stands in a loaded chunk and has to be tried again. */
    private boolean process(Job job) {
        LimitGroup group = settings.get().group(job.group());
        if (group == null || !recorded(job)) {
            queue.complete(job, false);
            return true;
        }
        return switch (probe.probe(job.pos(), group)) {
            case UNLOADED -> true;
            case GONE -> {
                finish(job, false);
                yield true;
            }
            case PRESENT -> {
                boolean dropped = dropper.drop(job.pos());
                if (dropped) {
                    finish(job, true);
                }
                yield dropped;
            }
        };
    }

    private void finish(Job job, boolean dropped) {
        placements.remove(job.pos());
        queue.complete(job, dropped);
    }

    private boolean recorded(Job job) {
        Placement placement = placements.get(job.pos());
        return placement != null && placement.group().equals(job.group()) && placement.placedAt() == job.placedAt();
    }

    static String notice(int dropped) {
        return (dropped == 1 ? "1 limited block was" : dropped + " limited blocks were")
                + " dropped as items because the chunk was unclaimed.";
    }

    private static boolean tell(MinecraftServer server, UUID player, int dropped) {
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online == null) {
            return false;
        }
        online.sendSystemMessage(Component.literal(notice(dropped)).withStyle(ChatFormatting.YELLOW));
        return true;
    }

    private static boolean drop(MinecraftServer server, BlockKey key) {
        ServerLevel level = server.getLevel(
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(key.dimension())));
        // Without the game rule nothing would drop.
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) {
            return false;
        }
        for (Chunk chunk : touchedNeighbours(key)) {
            if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null) {
                return false;
            }
        }
        BlockPos pos = PlacedBlocks.pos(key);
        BlockState state = level.getBlockState(pos);
        BlockEntity blockEntity = level.getBlockEntity(pos);
        Item item = state.getBlock().asItem();
        int lying = lying(level, pos, item);
        // Removed before dropping, like a player's break: a block that stays must not have dropped anything.
        if (!level.removeBlock(pos, false)) {
            return false;
        }
        List<ItemStack> drops = Block.getDrops(state, level, pos, blockEntity, null, silkTouch(level));
        // Without loot the block itself drops, unless its removal did that already, like the foot of a bed.
        if (drops.stream().allMatch(ItemStack::isEmpty) && lying(level, pos, item) == lying) {
            drops = List.of(new ItemStack(item));
        }
        drops.forEach(stack -> Block.popResource(level, pos, stack));
        return true;
    }

    /** The other chunks that the block updates of a removal at this position would load. */
    static List<Chunk> touchedNeighbours(BlockKey pos) {
        return Direction.Plane.HORIZONTAL.stream()
                .map(side -> new Chunk(pos.dimension(),
                        (pos.x() + side.getStepX()) >> 4, (pos.z() + side.getStepZ()) >> 4))
                .filter(chunk -> !chunk.equals(Chunk.of(pos)))
                .toList();
    }

    private static ItemStack silkTouch(ServerLevel level) {
        ItemStack tool = new ItemStack(Items.NETHERITE_PICKAXE);
        tool.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.SILK_TOUCH), 1);
        return tool;
    }

    private static int lying(ServerLevel level, BlockPos pos, Item item) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2)).stream()
                .map(ItemEntity::getItem).filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }
}
