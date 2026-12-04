package ru.fornax.fornaxcitadel.addon.worldedit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.LocalConfiguration;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.event.platform.PlatformsRegisteredEvent;
import com.sk89q.worldedit.extension.platform.Capability;
import com.sk89q.worldedit.extension.platform.Platform;
import com.sk89q.worldedit.extension.platform.Preference;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.world.World;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import com.sk89q.worldedit.world.block.BlockType;
import com.sk89q.worldedit.world.registry.BlockMaterial;
import com.sk89q.worldedit.world.registry.BundledRegistries;
import com.sk89q.worldedit.world.registry.PassthroughBlockMaterial;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import ru.fornax.fornaxcitadel.core.component.SerializedComponent;
import ru.fornax.fornaxcitadel.core.util.Key;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

abstract class WorldEditTestWorld {
    private static Platform platform;
    final Map<BlockVector3, BaseBlock> blocks = new HashMap<>();
    final Map<BlockVector3, List<SerializedComponent>> citadels = new HashMap<>();
    final Map<BlockVector3, BiomeType> biomes = new HashMap<>();
    boolean queriedEntities;
    BaseBlock stone;
    World world;

    @BeforeAll
    static void startWorldEdit(@TempDir Path workingDirectory) {
        LocalConfiguration configuration = new LocalConfiguration() {
            @Override public void load() {}
            @Override public Path getWorkingDirectoryPath() { return workingDirectory; }
        };
        BundledRegistries registries = new BundledRegistries() {};
        platform = proxy(Platform.class, (self, method, args) -> switch (method.getName()) {
            case "getPlatformName", "getVersion", "getPlatformVersion" -> "test";
            case "getCapabilities" -> Map.of(Capability.GAME_HOOKS, Preference.NORMAL,
                    Capability.CONFIGURATION, Preference.NORMAL, Capability.WORLD_EDITING, Preference.NORMAL);
            case "getRegistries" -> registries;
            case "getConfiguration" -> configuration;
            case "setGameHooksEnabled", "getWatchdog" -> null;
            default -> throw new UnsupportedOperationException(method.toString());
        });
        WorldEdit.getInstance().getPlatformManager().register(platform);
        WorldEdit.getInstance().getEventBus().post(new PlatformsRegisteredEvent());
        if (BlockType.REGISTRY.get("minecraft:air") == null) {
            BlockMaterial material = new PassthroughBlockMaterial(null) {
                @Override public boolean isAir() { return true; }
            };
            BlockType.REGISTRY.register("minecraft:air", new BlockType("minecraft:air") {
                @Override public BlockMaterial getMaterial() { return material; }
            });
        }
    }

    @AfterAll
    static void stopWorldEdit() {
        WorldEdit.getInstance().getPlatformManager().unregister(platform);
    }

    @BeforeEach
    void setUpWorld() {
        stone = new BlockType("minecraft:stone").getDefaultState().toBaseBlock();
        world = proxy(World.class, (self, method, args) -> switch (method.getName()) {
            case "getName", "getId", "id" -> "test";
            case "getMinY" -> 0;
            case "getMaxY" -> 255;
            case "fullySupports3DBiomes" -> true;
            case "applySideEffects" -> Set.of();
            case "getBlock" -> blocks.getOrDefault(args[0], stone).toImmutableState();
            case "getBiome" -> biomes.get(args[0]);
            case "setBiome" -> biomes.put((BlockVector3) args[0], (BiomeType) args[1]) != args[1];
            case "getEntities" -> {
                queriedEntities = true;
                yield List.of();
            }
            case "getFullBlock" -> {
                BlockVector3 position = (BlockVector3) args[0];
                BaseBlock block = blocks.getOrDefault(position, stone);
                yield readWorldBlock(position, block);
            }
            case "setBlock" -> {
                BlockVector3 position = (BlockVector3) args[0];
                BaseBlock block = ((BlockStateHolder<?>) args[1]).toBaseBlock();
                assertFalse(CitadelBlockData.hasState(block), "Private move data reached the world");
                BaseBlock previous = blocks.getOrDefault(position, stone);
                blocks.put(position, block);
                yield !previous.equals(block);
            }
            case "commit", "checkLoadedChunk", "fixAfterFastMode", "fixLighting", "sendBiomeUpdates" -> null;
            default -> throw new UnsupportedOperationException(method.toString());
        });
        WorldEdit.getInstance().getEventBus().register(this);
    }

    @AfterEach
    void removeHooks() {
        WorldEdit.getInstance().getEventBus().unregister(this);
    }

    BaseBlock readWorldBlock(BlockVector3 position, BaseBlock block) {
        return block;
    }

    EditSession editSession() {
        EditSession edit = WorldEdit.getInstance().newEditSession(world);
        edit.enableStandardMode();
        return edit;
    }

    void reinforce(int x, int value) {
        citadels.put(at(x), List.of(new SerializedComponent(Key.key("test:owner"), new byte[]{(byte) value})));
    }

    void assertCitadels(Integer... expected) {
        for (int x = 0; x < expected.length; x++) {
            List<SerializedComponent> snapshot = citadels.get(at(x));
            if (expected[x] == null) assertNull(snapshot, "x = " + x);
            else {
                assertNotNull(snapshot, "x = " + x);
                assertEquals(expected[x].intValue(), snapshot.getFirst().toByteArray()[0], "x = " + x);
            }
        }
    }

    static BlockVector3 at(int x) {
        return BlockVector3.at(x, 0, 0);
    }

    static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getDeclaringClass() != Object.class) return handler.invoke(proxy, method, args);
            return switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> type.getSimpleName() + " test double";
            };
        }));
    }
}
