package com.betterlimits.core;

import com.betterlimits.config.Settings;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** Every limit decision, free of Minecraft types. */
public final class LimitEngine {
    /** Whom a team cap counts: blocks recorded for the team, and blocks without a team by its members. */
    private record Team(UUID id, Set<UUID> members) {
        /** A null id counts by membership alone. */
        boolean counts(Placement placement) {
            return id == null || placement.teamId() == null
                    ? members.contains(placement.owner()) : id.equals(placement.teamId());
        }
    }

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

    /** Whether all of these positions may be placed together. The returned usage does not include the new blocks. */
    public Verdict check(Placer placer, LimitGroup group, Set<BlockKey> positions) {
        if (placer.kind() == Placer.Kind.FAKE && settings.get().blockFakePlayers()) {
            return new Verdict(Verdict.Outcome.FAKE_PLAYER, null, null);
        }
        try {
            return placer.kind() == Placer.Kind.PLAYER
                    ? checkPlayer(placer, group, positions) : checkMachine(group, positions);
        } catch (Claims.Unavailable unavailable) {
            return new Verdict(Verdict.Outcome.CLAIM_UNAVAILABLE, placer.id(), null);
        }
    }

    /** Records placed blocks for the teams claiming them and returns the owner's usage including them. */
    public Usage record(UUID owner, LimitGroup group, Set<BlockKey> positions, long now) {
        for (BlockKey pos : positions) {
            placements.put(new Placement(pos, group.id(), owner, now, claimingTeam(pos)));
        }
        return usage(owner, group);
    }

    public Usage usage(UUID player, LimitGroup group) {
        return usage(player, shownTeam(player), group, Set.of());
    }

    /** Placements of the player, or everything that counts for their current team, oldest first. */
    public List<Placement> list(UUID player, LimitGroup group, boolean team) {
        return team ? records(shownTeam(player), group).sorted(Comparator.comparingLong(Placement::placedAt)).toList()
                : placements.of(group.id(), Set.of(player));
    }

    /** Moves every record to the team claiming its position now; throws {@link Claims.Unavailable} changing nothing. */
    public void resyncOwnership() {
        if (!claims.installed()) {
            return;
        }
        List<Placement> moved = new ArrayList<>();
        for (Placement placement : placements.all()) {
            // An unclaimed block is waiting for cleanup, which needs its last team.
            UUID team = claims.claim(placement.pos()).map(Claims.Claim::teamId).orElse(placement.teamId());
            if (!Objects.equals(team, placement.teamId())) {
                moved.add(new Placement(placement.pos(), placement.group(), placement.owner(),
                        placement.placedAt(), team));
            }
        }
        moved.forEach(placements::put);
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
        Team team = shownTeam(player);
        int pruned = 0;
        for (LimitGroup group : settings.get().groups()) {
            pruned += verify(records(team, group).toList());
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

    private Verdict checkPlayer(Placer placer, LimitGroup group, Set<BlockKey> positions) {
        Team own = team(placer.id());
        boolean ownClaimOnly = claims.installed() && settings.get().requireOwnClaim();
        Map<Team, Integer> targets = new LinkedHashMap<>();
        for (BlockKey pos : positions) {
            Optional<Claims.Claim> claim = claims.claim(pos);
            boolean ownClaim = claim.isPresent() && claim.get().teamId().equals(own.id());
            if (ownClaimOnly && !ownClaim) {
                return new Verdict(Verdict.Outcome.CLAIM_REQUIRED, placer.id(), null);
            }
            targets.merge(ownClaim || claim.isEmpty() ? own : team(claim.get()), 1, Integer::sum);
        }
        return checkCaps(placer.id(), placer.bypass(), group, positions, targets);
    }

    /** Machines count for the owner of the one team that has to claim every position. */
    private Verdict checkMachine(LimitGroup group, Set<BlockKey> positions) {
        List<Optional<Claims.Claim>> found = positions.stream().map(claims::claim).distinct().toList();
        Claims.Claim claim = found.size() == 1 ? found.getFirst().orElse(null) : null;
        if (claim == null || claim.ownerPlayer() == null) {
            return new Verdict(Verdict.Outcome.NO_OWNER, null, null);
        }
        return checkCaps(claim.ownerPlayer(), false, group, positions, Map.of(team(claim), positions.size()));
    }

    /** Checks the owner's cap and that of every target team, pruning ghost records before one denies. */
    private Verdict checkCaps(UUID owner, boolean bypass, LimitGroup group, Set<BlockKey> positions,
                              Map<Team, Integer> targets) {
        Usage usage = null;
        for (Map.Entry<Team, Integer> target : targets.entrySet()) {
            Team team = target.getKey();
            usage = usage(owner, team, group, positions);
            if (bypass) {
                continue;
            }
            Verdict.Outcome outcome = outcome(usage, positions.size(), target.getValue());
            if (outcome != Verdict.Outcome.ALLOWED && verifyCounted(owner, team, group) > 0) {
                usage = usage(owner, team, group, positions);
                outcome = outcome(usage, positions.size(), target.getValue());
            }
            if (outcome != Verdict.Outcome.ALLOWED) {
                return new Verdict(outcome, owner, usage);
            }
        }
        return new Verdict(Verdict.Outcome.ALLOWED, owner, usage);
    }

    /** The player's own records are verified too: they can stand in the claim of another team. */
    private int verifyCounted(UUID player, Team team, LimitGroup group) {
        return verify(placements.of(group.id(), Set.of(player))) + verify(records(team, group).toList());
    }

    private Usage usage(UUID player, Team team, LimitGroup group, Set<BlockKey> ignored) {
        return new Usage(group, placements.count(group.id(), Set.of(player), ignored),
                (int) records(team, group).filter(placement -> !ignored.contains(placement.pos())).count());
    }

    private Stream<Placement> records(Team team, LimitGroup group) {
        return placements.all().stream()
                .filter(placement -> placement.group().equals(group.id()) && team.counts(placement));
    }

    private Team team(UUID player) {
        return new Team(claims.installed() ? teams.teamId(player) : null, teams.members(player));
    }

    private Team team(Claims.Claim claim) {
        return new Team(claim.teamId(),
                claim.ownerPlayer() == null ? Set.of() : teams.members(claim.ownerPlayer()));
    }

    /** Like {@code team(player)}, but never throws: counts by membership while the team is unavailable. */
    private Team shownTeam(UUID player) {
        try {
            return team(player);
        } catch (Claims.Unavailable unavailable) {
            return new Team(null, teams.members(player));
        }
    }

    /** Null when unclaimed, or when claims are unavailable: the block already stands, and the next resync finds it. */
    private UUID claimingTeam(BlockKey pos) {
        try {
            return claims.claim(pos).map(Claims.Claim::teamId).orElse(null);
        } catch (Claims.Unavailable unavailable) {
            return null;
        }
    }

    private static Verdict.Outcome outcome(Usage usage, int added, int addedToTeam) {
        if (exceeds(usage.player() + added, usage.group().perPlayer())) {
            return Verdict.Outcome.PLAYER_LIMIT;
        }
        return exceeds(usage.team() + addedToTeam, usage.group().perTeam())
                ? Verdict.Outcome.TEAM_LIMIT : Verdict.Outcome.ALLOWED;
    }

    private static boolean exceeds(int count, int cap) {
        return cap != LimitGroup.UNLIMITED && count > cap;
    }
}
