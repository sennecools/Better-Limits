package com.betterlimits;

import com.betterlimits.command.LimitsCommands;
import com.betterlimits.command.Permissions;
import com.betterlimits.config.ConfigStore;
import com.betterlimits.integration.FtbEvents;
import com.betterlimits.mc.Controller;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkDataEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.UUID;

@Mod(BetterLimits.MOD_ID)
public final class BetterLimits {
    public static final String MOD_ID = "betterlimits";

    private final ConfigStore config = new ConfigStore(FMLPaths.CONFIGDIR.get().resolve(MOD_ID + ".json"));
    // Only present while a server runs; commands register before that, so they read it through a supplier.
    private volatile Controller controller;

    public BetterLimits(IEventBus modEvents) {
        loadConfig();
        modEvents.addListener(this::setup);
        IEventBus events = NeoForge.EVENT_BUS;
        events.addListener(this::registerCommands);
        events.addListener(Permissions::register);
        events.addListener(this::serverStarting);
        events.addListener(this::serverStarted);
        events.addListener(this::serverTick);
        events.addListener(this::levelSaved);
        events.addListener(this::chunkLoaded);
        events.addListener(this::chunkSaved);
        events.addListener(this::serverStopping);
        events.addListener(this::serverStopped);
        events.addListener(this::checkPlacement);
        // Lowest priority so that a placement another mod cancels is never recorded.
        events.addListener(EventPriority.LOWEST, this::recordPlacement);
        events.addListener(this::blockBroken);
        // Lowest priority so that blocks another mod protects are already off the list.
        events.addListener(EventPriority.LOWEST, this::exploded);
        events.addListener(this::equipmentChanged);
        events.addListener(this::playerLoggedOut);
        events.addListener(this::playerChangedDimension);
        events.addListener(this::playerRespawned);
    }

    // Enqueued because mods load in parallel and Architectury's listener lists are not synchronized.
    private void setup(FMLCommonSetupEvent event) {
        ModList mods = ModList.get();
        event.enqueueWork(() -> FtbEvents.register(BetterLimits.class.getClassLoader(), mods.isLoaded("ftbteams"),
                mods.isLoaded("ftbchunks"), this::ownershipChanged, this::unclaimed));
    }

    private void loadConfig() {
        try {
            config.reload();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the Better-Limits config", e);
        }
    }

    private void registerCommands(RegisterCommandsEvent event) {
        LimitsCommands.register(event.getDispatcher(), config, () -> controller);
    }

    private void serverStarting(ServerStartingEvent event) {
        controller = new Controller(event.getServer(), config);
    }

    private void serverStarted(ServerStartedEvent event) {
        controller.warnUnknownBlocks();
        // Migrates records from before this version, and catches up on changes made while the mod was absent.
        controller.ownershipChanged();
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (controller != null) {
            controller.tick();
        }
    }

    private void levelSaved(LevelEvent.Save event) {
        if (controller != null && event.getLevel() instanceof ServerLevel level
                && level.dimension() == Level.OVERWORLD) {
            controller.save();
        }
    }

    private void chunkLoaded(ChunkEvent.Load event) {
        if (controller != null && event.getLevel() instanceof ServerLevel level) {
            controller.chunkLoaded(level, event.getChunk().getPos());
        }
    }

    // Chunks are also saved between world saves. Posted before the chunk is written, so that a crash cannot leave
    // blocks on disk without their records; the opposite, records without blocks, is cleaned up by verification.
    private void chunkSaved(ChunkDataEvent.Save event) {
        if (controller != null) {
            controller.saveWithChunk();
        }
    }

    private void serverStopping(ServerStoppingEvent event) {
        if (controller != null) {
            controller.close();
        }
    }

    // Kept until here so that the last world save can retry a failed write.
    private void serverStopped(ServerStoppedEvent event) {
        controller = null;
    }

    private void ownershipChanged() {
        Controller running = controller;
        if (running != null) {
            running.ownershipChanged();
        }
    }

    private void unclaimed(String dimension, int chunkX, int chunkZ, UUID teamId, UUID ownerPlayer) {
        Controller running = controller;
        if (running != null) {
            running.unclaimed(dimension, chunkX, chunkZ, teamId, ownerPlayer);
        }
    }

    private void checkPlacement(BlockEvent.EntityPlaceEvent event) {
        if (controller != null) {
            controller.checkPlacement(event);
        }
    }

    private void recordPlacement(BlockEvent.EntityPlaceEvent event) {
        if (controller != null) {
            controller.recordPlacement(event);
        }
    }

    private void blockBroken(BlockEvent.BreakEvent event) {
        if (controller != null && event.getLevel() instanceof ServerLevel level) {
            controller.changed(level, event.getPos(), event.getState());
        }
    }

    private void exploded(ExplosionEvent.Detonate event) {
        if (controller != null && event.getLevel() instanceof ServerLevel level) {
            controller.exploded(level, event.getAffectedBlocks());
        }
    }

    private void equipmentChanged(LivingEquipmentChangeEvent event) {
        if (controller != null && event.getEntity() instanceof ServerPlayer player) {
            controller.equipped(player, event);
        }
    }

    private void playerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (controller != null && event.getEntity() instanceof ServerPlayer player) {
            controller.loggedOut(player);
        }
    }

    private void playerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (controller != null && event.getEntity() instanceof ServerPlayer player) {
            controller.clearHighlights(player);
        }
    }

    private void playerRespawned(PlayerEvent.PlayerRespawnEvent event) {
        if (controller != null && event.getEntity() instanceof ServerPlayer player) {
            controller.clearHighlights(player);
        }
    }
}
