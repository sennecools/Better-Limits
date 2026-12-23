package com.betterlimits.integration;

import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceKey;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.function.Consumer;

/** FTB Teams and FTB Chunks events through reflection. */
public final class FtbEvents {
    static final String EVENT = "dev.architectury.event.Event";
    static final String TEAM_EVENTS = "dev.ftb.mods.ftbteams.api.event.TeamEvent";
    static final String CLAIM_EVENTS = "dev.ftb.mods.ftbchunks.api.event.ClaimedChunkEvent";

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.publicLookup();

    private final Unclaimed unclaimed;
    private final MethodHandle chunkPos;
    private final MethodHandle dimension;
    private final MethodHandle chunkX;
    private final MethodHandle chunkZ;
    private final MethodHandle teamData;
    private final MethodHandle team;
    private final MethodHandle teamId;
    private final MethodHandle teamOwner;
    private final MethodHandle isPlayerTeam;
    private boolean failureLogged;

    private FtbEvents(ClassLoader loader, Unclaimed unclaimed) throws ReflectiveOperationException {
        this.unclaimed = unclaimed;
        Class<?> chunkType = loader.loadClass(FtbChunks.CHUNK);
        Class<?> posType = loader.loadClass(FtbChunks.POS);
        Class<?> dataType = loader.loadClass(FtbChunks.TEAM_DATA);
        Class<?> teamType = loader.loadClass(FtbTeams.TEAM);
        chunkPos = LOOKUP.findVirtual(chunkType, "getPos", MethodType.methodType(posType));
        dimension = LOOKUP.findVirtual(posType, "dimension", MethodType.methodType(ResourceKey.class));
        chunkX = LOOKUP.findVirtual(posType, "x", MethodType.methodType(int.class));
        chunkZ = LOOKUP.findVirtual(posType, "z", MethodType.methodType(int.class));
        teamData = LOOKUP.findVirtual(chunkType, "getTeamData", MethodType.methodType(dataType));
        team = LOOKUP.findVirtual(dataType, "getTeam", MethodType.methodType(teamType));
        teamId = LOOKUP.findVirtual(teamType, "getId", MethodType.methodType(UUID.class));
        teamOwner = LOOKUP.findVirtual(teamType, "getOwner", MethodType.methodType(UUID.class));
        isPlayerTeam = LOOKUP.findVirtual(teamType, "isPlayerTeam", MethodType.methodType(boolean.class));
    }

    /** {@code changed} runs while FTB is still applying the change, so it must only schedule work. */
    public static void register(ClassLoader loader, boolean teamsInstalled, boolean chunksInstalled,
                                Runnable changed, Unclaimed unclaimed) {
        if (teamsInstalled) {
            try {
                registerTeams(loader, changed);
            } catch (Throwable incompatible) {
                LOGGER.warn("FTB Teams has unsupported events; party changes go unnoticed", incompatible);
            }
        }
        if (chunksInstalled) {
            try {
                registerChunks(loader, changed, unclaimed);
            } catch (Throwable incompatible) {
                LOGGER.warn("FTB Chunks has unsupported events; claim changes go unnoticed", incompatible);
            }
        }
    }

    private static void registerTeams(ClassLoader loader, Runnable changed) throws Throwable {
        Class<?> eventType = loader.loadClass(EVENT);
        Class<?> events = loader.loadClass(TEAM_EVENTS);
        MethodHandle register = registrar(eventType);
        // Covers create, join, leave, kick and disband; PLAYER_JOINED_PARTY is not posted for offline players.
        Object playerChanged = event(events, "PLAYER_CHANGED", eventType);
        Object ownershipTransferred = event(events, "OWNERSHIP_TRANSFERRED", eventType);
        Consumer<Object> listener = event -> changed.run();
        register.invoke(playerChanged, listener);
        register.invoke(ownershipTransferred, listener);
    }

    private static void registerChunks(ClassLoader loader, Runnable changed, Unclaimed unclaimed) throws Throwable {
        Class<?> eventType = loader.loadClass(EVENT);
        Class<?> events = loader.loadClass(CLAIM_EVENTS);
        Class<?> listenerType = loader.loadClass(CLAIM_EVENTS + "$After");
        LOOKUP.findVirtual(listenerType, "after", MethodType.methodType(void.class,
                CommandSourceStack.class, loader.loadClass(FtbChunks.CHUNK)));
        MethodHandle register = registrar(eventType);
        Object afterClaim = event(events, "AFTER_CLAIM", eventType);
        Object afterUnclaim = event(events, "AFTER_UNCLAIM", eventType);
        FtbEvents claims = new FtbEvents(loader, unclaimed);
        register.invoke(afterClaim, claimListener(listenerType, chunk -> changed.run()));
        register.invoke(afterUnclaim, claimListener(listenerType, claims::unclaimed));
    }

    private static MethodHandle registrar(Class<?> eventType) throws ReflectiveOperationException {
        return LOOKUP.findVirtual(eventType, "register", MethodType.methodType(void.class, Object.class));
    }

    private static Object event(Class<?> events, String name, Class<?> eventType) throws Throwable {
        return LOOKUP.findStaticGetter(events, name, eventType).invoke();
    }

    private static Object claimListener(Class<?> type, Consumer<Object> action) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) ->
                switch (method.getName()) {
                    case "after" -> {
                        action.accept(args[1]);
                        yield null;
                    }
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "Better-Limits claim listener";
                    default -> throw new UnsupportedOperationException(method.toString());
                });
    }

    // Must not throw: FTB Chunks posts this halfway through removing the claim.
    private void unclaimed(Object chunk) {
        try {
            Object pos = chunkPos.invoke(chunk);
            ResourceKey<?> level = (ResourceKey<?>) dimension.invoke(pos);
            Object claimant = team.invoke(teamData.invoke(chunk));
            UUID id = (UUID) teamId.invoke(claimant);
            // The team of a player without a party reports no owner; its id is the player's.
            UUID owner = (boolean) isPlayerTeam.invoke(claimant) ? id : (UUID) teamOwner.invoke(claimant);
            unclaimed.accept(level.location().toString(), (int) chunkX.invoke(pos), (int) chunkZ.invoke(pos), id,
                    Util.NIL_UUID.equals(owner) ? null : owner);
            failureLogged = false;
        } catch (Throwable failure) {
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("Handling an FTB Chunks unclaim failed", failure);
            }
        }
    }

    /** A chunk that lost its claim, with the team that held it; {@code ownerPlayer} is null for a server team. */
    @FunctionalInterface
    public interface Unclaimed {
        void accept(String dimension, int chunkX, int chunkZ, UUID teamId, UUID ownerPlayer);
    }
}
