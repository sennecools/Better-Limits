package com.betterlimits.mc;

import com.betterlimits.config.ConfigStore;
import com.betterlimits.config.Settings;
import com.betterlimits.core.BlockKey;
import com.betterlimits.core.Claims;
import com.betterlimits.core.LimitEngine;
import com.betterlimits.core.LimitGroup;
import com.betterlimits.core.Placements;
import com.betterlimits.core.Teams;
import com.betterlimits.highlight.HighlightPackets;
import com.betterlimits.highlight.HighlightTracker;
import com.betterlimits.integration.FtbChunks;
import com.betterlimits.integration.FtbTeams;
import com.betterlimits.storage.CleanupQueue;
import com.betterlimits.storage.PlacementFile;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.GameProfileCache;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Everything that lives as long as one running server. */
public final class Controller {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long HIGHLIGHT_TICKS = 20 * 20;
    private static final double HIGHLIGHT_RANGE = 256;
    private static final int SHORT_ID = 8;
    private static final long SAVE_RETRY_TICKS = 100;
    private static final long OWNERSHIP_RETRY_TICKS = 100;

    private final MinecraftServer server;
    private final ConfigStore config;
    private final PlacementFile file;
    private final Placements placements;
    private final CleanupQueue cleanupQueue;
    private final UnclaimCleanup cleanup;
    private final LimitEngine engine;
    private final HighlightTracker highlights;
    private final Feedback feedback = new Feedback();
    private final PlacementGuard guard = new PlacementGuard(this, feedback);
    private final Set<BlockKey> suspects = new LinkedHashSet<>();
    private long savedRevision;
    private long chunkSaveRetryAt;
    private long cleanupSaveRetryAt;
    // Volatile: FTB does not promise to post its events on the server thread.
    private volatile boolean ownershipChanged;
    private long ownershipRetryAt;
    private boolean ownershipFailureLogged;

    public Controller(MinecraftServer server, ConfigStore config) {
        this(server, config,
                FtbTeams.load(Controller.class.getClassLoader(), ModList.get().isLoaded("ftbteams")),
                FtbChunks.load(Controller.class.getClassLoader(), ModList.get().isLoaded("ftbchunks")));
    }

    Controller(MinecraftServer server, ConfigStore config, Teams teams, Claims claims) {
        this.server = server;
        this.config = config;
        Path data = server.getWorldPath(LevelResource.ROOT).resolve("data/betterlimits");
        this.file = new PlacementFile(data.resolve("placements.json"));
        try {
            this.placements = new Placements(file.load());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the Better-Limits placements", e);
        }
        try {
            this.cleanupQueue = new CleanupQueue(data.resolve("cleanup.json"));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the Better-Limits cleanup queue", e);
        }
        this.cleanup = new UnclaimCleanup(server, config::get, placements, cleanupQueue);
        this.savedRevision = placements.revision();
        this.engine = new LimitEngine(config::get, placements, teams, claims, new WorldProbe(server));
        this.highlights = new HighlightTracker(new HighlightPackets(server), HIGHLIGHT_TICKS);
        PlacementGuard.activate(guard);
    }

    public Settings settings() {
        return config.get();
    }

    public LimitEngine engine() {
        return engine;
    }

    /** Shows the highlight, or tells the player why it cannot be shown. */
    public void highlight(ServerPlayer player, BlockKey pos) {
        String where = pos.x() + " " + pos.y() + " " + pos.z();
        if (!PlacedBlocks.dimension(player.serverLevel()).equals(pos.dimension())) {
            tell(player, "That block is in " + pos.dimension() + " at " + where + ".");
        } else if (!player.position().closerThan(Vec3.atCenterOf(PlacedBlocks.pos(pos)), HIGHLIGHT_RANGE)) {
            tell(player, "That block is too far away to highlight: " + where + ".");
        } else {
            highlights.show(player.getUUID(), pos, now());
        }
    }

