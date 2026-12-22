package com.betterlimits.core;

import com.betterlimits.config.Settings;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Every limit decision, free of Minecraft types. */
public final class LimitEngine {
    private final Supplier<Settings> settings;
    private final Placements placements;
    private final Teams teams;
    private final Claims claims;
    private final BlockProbe probe;

    public LimitEngine(Supplier<Settings> settings, Placements placements, Teams teams, Claims claims,
                       BlockProbe probe) {
        this.settings = settings;
        this.placements = placements;
        this.teams = teams;
        this.claims = claims;
        this.probe = probe;
    }

    /**
     * Decides whether all of these positions may be placed together. Ghost records of the accountable team are pruned
     * before a limit denies. The returned usage is the current one, without the new blocks.
     */
    public Verdict check(Placer placer, LimitGroup group, Set<BlockKey> positions) {
        if (placer.kind() == Placer.Kind.FAKE && settings.get().blockFakePlayers()) {
            return new Verdict(Verdict.Outcome.FAKE_PLAYER, null, null);
        }
        Optional<UUID> accountable = placer.kind() == Placer.Kind.PLAYER
                ? Optional.of(placer.id()) : claimOwner(positions);
        if (accountable.isEmpty()) {
            return new Verdict(Verdict.Outcome.NO_OWNER, null, null);
        }
        UUID owner = accountable.get();
        Set<UUID> team = teams.members(owner);
        Usage usage = usage(owner, team, group, positions);
        if (placer.bypass()) {
            return new Verdict(Verdict.Outcome.ALLOWED, owner, usage);
        }
        if (outcome(usage, positions.size()) != Verdict.Outcome.ALLOWED
                && verify(placements.of(group.id(), team)) > 0) {
            usage = usage(owner, team, group, positions);
        }
        return new Verdict(outcome(usage, positions.size()), owner, usage);
    }

    /** Records placed blocks and returns the owner's usage including them. */
    public Usage record(UUID owner, LimitGroup group, Set<BlockKey> positions, long now) {
        for (BlockKey pos : positions) {
            placements.put(new Placement(pos, group.id(), owner, now));
        }
        return usage(owner, group);
    }

    public Usage usage(UUID player, LimitGroup group) {
        return usage(player, teams.members(player), group, Set.of());
    }

    /** Placements of the player, or of their whole current team. */
    public List<Placement> list(UUID player, LimitGroup group, boolean team) {
        return placements.of(group.id(), team ? teams.members(player) : Set.of(player));
    }

    /** Prunes records whose block is gone from a loaded chunk and returns how many were pruned. */
    public int verify(Collection<Placement> records) {
        int pruned = 0;
        for (Placement placement : records) {
            LimitGroup group = settings.get().group(placement.group());
            // A caller's list can be outdated: the position may hold a newer record by now.
            if (group != null && placement.equals(placements.get(placement.pos()))
                    && probe.probe(placement.pos(), group) == BlockProbe.State.GONE) {
                placements.remove(placement.pos());
                pruned++;
            }
        }
        return pruned;
    }

    /** Verifies every group of the player's whole current team. */
    public int verifyTeam(UUID player) {
        Set<UUID> team = teams.members(player);
        int pruned = 0;
        for (LimitGroup group : settings.get().groups()) {
            pruned += verify(placements.of(group.id(), team));
        }
        return pruned;
    }

    /** Verifies the record at one position, if there is one. */
    public int verifyAt(BlockKey pos) {
        Placement placement = placements.get(pos);
        return placement == null ? 0 : verify(List.of(placement));
    }

    public int verifyAll() {
        return verify(placements.all());
    }

    private Usage usage(UUID player, Set<UUID> team, LimitGroup group, Set<BlockKey> ignored) {
        return new Usage(group, placements.count(group.id(), Set.of(player), ignored),
                placements.count(group.id(), team, ignored));
    }

    private static Verdict.Outcome outcome(Usage usage, int added) {
        if (exceeds(usage.player() + added, usage.group().perPlayer())) {
            return Verdict.Outcome.PLAYER_LIMIT;
        }
        return exceeds(usage.team() + added, usage.group().perTeam())
                ? Verdict.Outcome.TEAM_LIMIT : Verdict.Outcome.ALLOWED;
    }

    private static boolean exceeds(int count, int cap) {
        return cap != LimitGroup.UNLIMITED && count > cap;
    }

    // Empty unless every position is claimed by the same owner.
    private Optional<UUID> claimOwner(Set<BlockKey> positions) {
        List<Optional<UUID>> owners = positions.stream().map(claims::owner).distinct().toList();
        return owners.size() == 1 ? owners.getFirst() : Optional.empty();
    }
}
