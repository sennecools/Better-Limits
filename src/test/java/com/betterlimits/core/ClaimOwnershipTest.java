package com.betterlimits.core;

import com.betterlimits.config.Settings;
import com.betterlimits.core.Verdict.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClaimOwnershipTest {
    private static final UUID ANN = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);
    private static final UUID CAT = new UUID(0, 3);
    private static final UUID PARTY = new UUID(9, 1);
    private static final LimitGroup SURGE = capped(3, 5);
    private static final LimitGroup TEAM_ONLY = capped(-1, 5);

    private final Map<UUID, UUID> teamOf = new HashMap<>();
    private final Map<UUID, UUID> ownerOf = new HashMap<>();
    private final Map<BlockKey, UUID> claimed = new HashMap<>();
    private final Set<BlockKey> gone = new HashSet<>();
    private final Set<BlockKey> unloaded = new HashSet<>();
    private boolean claimsFail;
    private boolean teamsFail;
    private Settings settings = new Settings(true, List.of(SURGE));
    private final Placements placements = new Placements(List.of());
    private final LimitEngine engine = engine(new FakeClaims());

    private final class FakeTeams implements Teams {
        @Override
        public Set<UUID> members(UUID player) {
            UUID team = teamOf.getOrDefault(player, player);
            Set<UUID> members = teamOf.entrySet().stream().filter(entry -> entry.getValue().equals(team))
                    .map(Map.Entry::getKey).collect(Collectors.toSet());
            members.add(player);
            return members;
        }

        @Override
        public UUID teamId(UUID player) {
            if (teamsFail) {
                throw unavailable();
            }
            return teamOf.getOrDefault(player, player);
        }
    }

    private final class FakeClaims implements Claims {
        @Override
        public Optional<UUID> owner(BlockKey pos) {
            return claim(pos).map(Claim::ownerPlayer);
        }

        @Override
        public Optional<Claim> claim(BlockKey pos) {
            if (claimsFail) {
                throw unavailable();
            }
            return Optional.ofNullable(claimed.get(pos))
                    .map(team -> new Claim(team, ownerOf.getOrDefault(team, team)));
        }
    }

    @BeforeEach
    void annAndBobShareAParty() {
        ownerOf.put(PARTY, ANN);
        teamOf.put(ANN, PARTY);
        teamOf.put(BOB, PARTY);
        claim(PARTY, range(0, 20));
        claim(CAT, range(20, 20));
    }

    private LimitEngine engine(Claims claims) {
        return new LimitEngine(() -> settings, placements, new FakeTeams(), claims,
                (pos, group) -> unloaded.contains(pos) ? BlockProbe.State.UNLOADED
                        : gone.contains(pos) ? BlockProbe.State.GONE : BlockProbe.State.PRESENT);
    }

    private static Claims.Unavailable unavailable() {
        return new Claims.Unavailable("FTB is not ready");
    }

    private static LimitGroup capped(int perPlayer, int perTeam) {
        return new LimitGroup("surge", "Surge", Set.of("mod:surge"), perPlayer, perTeam);
    }

    private static BlockKey at(int x) {
        return new BlockKey("minecraft:overworld", x, 64, 0);
    }

    private static Set<BlockKey> range(int from, int count) {
        return IntStream.range(from, from + count).mapToObj(ClaimOwnershipTest::at).collect(Collectors.toSet());
    }

    private void claim(UUID team, Set<BlockKey> positions) {
        positions.forEach(pos -> claimed.put(pos, team));
    }

    private void transferClaims(UUID from, UUID to) {
        claimed.replaceAll((pos, team) -> team.equals(from) ? to : team);
    }

    private void allowForeignClaims() {
        settings = new Settings(false, false, List.of(SURGE));
    }

    private Verdict check(UUID player, LimitGroup group, Set<BlockKey> positions) {
        return engine.check(Placer.player(player, false), group, positions);
    }

    private void assertRefused(Outcome expected, Placer placer, Set<BlockKey> positions) {
        Verdict verdict = engine.check(placer, SURGE, positions);
        assertEquals(expected, verdict.outcome());
        assertNull(verdict.usage());
    }

    private UUID teamAt(int x) {
        return placements.get(at(x)).teamId();
    }

    @Test
    void oldLambdasGetDefaults() {
        Claims claims = pos -> Optional.of(ANN);
        Teams teams = Set::of;

        assertEquals(Optional.of(new Claims.Claim(ANN, ANN)), claims.claim(at(0)));
        assertTrue(claims.installed());
        assertFalse(Claims.NONE.installed());
        assertEquals(Optional.empty(), Claims.NONE.claim(at(0)));
        assertEquals(BOB, teams.teamId(BOB));
        assertNull(new Placement(at(0), "surge", ANN, 1).teamId());
        assertTrue(new Settings(true, List.of(SURGE)).requireOwnClaim());
    }

    @Test
    void everyMemberMayPlaceInTheTeamsClaim() {
        assertEquals(new Verdict(Outcome.ALLOWED, ANN, new Usage(SURGE, 0, 0)), check(ANN, SURGE, Set.of(at(0))));
        assertEquals(new Verdict(Outcome.ALLOWED, BOB, new Usage(SURGE, 0, 0)), check(BOB, SURGE, Set.of(at(0))));
    }

    @Test
    void unclaimedTargetIsRefusedEvenWithBypass() {
        for (boolean bypass : List.of(false, true)) {
            assertRefused(Outcome.CLAIM_REQUIRED, Placer.player(ANN, bypass), Set.of(at(99)));
        }
    }

    @Test
    void alliedAndOtherForeignClaimsAreRefusedEvenWithBypass() {
        for (boolean bypass : List.of(false, true)) {
            assertRefused(Outcome.CLAIM_REQUIRED, Placer.player(ANN, bypass), Set.of(at(20)));
            assertRefused(Outcome.CLAIM_REQUIRED, Placer.player(CAT, bypass), Set.of(at(0)));
        }
    }

    @Test
    void sameOwnerPlayerDoesNotMakeAnotherTeamsClaimOwn() {
        claim(ANN, Set.of(at(50)));

        assertRefused(Outcome.CLAIM_REQUIRED, Placer.player(ANN, false), Set.of(at(50)));
    }

    @Test
    void oneBadTargetRefusesTheWholeBatch() {
        for (boolean bypass : List.of(false, true)) {
            Placer ann = Placer.player(ANN, bypass);
            assertRefused(Outcome.CLAIM_REQUIRED, ann, Set.of(at(0), at(20)));
            assertRefused(Outcome.CLAIM_REQUIRED, ann, Set.of(at(0), at(99)));
        }
        assertTrue(check(ANN, SURGE, range(0, 3)).allowed());
    }

    @Test
    void bypassSkipsBothCapsInTheOwnClaim() {
        engine.record(ANN, SURGE, range(0, 5), 1);

        assertEquals(new Verdict(Outcome.ALLOWED, ANN, new Usage(SURGE, 5, 5)),
                engine.check(Placer.player(ANN, true), SURGE, Set.of(at(5))));
        assertEquals(new Usage(SURGE, 6, 6), engine.record(ANN, SURGE, Set.of(at(5)), 2));
        assertEquals(new Placement(at(5), "surge", ANN, 2, PARTY), placements.get(at(5)));
    }

    @Test
    void withoutFtbChunksPlayersPlaceAnywhereUnderBothCaps() {
        LimitEngine alone = engine(Claims.NONE);
        alone.record(ANN, SURGE, range(100, 3), 1);
        alone.record(BOB, SURGE, range(103, 1), 1);
        assertNull(teamAt(100));

        assertEquals(new Verdict(Outcome.PLAYER_LIMIT, ANN, new Usage(SURGE, 3, 4)),
                alone.check(Placer.player(ANN, false), SURGE, Set.of(at(110))));
        assertTrue(alone.check(Placer.player(BOB, false), SURGE, Set.of(at(110))).allowed());
        assertEquals(Outcome.TEAM_LIMIT,
                alone.check(Placer.player(BOB, false), SURGE, range(110, 2)).outcome());
        assertEquals(Outcome.NO_OWNER, alone.check(Placer.other(), SURGE, Set.of(at(110))).outcome());
    }

    @Test
    void teamCapSurvivesAKick() {
        engine.record(ANN, SURGE, range(0, 2), 1);
        engine.record(BOB, SURGE, range(2, 3), 2);
        Set<Placement> before = Set.copyOf(engine.list(ANN, SURGE, true));

        teamOf.remove(BOB);

        for (int pass = 0; pass < 2; pass++) {
            assertEquals(new Verdict(Outcome.TEAM_LIMIT, ANN, new Usage(SURGE, 2, 5)),
                    check(ANN, SURGE, Set.of(at(9))));
            assertEquals(before, Set.copyOf(engine.list(ANN, SURGE, true)));
            assertEquals(new Usage(SURGE, 3, 0), engine.usage(BOB, SURGE));
            assertEquals(3, engine.list(BOB, SURGE, false).size());
            assertEquals(List.of(), engine.list(BOB, SURGE, true));
            engine.resyncOwnership();
        }
    }

    @Test
    void invitingAndKickingThePlacerNeverChangesTheClaimTeamsCount() {
        allowForeignClaims();
        engine.record(CAT, SURGE, range(0, 2), 1);
        assertEquals(new Usage(SURGE, 0, 2), engine.usage(ANN, SURGE));
        assertEquals(new Usage(SURGE, 2, 0), engine.usage(CAT, SURGE));

        teamOf.put(CAT, PARTY);
        engine.resyncOwnership();
        assertEquals(new Usage(SURGE, 0, 2), engine.usage(ANN, SURGE));
        assertEquals(new Usage(SURGE, 2, 2), engine.usage(CAT, SURGE));

        teamOf.remove(CAT);
        engine.resyncOwnership();
        assertEquals(new Usage(SURGE, 0, 2), engine.usage(ANN, SURGE));
        assertEquals(new Usage(SURGE, 2, 0), engine.usage(CAT, SURGE));
    }

    @Test
    void joiningBringsClaimedBlocksAlongAndCanExceedTheCap() {
        engine.record(ANN, SURGE, range(0, 3), 1);
        engine.record(CAT, SURGE, range(20, 3), 2);

        teamOf.put(CAT, PARTY);
        transferClaims(CAT, PARTY);
        engine.resyncOwnership();

        assertEquals(new Placement(at(20), "surge", CAT, 2, PARTY), placements.get(at(20)));
        assertEquals(new Usage(SURGE, 3, 6), engine.usage(CAT, SURGE));
        assertEquals(new Verdict(Outcome.TEAM_LIMIT, BOB, new Usage(SURGE, 0, 6)),
                check(BOB, SURGE, Set.of(at(9))));
        assertEquals(6, placements.all().size());

        placements.remove(at(0));
        assertEquals(Outcome.TEAM_LIMIT, check(BOB, SURGE, Set.of(at(9))).outcome());
        placements.remove(at(1));
        assertEquals(Outcome.ALLOWED, check(BOB, SURGE, Set.of(at(9))).outcome());
    }

    @Test
    void personalCapFollowsThePlayerOutOfTheParty() {
        engine.record(BOB, SURGE, range(0, 3), 1);

        teamOf.remove(BOB);
        claim(BOB, Set.of(at(60)));
        engine.resyncOwnership();

        assertRefused(Outcome.CLAIM_REQUIRED, Placer.player(BOB, false), Set.of(at(9)));
        assertEquals(new Verdict(Outcome.PLAYER_LIMIT, BOB, new Usage(SURGE, 3, 0)),
                check(BOB, SURGE, Set.of(at(60))));
        assertTrue(check(ANN, SURGE, Set.of(at(9))).allowed());
    }

    @Test
    void disbandMovesTheCountToTheNewClaimHolder() {
        engine.record(ANN, SURGE, range(0, 2), 1);
        engine.record(BOB, SURGE, range(2, 3), 1);

        teamOf.clear();
        transferClaims(PARTY, ANN);
        engine.resyncOwnership();

        assertEquals(new Usage(SURGE, 2, 5), engine.usage(ANN, SURGE));
        assertEquals(new Usage(SURGE, 3, 0), engine.usage(BOB, SURGE));
        assertEquals(BOB, placements.get(at(2)).owner());
        assertEquals(Outcome.TEAM_LIMIT, check(ANN, SURGE, Set.of(at(9))).outcome());
    }

    @Test
    void resyncReachesUnloadedChunksWithoutPruning() {
        engine.record(ANN, SURGE, range(0, 2), 1);
        gone.addAll(range(0, 2));
        unloaded.addAll(range(0, 2));

        claim(CAT, range(0, 2));
        engine.resyncOwnership();

        assertEquals(CAT, teamAt(0));
        assertEquals(new Usage(SURGE, 0, 2), engine.usage(CAT, SURGE));
        assertEquals(new Usage(SURGE, 2, 0), engine.usage(ANN, SURGE));
    }

    @Test
    void resyncKeepsTheTeamOfABlockAwaitingUnclaimCleanup() {
        engine.record(BOB, SURGE, range(0, 2), 1);
        claimed.keySet().removeAll(range(0, 2));
        teamOf.remove(BOB);

        for (boolean requireOwnClaim : List.of(true, false)) {
            settings = new Settings(true, requireOwnClaim, List.of(SURGE));
            engine.resyncOwnership();

            assertEquals(PARTY, teamAt(0));
            assertEquals(new Usage(SURGE, 0, 2), engine.usage(ANN, SURGE));
        }
    }

    @Test
    void resyncPinsClaimedLegacyRecordsAndKeepsUnclaimedOnes() {
        placements.put(new Placement(at(0), "surge", BOB, 1));
        placements.put(new Placement(at(99), "surge", BOB, 2));
        assertEquals(new Usage(SURGE, 0, 2), engine.usage(ANN, SURGE));

        engine.resyncOwnership();
        assertEquals(new Placement(at(0), "surge", BOB, 1, PARTY), placements.get(at(0)));
        assertEquals(new Placement(at(99), "surge", BOB, 2), placements.get(at(99)));
        assertEquals(new Usage(SURGE, 0, 2), engine.usage(ANN, SURGE));

        teamOf.remove(BOB);
        assertEquals(new Usage(SURGE, 0, 1), engine.usage(ANN, SURGE));
        assertEquals(new Usage(SURGE, 2, 1), engine.usage(BOB, SURGE));
    }

    @Test
    void resyncWithoutChangesLeavesNothingToSave() {
        engine.record(ANN, SURGE, range(0, 2), 1);
        long revision = placements.revision();

        engine.resyncOwnership();

        assertEquals(revision, placements.revision());
    }

    @Test
    void ghostsOfAKickedMemberArePrunedBeforeDenying() {
        engine.record(BOB, SURGE, range(0, 3), 1);
        engine.record(ANN, SURGE, range(3, 2), 1);
        teamOf.remove(BOB);
        gone.add(at(0));

        assertEquals(new Verdict(Outcome.ALLOWED, ANN, new Usage(SURGE, 2, 4)), check(ANN, SURGE, Set.of(at(9))));
        assertNull(placements.get(at(0)));
    }

    @Test
    void verifyTeamCoversTheTeamsBlocksAndNotThoseOfAFormerMember() {
        engine.record(BOB, SURGE, range(0, 2), 1);
        teamOf.remove(BOB);
        gone.add(at(0));

        assertEquals(0, engine.verifyTeam(BOB));
        assertNotNull(placements.get(at(0)));
        assertEquals(1, engine.verifyTeam(ANN));
    }

    @Test
    void foreignPlacementCountsForTheClaimTeamWhenAllowed() {
        allowForeignClaims();
        engine.record(CAT, SURGE, range(20, 1), 1);
        engine.record(ANN, SURGE, range(0, 2), 1);
        engine.record(BOB, SURGE, range(2, 3), 1);

        assertEquals(new Verdict(Outcome.TEAM_LIMIT, CAT, new Usage(SURGE, 1, 5)),
                check(CAT, SURGE, Set.of(at(9))));
        assertEquals(new Verdict(Outcome.ALLOWED, CAT, new Usage(SURGE, 1, 1)),
                check(CAT, SURGE, Set.of(at(21))));
        assertEquals(Outcome.ALLOWED, check(CAT, SURGE, Set.of(at(99))).outcome());
    }

    @Test
    void batchAcrossClaimsIsCappedPerClaimTeam() {
        allowForeignClaims();
        engine.record(ANN, TEAM_ONLY, range(0, 4), 1);
        engine.record(CAT, TEAM_ONLY, range(20, 4), 1);
        Set<BlockKey> oneEach = Set.of(at(9), at(29));

        assertEquals(Outcome.ALLOWED, check(ANN, TEAM_ONLY, oneEach).outcome());
        assertEquals(Outcome.TEAM_LIMIT, check(ANN, TEAM_ONLY, Set.of(at(9), at(28), at(29))).outcome());

        engine.record(ANN, TEAM_ONLY, oneEach, 2);
        assertEquals(PARTY, teamAt(9));
        assertEquals(CAT, teamAt(29));
        assertEquals(5, engine.usage(ANN, TEAM_ONLY).team());
        assertEquals(5, engine.usage(CAT, TEAM_ONLY).team());
    }

    @Test
    void machinesCountForTheClaimTeamAndItsOwner() {
        settings = new Settings(false, List.of(SURGE));
        engine.record(BOB, SURGE, range(0, 3), 1);
        teamOf.remove(BOB);

        for (Placer placer : List.of(Placer.fake(), Placer.other())) {
            assertEquals(new Verdict(Outcome.ALLOWED, ANN, new Usage(SURGE, 0, 3)),
                    engine.check(placer, SURGE, range(8, 2)));
            assertEquals(Outcome.TEAM_LIMIT, engine.check(placer, SURGE, range(7, 3)).outcome());
        }
    }

    @Test
    void machinesNeedOneClaimTeamForEveryPosition() {
        settings = new Settings(false, List.of(SURGE));
        claim(ANN, Set.of(at(50)));

        for (Placer placer : List.of(Placer.fake(), Placer.other())) {
            assertRefused(Outcome.NO_OWNER, placer, Set.of(at(99)));
            assertRefused(Outcome.NO_OWNER, placer, Set.of(at(0), at(99)));
            assertRefused(Outcome.NO_OWNER, placer, Set.of(at(0), at(20)));
            assertRefused(Outcome.NO_OWNER, placer, Set.of(at(0), at(50)));
        }
    }

    @Test
    void machinesAreRefusedInAClaimWithoutAnAccountablePlayer() {
        settings = new Settings(false, List.of(SURGE));
        ownerOf.put(PARTY, null);

        for (Placer placer : List.of(Placer.fake(), Placer.other())) {
            assertRefused(Outcome.NO_OWNER, placer, Set.of(at(0)));
        }
        assertTrue(check(BOB, SURGE, Set.of(at(0))).allowed());
    }

    @Test
    void failedClaimLookupRefusesPlayersAndMachines() {
        settings = new Settings(false, List.of(SURGE));
        claimsFail = true;

        for (Placer placer : List.of(Placer.player(ANN, false), Placer.player(ANN, true),
                Placer.fake(), Placer.other())) {
            assertRefused(Outcome.CLAIM_UNAVAILABLE, placer, Set.of(at(0)));
        }

        claimsFail = false;
        assertTrue(check(ANN, SURGE, Set.of(at(0))).allowed());
    }

    @Test
    void failedTeamLookupRefusesPlayers() {
        teamsFail = true;

        for (boolean bypass : List.of(false, true)) {
            assertRefused(Outcome.CLAIM_UNAVAILABLE, Placer.player(ANN, bypass), Set.of(at(0)));
        }
    }

    @Test
    void resyncDuringAFailureKeepsRecordsUntilTheNextOne() {
        engine.record(ANN, SURGE, range(0, 2), 1);
        Set<Placement> before = Set.copyOf(placements.all());
        claim(CAT, range(0, 2));

        claimsFail = true;
        assertThrows(Claims.Unavailable.class, engine::resyncOwnership);
        assertEquals(before, Set.copyOf(placements.all()));

        claimsFail = false;
        engine.resyncOwnership();
        assertEquals(CAT, teamAt(0));
    }
}