    /** Last known name of an online or offline player, or a shortened id. */
    public String playerName(UUID player) {
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online != null) {
            return online.getGameProfile().getName();
        }
        GameProfileCache cache = server.getProfileCache();
        Optional<GameProfile> known = cache == null ? Optional.empty() : cache.get(player);
        return known.map(GameProfile::getName).orElseGet(() -> player.toString().substring(0, SHORT_ID));
    }

    /** Logs every configured block id that is missing from the registry. */
    public void warnUnknownBlocks() {
        for (LimitGroup group : settings().groups()) {
            for (String block : group.blocks()) {
                if (!BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(block))) {
                    LOGGER.warn("Better-Limits group {} limits {}, but no such block exists", group.id(), block);
                }
            }
        }
    }

    public void checkPlacement(BlockEvent.EntityPlaceEvent event) {
        guard.check(event);
    }

    public void recordPlacement(BlockEvent.EntityPlaceEvent event) {
        guard.record(event);
    }

    /** Has the record of a possibly removed block verified at the end of this tick. */
    public void changed(ServerLevel level, BlockPos pos, BlockState before) {
        BlockKey key = PlacedBlocks.key(PlacedBlocks.dimension(level), PlacedBlocks.primary(pos, before));
        if (placements.get(key) != null) {
            suspects.add(key);
        }
    }

    public void exploded(ServerLevel level, List<BlockPos> affected) {
        affected.forEach(pos -> changed(level, pos, level.getBlockState(pos)));
    }

    /** Has every record's owner brought up to date in the next {@link #tick}. Safe to call from any thread. */
    public void ownershipChanged() {
        ownershipChanged = true;
    }

    /** Has the limited blocks of a chunk that lost its claim removed. Safe to call from any thread. */
    public void unclaimed(String dimension, int chunkX, int chunkZ, UUID teamId, UUID ownerPlayer) {
        server.execute(() -> cleanup.unclaimed(dimension, chunkX, chunkZ, teamId, ownerPlayer));
    }

    public void chunkLoaded(ServerLevel level, ChunkPos chunk) {
        cleanup.loaded(PlacedBlocks.dimension(level), chunk.x, chunk.z);
    }

    public void equipped(ServerPlayer player, LivingEquipmentChangeEvent event) {
        if (event.getSlot() != EquipmentSlot.MAINHAND || event.getFrom().is(event.getTo().getItem())
                || !(event.getTo().getItem() instanceof BlockItem item) || !PlacementGuard.isRealPlayer(player)) {
            return;
        }
        LimitGroup group = settings().groupOf(PlacedBlocks.id(item.getBlock().defaultBlockState()));
        if (group != null) {
            feedback.hint(player, engine.usage(player.getUUID(), group), now());
        }
    }

    public void tick() {
        verifySuspects();
        if (ownershipChanged && now() >= ownershipRetryAt) {
            syncOwnership();
        }
        cleanup.tick();
        guard.resyncClients();
        highlights.tick(now());
        if (now() >= cleanupSaveRetryAt) {
            saveCleanup();
        }
    }

    public void clearHighlights(ServerPlayer player) {
        highlights.clear(player.getUUID());
    }

    public void loggedOut(ServerPlayer player) {
        clearHighlights(player);
        feedback.forget(player.getUUID());
    }

    /** Writes unsaved changes; after a failure the next save tries again. */
    public void save() {
        savePlacements();
        saveCleanup();
    }

    /** Saves the placements, but waits after a failure: many chunks can be saved in one tick. */
    public void saveWithChunk() {
        if (now() >= chunkSaveRetryAt) {
            savePlacements();
        }
    }

    public void close() {
        PlacementGuard.activate(null);
        verifySuspects();
        highlights.clearAll();
        save();
    }

    long now() {
        return server.getTickCount();
    }

    private void syncOwnership() {
        try {
            // Cleared first, so that a change during the resync schedules another one.
            ownershipChanged = false;
            engine.resyncOwnership();
            ownershipFailureLogged = false;
        } catch (Claims.Unavailable e) {
            ownershipChanged = true;
            ownershipRetryAt = now() + OWNERSHIP_RETRY_TICKS;
            if (!ownershipFailureLogged) {
                ownershipFailureLogged = true;
                LOGGER.warn("FTB claims or teams are unavailable; Better-Limits keeps trying to read them", e);
            }
        }
    }

    private void savePlacements() {
        long revision = placements.revision();
        if (revision == savedRevision) {
            return;
        }
        try {
            file.save(placements.all());
            savedRevision = revision;
        } catch (IOException e) {
            chunkSaveRetryAt = now() + SAVE_RETRY_TICKS;
            LOGGER.error("Could not save the Better-Limits placements", e);
        }
    }

    // Does nothing while the queue is unchanged.
    private void saveCleanup() {
        try {
            cleanupQueue.save();
        } catch (IOException e) {
            cleanupSaveRetryAt = now() + SAVE_RETRY_TICKS;
            LOGGER.error("Could not save the Better-Limits cleanup queue", e);
        }
    }

    private void verifySuspects() {
        suspects.forEach(engine::verifyAt);
        suspects.clear();
    }

    private static void tell(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.YELLOW));
    }
}
