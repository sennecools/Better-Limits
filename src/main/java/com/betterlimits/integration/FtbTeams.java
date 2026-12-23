package com.betterlimits.integration;

import com.betterlimits.core.Claims;
import com.betterlimits.core.Teams;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** FTB Teams membership through reflection. */
public final class FtbTeams implements Teams {
    static final String API = "dev.ftb.mods.ftbteams.api.FTBTeamsAPI";
    static final String MANAGER = "dev.ftb.mods.ftbteams.api.TeamManager";
    static final String TEAM = "dev.ftb.mods.ftbteams.api.Team";

    private static final Logger LOGGER = LogUtils.getLogger();

    private final MethodHandle api;
    private final MethodHandle managerLoaded;
    private final MethodHandle manager;
    private final MethodHandle teamOf;
    private final MethodHandle teamMembers;
    private final MethodHandle teamId;
    private boolean failureLogged;

    private FtbTeams(ClassLoader loader) throws ReflectiveOperationException {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        Class<?> entry = loader.loadClass(API);
        Class<?> apiType = loader.loadClass(API + "$API");
        Class<?> managerType = loader.loadClass(MANAGER);
        Class<?> teamType = loader.loadClass(TEAM);
        api = lookup.findStatic(entry, "api", MethodType.methodType(apiType));
        managerLoaded = lookup.findVirtual(apiType, "isManagerLoaded", MethodType.methodType(boolean.class));
        manager = lookup.findVirtual(apiType, "getManager", MethodType.methodType(managerType));
        teamOf = lookup.findVirtual(managerType, "getTeamForPlayerID",
                MethodType.methodType(Optional.class, UUID.class));
        teamMembers = lookup.findVirtual(teamType, "getMembers", MethodType.methodType(Set.class));
        teamId = lookup.findVirtual(teamType, "getId", MethodType.methodType(UUID.class));
    }

    public static Teams load(ClassLoader loader, boolean installed) {
        if (!installed) {
            return Teams.SOLO;
        }
        try {
            return new FtbTeams(loader);
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            LOGGER.warn("FTB Teams has an unsupported API; team limits only count the player", incompatible);
            return new Unsupported(incompatible);
        }
    }

    @Override
    public Set<UUID> members(UUID player) {
        Set<UUID> members = new HashSet<>();
        try {
            Optional<?> team = teamOf(player);
            if (team.isPresent()) {
                for (Object member : (Set<?>) teamMembers.invoke(team.get())) {
                    members.add((UUID) member);
                }
            }
            failureLogged = false;
        } catch (Claims.Unavailable notReady) {
            return Set.of(player);
        } catch (Throwable failure) {
            logOnce(failure);
            return Set.of(player);
        }
        members.add(player);
        return Set.copyOf(members);
    }

    @Override
    public UUID teamId(UUID player) {
        try {
            Optional<?> team = teamOf(player);
            // FTB Teams gives a player it does not know yet a personal team with the player's id.
            UUID id = team.isPresent() ? (UUID) teamId.invoke(team.get()) : player;
            Objects.requireNonNull(id, "team id");
            failureLogged = false;
            return id;
        } catch (Claims.Unavailable notReady) {
            throw notReady;
        } catch (Throwable failure) {
            logOnce(failure);
            throw new Claims.Unavailable("FTB Teams lookup failed", failure);
        }
    }

    private Optional<?> teamOf(UUID player) throws Throwable {
        Object instance = api.invoke();
        if (instance == null || !(boolean) managerLoaded.invoke(instance)) {
            throw new Claims.Unavailable("FTB Teams is not ready");
        }
        return (Optional<?>) teamOf.invoke(manager.invoke(instance), player);
    }

    private void logOnce(Throwable failure) {
        if (!failureLogged) {
            failureLogged = true;
            LOGGER.warn("FTB Teams lookup failed; team limits only count the player", failure);
        }
    }

    /** An installed FTB Teams whose teams cannot be read. */
    private record Unsupported(Throwable cause) implements Teams {
        @Override
        public Set<UUID> members(UUID player) {
            return Set.of(player);
        }

        @Override
        public UUID teamId(UUID player) {
            throw new Claims.Unavailable("FTB Teams has an unsupported API", cause);
        }
    }
}
