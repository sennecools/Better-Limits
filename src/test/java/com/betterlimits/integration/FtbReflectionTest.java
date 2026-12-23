package com.betterlimits.integration;

import com.betterlimits.core.BlockKey;
import com.betterlimits.core.Claims;
import com.betterlimits.core.Teams;
import net.minecraft.resources.ResourceKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FtbReflectionTest {
    private static final UUID PLAYER = new UUID(0, 1);
    private static final UUID MATE = new UUID(0, 2);
    private static final UUID STRANGER = new UUID(0, 3);
    private static final UUID TEAM_ID = new UUID(0, 4);
    private static final UUID NOBODY = new UUID(0, 0);
    private static final BlockKey POS = new BlockKey("minecraft:the_nether", -1, 64, 33);
    private static final FakePos CHUNK_POS = new FakePos("minecraft:the_nether", -1, 2);

    private static final Map<String, Class<?>> API = Map.of(
            FtbTeams.API, FakeTeams.class,
            FtbTeams.API + "$API", FakeTeamsApi.class,
            FtbTeams.MANAGER, FakeTeamManager.class,
            FtbTeams.TEAM, FakeTeam.class,
            FtbChunks.API, FakeChunks.class,
            FtbChunks.API + "$API", FakeChunksApi.class,
            FtbChunks.MANAGER, FakeChunkManager.class,
            FtbChunks.CHUNK, FakeChunk.class,
            FtbChunks.TEAM_DATA, FakeTeamData.class,
            FtbChunks.POS, FakePos.class);

    @BeforeEach
    void reset() {
        FakeTeams.instance = new FakeTeamsApi();
        FakeChunks.instance = new FakeChunksApi();
    }

    private static ClassLoader loader(Map<String, Class<?>> classes) {
        return new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                Class<?> type = classes.get(name);
                if (type == null) {
                    throw new ClassNotFoundException(name);
                }
                return type;
            }
        };
    }

    private static Teams teams() {
        return FtbTeams.load(loader(API), true);
    }

    private static Claims claims() {
        return FtbChunks.load(loader(API), true);
    }

    @Test
    void absentModsAreNotLookedUp() {
        assertSame(Teams.SOLO, FtbTeams.load(loader(API), false));
        assertSame(Claims.NONE, FtbChunks.load(loader(API), false));

        assertEquals(PLAYER, Teams.SOLO.teamId(PLAYER));
        assertFalse(Claims.NONE.installed());
        assertEquals(Optional.empty(), Claims.NONE.claim(POS));
    }

    @Test
    void installedWithoutApiIsUnavailable() {
        assertUnsupported(Map.of());
    }

    @Test
    void changedApiIsUnavailable() {
        Map<String, Class<?>> changed = new HashMap<>(API);
        changed.put(FtbTeams.TEAM, Object.class);

        assertUnsupported(changed);
    }

    private static void assertUnsupported(Map<String, Class<?>> classes) {
        Teams teams = FtbTeams.load(loader(classes), true);
        assertEquals(Set.of(PLAYER), teams.members(PLAYER));
        assertThrows(Claims.Unavailable.class, () -> teams.teamId(PLAYER));
        assertUnavailable(FtbChunks.load(loader(classes), true));
    }

    @Test
    void membersAreReadLiveAndIncludeThePlayer() {
        Teams teams = teams();
        assertEquals(Set.of(PLAYER), teams.members(PLAYER));

        FakeTeams.instance.manager.teams.put(PLAYER, new FakeTeam(PLAYER, Set.of(PLAYER, MATE)));
        assertEquals(Set.of(PLAYER, MATE), teams.members(PLAYER));

        FakeTeams.instance.manager.teams.put(PLAYER, new FakeTeam(MATE, Set.of(MATE)));
        assertEquals(Set.of(PLAYER, MATE), teams.members(PLAYER));
        assertEquals(Set.of(STRANGER), teams.members(STRANGER));
    }

    @Test
    void teamIdIsThatOfTheCurrentTeam() {
        Teams teams = teams();
        FakeTeams.instance.manager.teams.put(PLAYER, new FakeTeam(PLAYER, NOBODY, Set.of(PLAYER), true));
        assertEquals(PLAYER, teams.teamId(PLAYER));

        FakeTeams.instance.manager.teams.put(PLAYER, new FakeTeam(PLAYER, Set.of(PLAYER, MATE)));
        assertEquals(TEAM_ID, teams.teamId(PLAYER));
    }

    @Test
    void unavailableTeamsHaveNoTeamId() {
        Teams teams = teams();
        FakeTeams.instance.manager.teams.put(PLAYER, new FakeTeam(PLAYER, Set.of(PLAYER, MATE)));

        FakeTeams.instance.loaded = false;
        assertThrows(Claims.Unavailable.class, () -> teams.teamId(PLAYER));

        FakeTeams.instance.loaded = true;
        FakeTeams.instance.manager.fail = true;
        assertThrows(Claims.Unavailable.class, () -> teams.teamId(PLAYER));

        FakeTeams.instance.manager.fail = false;
        assertEquals(TEAM_ID, teams.teamId(PLAYER));

        FakeTeams.instance = null;
        assertThrows(Claims.Unavailable.class, () -> teams.teamId(PLAYER));
    }

    @Test
    void membersWithoutManagerOrWithAFailureAreSolo() {
        Teams teams = teams();
        FakeTeams.instance.manager.teams.put(PLAYER, new FakeTeam(PLAYER, Set.of(PLAYER, MATE)));

        FakeTeams.instance.loaded = false;
        assertEquals(Set.of(PLAYER), teams.members(PLAYER));

        FakeTeams.instance.loaded = true;
        FakeTeams.instance.manager.fail = true;
        assertEquals(Set.of(PLAYER), teams.members(PLAYER));
        assertEquals(Set.of(PLAYER), teams.members(PLAYER));

        FakeTeams.instance.manager.fail = false;
        assertEquals(Set.of(PLAYER, MATE), teams.members(PLAYER));

        FakeTeams.instance = null;
        assertEquals(Set.of(PLAYER), teams.members(PLAYER));
    }

    @Test
    void claimOwnerIsTheOwnerOfTheTeamOfThatChunk() {
        Claims claims = claims();
        assertEquals(Optional.empty(), claims.owner(POS));

        claim(MATE);
        assertEquals(Optional.of(MATE), claims.owner(POS));
        assertEquals(Optional.empty(), claims.owner(new BlockKey("minecraft:overworld", -1, 64, 33)));
        assertEquals(Optional.empty(), claims.owner(new BlockKey("minecraft:the_nether", 0, 64, 33)));
    }

    @Test
    void serverTeamHasNoAccountableOwner() {
        claim(NOBODY);
        assertEquals(Optional.empty(), claims().owner(POS));
    }

    @Test
    void playerWithoutPartyOwnsTheirClaim() {
        claim(new FakeTeam(PLAYER, NOBODY, Set.of(PLAYER), true));
        assertEquals(Optional.of(PLAYER), claims().owner(POS));
    }

    @Test
    void claimCarriesTheTeamAndItsOwner() {
        Claims claims = claims();
        assertTrue(claims.installed());
        assertEquals(Optional.empty(), claims.claim(POS));

        claim(MATE);
        assertEquals(Optional.of(new Claims.Claim(TEAM_ID, MATE)), claims.claim(POS));
        assertEquals(Optional.empty(), claims.claim(new BlockKey("minecraft:overworld", -1, 64, 33)));
        assertEquals(Optional.empty(), claims.claim(new BlockKey("minecraft:the_nether", 0, 64, 33)));
    }

    @Test
    void claimOfAPlayerWithoutPartyIsHeldByThatPlayer() {
        claim(new FakeTeam(PLAYER, NOBODY, Set.of(PLAYER), true));
        assertEquals(Optional.of(new Claims.Claim(PLAYER, PLAYER)), claims().claim(POS));
    }

    @Test
    void serverTeamClaimIsStillAClaim() {
        claim(NOBODY);
        assertEquals(Optional.of(TEAM_ID), claims().claim(POS).map(Claims.Claim::teamId));
    }

    @Test
    void ownAndForeignClaimsAreToldApartByTeam() {
        Teams teams = teams();
        FakeTeam party = new FakeTeam(MATE, Set.of(PLAYER, MATE));
        FakeTeams.instance.manager.teams.put(PLAYER, party);
        FakeTeams.instance.manager.teams.put(MATE, party);
        FakeTeams.instance.manager.teams.put(STRANGER, new FakeTeam(STRANGER, NOBODY, Set.of(STRANGER), true));
        claim(party);

        UUID claimant = claims().claim(POS).orElseThrow().teamId();
        assertEquals(claimant, teams.teamId(PLAYER));
        assertEquals(claimant, teams.teamId(MATE));
        assertNotEquals(claimant, teams.teamId(STRANGER));
    }

    @Test
    void unavailableClaimsAreNotReportedAsUnclaimed() {
        Claims claims = claims();
        claim(MATE);

        FakeChunks.instance.loaded = false;
        assertUnavailable(claims);

        FakeChunks.instance.loaded = true;
        FakeChunks.instance.manager.fail = true;
        assertUnavailable(claims);
        assertUnavailable(claims);

        FakeChunks.instance.manager.fail = false;
        assertEquals(Optional.of(new Claims.Claim(TEAM_ID, MATE)), claims.claim(POS));

        claim((FakeTeam) null);
        assertUnavailable(claims);

        FakeChunks.instance = null;
        assertUnavailable(claims);
    }

    private static void assertUnavailable(Claims claims) {
        assertTrue(claims.installed());
        assertThrows(Claims.Unavailable.class, () -> claims.claim(POS));
    }

    private static void claim(UUID owner) {
        claim(new FakeTeam(owner, Set.of(owner)));
    }

    private static void claim(FakeTeam team) {
        FakeChunks.instance.manager.chunks.put(CHUNK_POS, new FakeChunk(new FakeTeamData(team)));
    }

    public static final class FakeTeams {
        static FakeTeamsApi instance;

        public static FakeTeamsApi api() {
            return instance;
        }
    }

    public static final class FakeTeamsApi {
        final FakeTeamManager manager = new FakeTeamManager();
        boolean loaded = true;

        public boolean isManagerLoaded() {
            return loaded;
        }

        public FakeTeamManager getManager() {
            return manager;
        }
    }

    public static final class FakeTeamManager {
        final Map<UUID, FakeTeam> teams = new HashMap<>();
        boolean fail;

        public Optional<FakeTeam> getTeamForPlayerID(UUID player) {
            if (fail) {
                throw new IllegalStateException("boom");
            }
            return Optional.ofNullable(teams.get(player));
        }
    }

    public record FakeTeam(UUID id, UUID owner, Set<UUID> members, boolean isPlayerTeam) {
        FakeTeam(UUID owner, Set<UUID> members) {
            this(TEAM_ID, owner, members, false);
        }

        public UUID getId() {
            return id;
        }

        public UUID getOwner() {
            return owner;
        }

        public Set<UUID> getMembers() {
            return members;
        }
    }

    public static final class FakeChunks {
        static FakeChunksApi instance;

        public static FakeChunksApi api() {
            return instance;
        }
    }

    public static final class FakeChunksApi {
        final FakeChunkManager manager = new FakeChunkManager();
        boolean loaded = true;

        public boolean isManagerLoaded() {
            return loaded;
        }

        public FakeChunkManager getManager() {
            return manager;
        }
    }

    public static final class FakeChunkManager {
        final Map<FakePos, FakeChunk> chunks = new HashMap<>();
        boolean fail;

        public FakeChunk getChunk(FakePos pos) {
            if (fail) {
                throw new IllegalStateException("boom");
            }
            return chunks.get(pos);
        }
    }

    public record FakeChunk(FakeTeamData data) {
        public FakeTeamData getTeamData() {
            return data;
        }
    }

    public record FakeTeamData(FakeTeam team) {
        public FakeTeam getTeam() {
            return team;
        }
    }

    public record FakePos(String dimension, int x, int z) {
        public FakePos(ResourceKey<?> dimension, int x, int z) {
            this(dimension.location().toString(), x, z);
        }
    }
}
