package com.betterlimits.integration;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class FtbEventsTest {
    private static final UUID PLAYER = new UUID(0, 1);
    private static final UUID TEAM_ID = new UUID(0, 4);
    private static final UUID NOBODY = new UUID(0, 0);

    private static final Map<String, Class<?>> API = Map.of(
            FtbEvents.EVENT, FakeEvent.class,
            FtbEvents.TEAM_EVENTS, FakeTeamEvents.class,
            FtbEvents.CLAIM_EVENTS, FakeClaimEvents.class,
            FtbEvents.CLAIM_EVENTS + "$After", FakeAfter.class,
            FtbChunks.CHUNK, FakeChunk.class,
            FtbChunks.POS, FakePos.class,
            FtbChunks.TEAM_DATA, FakeTeamData.class,
            FtbTeams.TEAM, FakeTeam.class);

    private final List<Unclaim> unclaims = new ArrayList<>();
    private int changes;

    @BeforeEach
    void reset() {
        for (FakeEvent event : List.of(FakeTeamEvents.PLAYER_CHANGED, FakeTeamEvents.OWNERSHIP_TRANSFERRED,
                FakeClaimEvents.AFTER_CLAIM, FakeClaimEvents.AFTER_UNCLAIM)) {
            event.listeners.clear();
        }
    }

    private void register(Map<String, Class<?>> classes, boolean teams, boolean chunks) {
        ClassLoader loader = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                Class<?> type = classes.get(name);
                if (type == null) {
                    throw new ClassNotFoundException(name);
                }
                return type;
            }
        };
        FtbEvents.register(loader, teams, chunks, () -> changes++,
                (dimension, x, z, team, owner) -> unclaims.add(new Unclaim(dimension, x, z, team, owner)));
    }

    private static void assertListeners(int teams, int chunks) {
        assertEquals(teams, FakeTeamEvents.PLAYER_CHANGED.listeners.size());
        assertEquals(teams, FakeTeamEvents.OWNERSHIP_TRANSFERRED.listeners.size());
        assertEquals(chunks, FakeClaimEvents.AFTER_CLAIM.listeners.size());
        assertEquals(chunks, FakeClaimEvents.AFTER_UNCLAIM.listeners.size());
    }

    @Test
    void onlyInstalledModsAreSubscribedTo() {
        register(API, false, false);
        assertListeners(0, 0);

        register(API, true, false);
        assertListeners(1, 0);

        register(API, false, true);
        assertListeners(1, 1);
    }

    @Test
    void anUnsupportedModDoesNotAffectTheOther() {
        Map<String, Class<?>> changed = new HashMap<>(API);
        changed.put(FtbEvents.TEAM_EVENTS, Object.class);

        register(changed, true, true);

        assertListeners(0, 1);
    }

    @Test
    void aPartlyUnsupportedModIsNotSubscribedToAtAll() {
        for (String type : List.of(FtbChunks.POS, FtbTeams.TEAM, FtbEvents.CLAIM_EVENTS + "$After")) {
            Map<String, Class<?>> changed = new HashMap<>(API);
            changed.put(type, Object.class);

            register(changed, false, true);

            assertListeners(0, 0);
        }
    }

    @Test
    void partyAndOwnershipChangesRequestReconciliation() {
        register(API, true, true);

        FakeTeamEvents.PLAYER_CHANGED.post();
        assertEquals(1, changes);

        FakeTeamEvents.OWNERSHIP_TRANSFERRED.post();
        assertEquals(2, changes);
        assertEquals(List.of(), unclaims);
    }

    @Test
    void claimRequestsReconciliation() {
        register(API, true, true);

        FakeClaimEvents.AFTER_CLAIM.post(chunk(new FakeTeam(TEAM_ID, PLAYER, false)));

        assertEquals(1, changes);
        assertEquals(List.of(), unclaims);
    }

    @Test
    void unclaimReportsTheOwnerOfTheParty() {
        register(API, true, true);

        FakeClaimEvents.AFTER_UNCLAIM.post(chunk(new FakeTeam(TEAM_ID, PLAYER, false)));

        assertEquals(List.of(new Unclaim("minecraft:the_nether", -1, 2, TEAM_ID, PLAYER)), unclaims);
        assertEquals(0, changes);
    }

    @Test
    void unclaimOfAPlayerWithoutPartyReportsThatPlayer() {
        register(API, true, true);

        FakeClaimEvents.AFTER_UNCLAIM.post(chunk(new FakeTeam(PLAYER, NOBODY, true)));

        assertEquals(List.of(new Unclaim("minecraft:the_nether", -1, 2, PLAYER, PLAYER)), unclaims);
    }

    @Test
    void unclaimOfAServerTeamHasNoOwner() {
        register(API, true, true);

        FakeClaimEvents.AFTER_UNCLAIM.post(chunk(new FakeTeam(TEAM_ID, NOBODY, false)));

        assertEquals(List.of(new Unclaim("minecraft:the_nether", -1, 2, TEAM_ID, null)), unclaims);
    }

    @Test
    void aFailureDoesNotReachFtbChunks() {
        register(API, true, true);

        assertDoesNotThrow(() -> FakeClaimEvents.AFTER_UNCLAIM.post(chunk(null)));
        assertEquals(List.of(), unclaims);

        FakeClaimEvents.AFTER_UNCLAIM.post(chunk(new FakeTeam(TEAM_ID, PLAYER, false)));
        assertEquals(1, unclaims.size());
    }

    @Test
    void claimListenersHaveAnIdentity() {
        register(API, true, true);
        Object claim = FakeClaimEvents.AFTER_CLAIM.listeners.getFirst();
        Object unclaim = FakeClaimEvents.AFTER_UNCLAIM.listeners.getFirst();

        assertEquals(claim, claim);
        assertEquals(claim.hashCode(), claim.hashCode());
        assertNotEquals(claim, unclaim);
        assertEquals("Better-Limits claim listener", claim.toString());
    }

    private static FakeChunk chunk(FakeTeam team) {
        ResourceKey<Level> nether = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.withDefaultNamespace("the_nether"));
        return new FakeChunk(new FakePos(nether, -1, 2), new FakeTeamData(team));
    }

    private record Unclaim(String dimension, int x, int z, UUID team, UUID owner) {
    }

    public static final class FakeEvent {
        final List<Object> listeners = new ArrayList<>();

        public void register(Object listener) {
            listeners.add(listener);
        }

        @SuppressWarnings("unchecked")
        void post() {
            listeners.forEach(listener -> ((Consumer<Object>) listener).accept(new Object()));
        }

        void post(FakeChunk chunk) {
            listeners.forEach(listener -> ((FakeAfter) listener).after(null, chunk));
        }
    }

    public static final class FakeTeamEvents {
        public static final FakeEvent PLAYER_CHANGED = new FakeEvent();
        public static final FakeEvent OWNERSHIP_TRANSFERRED = new FakeEvent();
    }

    public static final class FakeClaimEvents {
        public static final FakeEvent AFTER_CLAIM = new FakeEvent();
        public static final FakeEvent AFTER_UNCLAIM = new FakeEvent();
    }

    public interface FakeAfter {
        void after(CommandSourceStack source, FakeChunk chunk);
    }

    public record FakeChunk(FakePos pos, FakeTeamData data) {
        public FakePos getPos() {
            return pos;
        }

        public FakeTeamData getTeamData() {
            return data;
        }
    }

    public record FakePos(ResourceKey<Level> dimension, int x, int z) {
    }

    public record FakeTeamData(FakeTeam team) {
        public FakeTeam getTeam() {
            return team;
        }
    }

    public record FakeTeam(UUID id, UUID owner, boolean isPlayerTeam) {
        public UUID getId() {
            return id;
        }

        public UUID getOwner() {
            return owner;
        }
    }
}
