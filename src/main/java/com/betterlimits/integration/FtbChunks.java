package com.betterlimits.integration;

import com.betterlimits.core.BlockKey;
import com.betterlimits.core.Claims;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;
import java.util.UUID;

/** FTB Chunks claim ownership through reflection. */
public final class FtbChunks implements Claims {
    static final String API = "dev.ftb.mods.ftbchunks.api.FTBChunksAPI";
    static final String MANAGER = "dev.ftb.mods.ftbchunks.api.ClaimedChunkManager";
    static final String CHUNK = "dev.ftb.mods.ftbchunks.api.ClaimedChunk";
    static final String TEAM_DATA = "dev.ftb.mods.ftbchunks.api.ChunkTeamData";
    static final String POS = "dev.ftb.mods.ftblibrary.math.ChunkDimPos";

    private static final Logger LOGGER = LogUtils.getLogger();

    private final MethodHandle api;
    private final MethodHandle managerLoaded;
    private final MethodHandle manager;
    private final MethodHandle newPos;
    private final MethodHandle chunkAt;
    private final MethodHandle teamData;
    private final MethodHandle team;
    private final MethodHandle teamOwner;
    private final MethodHandle teamId;
    private final MethodHandle isPlayerTeam;
    private boolean failureLogged;

    private FtbChunks(ClassLoader loader) throws ReflectiveOperationException {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        Class<?> entry = loader.loadClass(API);
        Class<?> apiType = loader.loadClass(API + "$API");
        Class<?> managerType = loader.loadClass(MANAGER);
        Class<?> chunkType = loader.loadClass(CHUNK);
        Class<?> dataType = loader.loadClass(TEAM_DATA);
        Class<?> teamType = loader.loadClass(FtbTeams.TEAM);
        Class<?> posType = loader.loadClass(POS);
        api = lookup.findStatic(entry, "api", MethodType.methodType(apiType));
        managerLoaded = lookup.findVirtual(apiType, "isManagerLoaded", MethodType.methodType(boolean.class));
        manager = lookup.findVirtual(apiType, "getManager", MethodType.methodType(managerType));
        newPos = lookup.findConstructor(posType,
                MethodType.methodType(void.class, ResourceKey.class, int.class, int.class));
        chunkAt = lookup.findVirtual(managerType, "getChunk", MethodType.methodType(chunkType, posType));
        teamData = lookup.findVirtual(chunkType, "getTeamData", MethodType.methodType(dataType));
        team = lookup.findVirtual(dataType, "getTeam", MethodType.methodType(teamType));
        teamOwner = lookup.findVirtual(teamType, "getOwner", MethodType.methodType(UUID.class));
        teamId = lookup.findVirtual(teamType, "getId", MethodType.methodType(UUID.class));
        isPlayerTeam = lookup.findVirtual(teamType, "isPlayerTeam", MethodType.methodType(boolean.class));
    }

    public static Claims load(ClassLoader loader, boolean installed) {
        if (!installed) {
            return Claims.NONE;
        }
        try {
            return new FtbChunks(loader);
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            LOGGER.warn("FTB Chunks has an unsupported API; claims have no known owner", incompatible);
            return Claims.NONE;
        }
    }

    @Override
    public Optional<UUID> owner(BlockKey pos) {
        try {
            Object instance = api.invoke();
            if (instance == null || !(boolean) managerLoaded.invoke(instance)) {
                return Optional.empty();
            }
            ResourceKey<?> dimension = ResourceKey.create(Registries.DIMENSION,
                    ResourceLocation.parse(pos.dimension()));
            Object chunk = chunkAt.invoke(manager.invoke(instance),
                    newPos.invoke(dimension, pos.chunkX(), pos.chunkZ()));
            if (chunk == null) {
                return Optional.empty();
            }
            Object claimant = team.invoke(teamData.invoke(chunk));
            // The team of a player without a party reports no owner; its id is the player's.
            UUID owner = (UUID) ((boolean) isPlayerTeam.invoke(claimant) ? teamId : teamOwner).invoke(claimant);
            failureLogged = false;
            return Optional.ofNullable(owner).filter(id -> !id.equals(Util.NIL_UUID));
        } catch (Throwable failure) {
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("FTB Chunks lookup failed; claims have no known owner", failure);
            }
            return Optional.empty();
        }
    }
}
