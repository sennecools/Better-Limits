package com.betterlimits.integration;

import com.betterlimits.core.Teams;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashSet;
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
    }

    public static Teams load(ClassLoader loader, boolean installed) {
        if (!installed) {
            return Teams.SOLO;
        }
        try {
            return new FtbTeams(loader);
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            LOGGER.warn("FTB Teams has an unsupported API; team limits only count the player", incompatible);
            return Teams.SOLO;
        }
    }

    @Override
    public Set<UUID> members(UUID player) {
        Set<UUID> members = new HashSet<>();
        try {
            Object instance = api.invoke();
            if (instance != null && (boolean) managerLoaded.invoke(instance)) {
                Optional<?> team = (Optional<?>) teamOf.invoke(manager.invoke(instance), player);
                if (team.isPresent()) {
                    for (Object member : (Set<?>) teamMembers.invoke(team.get())) {
                        members.add((UUID) member);
                    }
                }
                failureLogged = false;
            }
        } catch (Throwable failure) {
            members.clear();
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("FTB Teams lookup failed; team limits only count the player", failure);
            }
        }
        members.add(player);
        return Set.copyOf(members);
    }
}
