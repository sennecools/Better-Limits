package com.betterlimits.mc;

import com.betterlimits.config.ConfigStore;
import com.betterlimits.core.Teams;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackedBlockTest {
    private static final RegistryAccess REGISTRIES =
            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    private static final DataComponentType<Packed> PACKED = type(Packed.CODEC);
    private static final DataComponentType<CompoundTag> RAW = type(CompoundTag.CODEC);
    private static final UUID CLAIMANT = new UUID(0, 1);
    private static final BlockPos POS = new BlockPos(8, 100, 8);
    private static final String CONFIG = """
            {"blockFakePlayers": true, "limits": {
                "cakes": {"name": "Cakes", "blocks": ["minecraft:cake"], "perPlayer": 1, "perTeam": 1}}}
            """;

    @TempDir
    static Path serverDir;
    private static GameTestServer server;
    private static ServerLevel level;

    @TempDir
    Path configDir;
    private FakePlayer player;

    @BeforeAll
    static void startServer() throws Exception {
        var types = (MappedRegistry<DataComponentType<?>>) BuiltInRegistries.DATA_COMPONENT_TYPE;
        types.unfreeze();
        Registry.register(types, "mekanism:block_data", PACKED);
        types.freeze();
        var access = LevelStorageSource.createDefault(serverDir.resolve("saves")).createAccess("world");
        // The server refuses to start without a test function; this one never runs because the server never ticks.
        TestFunction unused = new TestFunction("batch", "unused", "minecraft:unused", 1, 0L, true, helper -> { });
        server = GameTestServer.create(Thread.currentThread(), access, ServerPacksSource.createPackRepository(access),
                List.of(unused), BlockPos.ZERO);
        server.initServer();
        level = server.overworld();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            ServerLifecycleHooks.handleServerStopping(server);
            server.stopServer();
            ServerLifecycleHooks.handleServerStopped(server);
        }
        server = null;
        level = null;
    }

    @BeforeEach
    void setUp() throws Exception {
        Path file = Files.writeString(configDir.resolve("betterlimits.json"), CONFIG);
        ConfigStore config = new ConfigStore(file);
        config.reload();
        Controller controller = new Controller(server, config, Teams.SOLO, pos -> Optional.of(CLAIMANT));
        PlacementGuard.activate(new PlacementGuard(controller, new Feedback()));
        player = FakePlayerFactory.getMinecraft(level);
        player.getFoodData().setFoodLevel(1);
    }

    @AfterEach
    void clearBlock() {
        PlacementGuard.activate(null);
        level.getChunkAt(POS).setBlockState(POS, Blocks.AIR.defaultBlockState(), false);
        player.setShiftKeyDown(false);
    }

    @Test
    void aDirectUseOnlyUnpacksAnAdmittedBlock() {
        place(Blocks.CHEST);
        level.getBlockEntity(POS).setComponents(DataComponentMap.builder()
                .set(PACKED, new Packed(Blocks.CAKE.defaultBlockState(), Optional.empty())).build());

        assertEquals(InteractionResult.CONSUME, use());
        player.setShiftKeyDown(true);
        assertEquals(InteractionResult.FAIL, use());
    }

    @Test
    void aDirectUsePlacesInTheNameOfItsPlayer() {
        place(Blocks.CANDLE_CAKE);

        use();

        assertEquals(Blocks.CANDLE_CAKE.defaultBlockState(), level.getBlockState(POS));
    }

    @Test
    void aBoxWithoutTheComponentHoldsNothing() {
        assertEquals(Optional.empty(), PackedBlock.read(DataComponentMap.EMPTY, PACKED, REGISTRIES));
    }

    @Test
    void thePackedStateKeepsItsProperties() {
        BlockState log = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        CompoundTag blockEntity = new CompoundTag();
        blockEntity.putString("id", "minecraft:chest");

        assertEquals(log, read(PACKED, new Packed(log, Optional.of(blockEntity))).getOrThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{state: 1}", "{state: {}}", "{state: {Name: \"betterlimits:missing\"}}"})
    void anUnreadableStateIsAnError(String packed) throws Exception {
        assertTrue(read(RAW, TagParser.parseTag(packed)).isError());
    }

    @ParameterizedTest
    @ValueSource(strings = {"betterlimits$attributeUseOn", "betterlimits$attributeUse"})
    void theGameModeMixinIsApplied(String handler) {
        assertTrue(hasHandler(ServerPlayerGameMode.class, handler));
    }

    @Test
    void theBlockStateMixinIsApplied() {
        assertTrue(hasHandler(BlockBehaviour.BlockStateBase.class, "betterlimits$guardUnpacking"));
    }

    private static boolean hasHandler(Class<?> target, String handler) {
        return Arrays.stream(target.getDeclaredMethods()).anyMatch(method -> method.getName().endsWith(handler));
    }

    private static void place(Block block) {
        level.getChunkAt(POS).setBlockState(POS, block.defaultBlockState(), false);
    }

    /** Uses the block the way a spell does, without a game mode around it. */
    private InteractionResult use() {
        return level.getBlockState(POS).useWithoutItem(level, player,
                new BlockHitResult(POS.getCenter(), Direction.UP, POS, false));
    }

    private static <T> DataResult<BlockState> read(DataComponentType<T> type, T packed) {
        return PackedBlock.read(DataComponentMap.builder().set(type, packed).build(), type, REGISTRIES).orElseThrow();
    }

    private static <T> DataComponentType<T> type(Codec<T> codec) {
        return DataComponentType.<T>builder().persistent(codec).build();
    }

    /** Has the serialized shape of Mekanism's own block data. */
    private record Packed(BlockState state, Optional<CompoundTag> blockEntity) {
        private static final Codec<Packed> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockState.CODEC.fieldOf("state").forGetter(Packed::state),
                CompoundTag.CODEC.optionalFieldOf("block_entity_tag").forGetter(Packed::blockEntity)
        ).apply(instance, Packed::new));
    }
}
