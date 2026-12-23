package com.betterlimits.core;

import com.betterlimits.config.Settings;
import com.betterlimits.core.Verdict.Outcome;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class LimitEngineTest {
    private static final UUID ANN = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);
    private static final UUID CAT = new UUID(0, 3);
    private static final LimitGroup SURGE = new LimitGroup("surge", "Surge", Set.of("mod:surge"), 3, 5);

    private final Set<UUID> team = new HashSet<>();
    private final Map<BlockKey, UUID> claimed = new HashMap<>();
    private final Set<BlockKey> gone = new HashSet<>();
    private final Set<BlockKey> unloaded = new HashSet<>();
    private final Placements placements = new Placements(List.of());
    private Settings settings = new Settings(true, false, List.of(SURGE));
    private final LimitEngine engine = new LimitEngine(() -> settings, placements,
            player -> team.contains(player) ? Set.copyOf(team) : Set.of(player),
            pos -> Optional.ofNullable(claimed.get(pos)),
            (pos, group) -> unloaded.contains(pos) ? BlockProbe.State.UNLOADED
                    : gone.contains(pos) ? BlockProbe.State.GONE : BlockProbe.State.PRESENT);

    private static BlockKey at(int x) {
        return new BlockKey("minecraft:overworld", x, 64, 0);
    }

    private static Set<BlockKey> range(int from, int count) {
        return IntStream.range(from, from + count).mapToObj(LimitEngineTest::at).collect(Collectors.toSet());
    }

    private static LimitGroup capped(int perPlayer, int perTeam) {
        return new LimitGroup("surge", "Surge", Set.of("mod:surge"), perPlayer, perTeam);
    }

    private Outcome place(UUID player, LimitGroup group, Set<BlockKey> positions) {
        Verdict verdict = engine.check(Placer.player(player, false), group, positions);
        if (verdict.allowed()) {
            engine.record(verdict.owner(), group, positions, 1);
        }
        return verdict.outcome();
    }

    @Test
    void playerCapAllowsUpToTheCap() {
        for (int x = 0; x < 3; x++) {
            assertEquals(Outcome.ALLOWED, place(ANN, SURGE, Set.of(at(x))));
        }

        assertEquals(new Verdict(Outcome.PLAYER_LIMIT, ANN, new Usage(SURGE, 3, 3)),
                engine.check(Placer.player(ANN, false), SURGE, Set.of(at(3))));
        assertEquals(Outcome.ALLOWED, place(BOB, SURGE, Set.of(at(3))));
    }

    @Test
    void teamCapCountsEveryMember() {
        team.addAll(Set.of(ANN, BOB));
        engine.record(ANN, SURGE, range(0, 3), 1);
        engine.record(BOB, SURGE, range(3, 2), 1);

        Verdict verdict = engine.check(Placer.player(BOB, false), SURGE, Set.of(at(9)));
        assertEquals(new Verdict(Outcome.TEAM_LIMIT, BOB, new Usage(SURGE, 2, 5)), verdict);
        assertEquals(Outcome.PLAYER_LIMIT,
                engine.check(Placer.player(ANN, false), SURGE, Set.of(at(9))).outcome());
    }

    @Test
    void unlimitedCapsNeverDeny() {
        assertEquals(Outcome.ALLOWED, place(ANN, capped(-1, -1), range(0, 500)));
        assertEquals(Outcome.ALLOWED, place(ANN, capped(-1, 501), Set.of(at(500))));
        assertEquals(Outcome.TEAM_LIMIT, place(ANN, capped(-1, 501), Set.of(at(501))));
        assertEquals(Outcome.PLAYER_LIMIT, place(ANN, capped(501, -1), Set.of(at(501))));
    }

    @Test
    void zeroForbids() {
        assertEquals(Outcome.PLAYER_LIMIT, place(ANN, capped(0, -1), Set.of(at(0))));
        assertEquals(Outcome.TEAM_LIMIT, place(ANN, capped(-1, 0), Set.of(at(0))));
    }

    @Test
    void multiPlacementIsAllOrNothing() {
        assertEquals(Outcome.ALLOWED, place(ANN, SURGE, range(0, 2)));
        assertEquals(Outcome.PLAYER_LIMIT, place(ANN, SURGE, range(2, 2)));
        assertEquals(new Usage(SURGE, 2, 2), engine.usage(ANN, SURGE));
        assertEquals(Outcome.ALLOWED, place(ANN, SURGE, Set.of(at(2))));
    }

    @Test
    void teamTotalFollowsCurrentMembers() {
        team.addAll(Set.of(ANN, BOB));
        engine.record(ANN, SURGE, range(0, 2), 1);
        engine.record(BOB, SURGE, range(2, 1), 2);
        assertEquals(new Usage(SURGE, 2, 3), engine.usage(ANN, SURGE));
        assertEquals(3, engine.list(BOB, SURGE, true).size());
        assertEquals(1, engine.list(BOB, SURGE, false).size());

        team.remove(BOB);
        assertEquals(new Usage(SURGE, 2, 2), engine.usage(ANN, SURGE));
        assertEquals(new Usage(SURGE, 1, 1), engine.usage(BOB, SURGE));
    }

    @Test
    void leavingToPlaceAndRejoiningGainsNothing() {
        team.addAll(Set.of(ANN, BOB));
        engine.record(ANN, SURGE, range(0, 3), 1);
        engine.record(BOB, SURGE, range(3, 2), 1);

        team.remove(BOB);
        assertEquals(Outcome.ALLOWED, place(BOB, SURGE, Set.of(at(5))));
        assertEquals(Outcome.PLAYER_LIMIT, place(BOB, SURGE, Set.of(at(6))));

        team.add(BOB);
        assertEquals(new Usage(SURGE, 3, 6), engine.usage(BOB, SURGE));
        team.add(CAT);
        assertEquals(Outcome.TEAM_LIMIT, place(CAT, SURGE, Set.of(at(7))));
    }

    @Test
    void fakePlayersAreBlockedByDefaultEvenInAClaim() {
        claimed.put(at(0), ANN);

        assertEquals(new Verdict(Outcome.FAKE_PLAYER, null, null),
                engine.check(Placer.fake(), SURGE, Set.of(at(0))));
    }

    @Test
    void machinesCountForTheClaimOwner() {
        settings = new Settings(false, false, List.of(SURGE));
        team.addAll(Set.of(ANN, BOB));
        range(0, 20).forEach(pos -> claimed.put(pos, ANN));

        for (Placer placer : List.of(Placer.fake(), Placer.other())) {
            placements.all().forEach(placement -> placements.remove(placement.pos()));
            engine.record(ANN, SURGE, range(0, 2), 1);
            assertEquals(new Verdict(Outcome.ALLOWED, ANN, new Usage(SURGE, 2, 2)),
                    engine.check(placer, SURGE, Set.of(at(9))));

            engine.record(BOB, SURGE, range(2, 3), 1);
            assertEquals(Outcome.TEAM_LIMIT, engine.check(placer, SURGE, Set.of(at(9))).outcome());

            engine.record(ANN, SURGE, Set.of(at(5)), 1);
            assertEquals(Outcome.PLAYER_LIMIT, engine.check(placer, SURGE, Set.of(at(9))).outcome());
        }
    }

    @Test
    void otherIsNotBlockedAsAFakePlayer() {
        claimed.put(at(0), ANN);

        assertEquals(Outcome.ALLOWED, engine.check(Placer.other(), SURGE, Set.of(at(0))).outcome());
    }

    @Test
    void machinesNeedOneClaimOwnerForEveryPosition() {
        settings = new Settings(false, false, List.of(SURGE));
        claimed.put(at(0), ANN);
        claimed.put(at(1), BOB);
        Verdict denied = new Verdict(Outcome.NO_OWNER, null, null);

        for (Placer placer : List.of(Placer.fake(), Placer.other())) {
            assertEquals(denied, engine.check(placer, SURGE, Set.of(at(7))));
            assertEquals(denied, engine.check(placer, SURGE, Set.of(at(0), at(7))));
            assertEquals(denied, engine.check(placer, SURGE, Set.of(at(0), at(1))));
        }
    }

    @Test
    void bypassIsAllowedAndStillRecorded() {
        engine.record(ANN, SURGE, range(0, 3), 1);

        Verdict verdict = engine.check(Placer.player(ANN, true), SURGE, Set.of(at(3)));
        assertEquals(new Verdict(Outcome.ALLOWED, ANN, new Usage(SURGE, 3, 3)), verdict);
        assertEquals(new Usage(SURGE, 4, 4), engine.record(ANN, SURGE, Set.of(at(3)), 5));
        assertEquals(new Placement(at(3), "surge", ANN, 5), placements.get(at(3)));
    }

    @Test
    void ghostsArePrunedOnlyBeforeDenying() {
        engine.record(ANN, SURGE, range(0, 2), 1);
        gone.add(at(0));
        assertEquals(Outcome.ALLOWED, place(ANN, SURGE, Set.of(at(2))));
        assertNotNull(placements.get(at(0)));

        Verdict verdict = engine.check(Placer.player(ANN, false), SURGE, Set.of(at(3)));
        assertEquals(new Verdict(Outcome.ALLOWED, ANN, new Usage(SURGE, 2, 2)), verdict);
        assertNull(placements.get(at(0)));
    }

    @Test
    void ghostsOfTeammatesArePrunedBeforeDenying() {
        team.addAll(Set.of(ANN, BOB));
        engine.record(ANN, SURGE, range(0, 3), 1);
        engine.record(BOB, SURGE, range(3, 2), 1);
        gone.add(at(0));

        assertEquals(Outcome.ALLOWED, place(BOB, SURGE, Set.of(at(9))));
        assertNull(placements.get(at(0)));
    }

    @Test
    void unloadedRecordsCountAndStay() {
        engine.record(ANN, SURGE, range(0, 3), 1);
        gone.addAll(range(0, 3));
        unloaded.addAll(range(0, 3));

        assertEquals(Outcome.PLAYER_LIMIT, place(ANN, SURGE, Set.of(at(3))));
        assertEquals(0, engine.verifyAll());
        assertEquals(3, placements.all().size());
    }

    @Test
    void recordsOfAnUnconfiguredGroupStay() {
        engine.record(ANN, SURGE, range(0, 2), 1);
        gone.addAll(range(0, 2));
        settings = new Settings(true, false, List.of());

        assertEquals(0, engine.verifyAll());
        assertEquals(0, engine.verifyTeam(ANN));
        assertEquals(0, engine.verifyAt(at(0)));
        assertEquals(2, placements.all().size());
    }

    @Test
    void targetPositionsAreNotCounted() {
        engine.record(ANN, SURGE, range(0, 3), 1);

        Verdict verdict = engine.check(Placer.player(ANN, false), SURGE, Set.of(at(0)));
        assertEquals(new Verdict(Outcome.ALLOWED, ANN, new Usage(SURGE, 2, 2)), verdict);
        assertEquals(new Usage(SURGE, 3, 3), engine.record(ANN, SURGE, Set.of(at(0)), 2));
    }

    @Test
    void verifyScopes() {
        team.addAll(Set.of(ANN, BOB));
        engine.record(ANN, SURGE, range(0, 2), 1);
        engine.record(BOB, SURGE, range(2, 2), 1);
        engine.record(CAT, SURGE, range(4, 2), 1);
        gone.addAll(Set.of(at(0), at(1), at(2), at(4)));

        assertEquals(0, engine.verifyAt(at(3)));
        assertEquals(0, engine.verifyAt(at(99)));
        assertEquals(1, engine.verifyAt(at(0)));
        assertEquals(2, engine.verifyTeam(BOB));
        assertNotNull(placements.get(at(4)));
        assertEquals(1, engine.verifyAll());
        assertEquals(2, placements.all().size());
    }

    @Test
    void verifyLeavesARecordNewerThanTheList() {
        engine.record(ANN, SURGE, Set.of(at(0)), 1);
        List<Placement> outdated = engine.list(ANN, SURGE, false);
        engine.record(BOB, SURGE, Set.of(at(0)), 2);
        gone.add(at(0));

        assertEquals(0, engine.verify(outdated));
        assertEquals(BOB, placements.get(at(0)).owner());
    }
}
