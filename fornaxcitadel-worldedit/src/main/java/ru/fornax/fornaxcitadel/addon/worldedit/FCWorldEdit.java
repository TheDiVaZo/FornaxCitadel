package ru.fornax.fornaxcitadel.addon.worldedit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.event.extent.EditSessionEvent;
import com.sk89q.worldedit.event.platform.CommandEvent;
import com.sk89q.worldedit.extent.AbstractDelegateExtent;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.util.eventbus.Subscribe;
import com.sk89q.worldedit.world.World;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import ru.fornax.fornaxcitadel.addon.Addon;
import ru.fornax.fornaxcitadel.core.citadel.Position;
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade;
import ru.fornax.fornaxcitadel.core.facade.CitadelHandle;
import ru.fornax.fornaxcitadel.core.facade.ReadableHandle;
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException;
import ru.fornax.fornaxcitadel.core.util.Key;
import ru.fornax.fornaxcitadel.paper.FornaxCitadelAPI;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.sk89q.worldedit.util.eventbus.EventHandler.Priority.EARLY;
import static com.sk89q.worldedit.util.eventbus.EventHandler.Priority.LATE;

public final class FCWorldEdit extends JavaPlugin implements Addon {
    private static final Key ADDON_KEY = Key.key("fornaxcitadel:worldedit");
    private static final Set<String> SET_COMMANDS = Set.of("//set", "//replace", "//re", "//rep");

    private final Deque<String> commands = new ArrayDeque<>();
    private final MoveCommandBridge worldReads = new MoveCommandBridge();
    private CitadelFacade citadels;

    @Override
    public void onEnable() {
        FornaxCitadelAPI api = Objects.requireNonNull(Bukkit.getServicesManager().load(FornaxCitadelAPI.class));
        citadels = api.getCitadel();
        WorldEdit.getInstance().getEventBus().register(this);
    }

    @Override
    public void onDisable() {
        WorldEdit.getInstance().getEventBus().unregister(this);
        worldReads.close();
        commands.clear();
    }

    @Override
    public @NotNull Key getKey() {
        return ADDON_KEY;
    }

    @Subscribe(priority = EARLY)
    public void onCommandStart(CommandEvent event) {
        String command = event.getArguments().split(" ", 2)[0].toLowerCase(Locale.ROOT);
        commands.push(command);
        boolean moving = "//move".equals(command);
        if (moving || "//copy".equals(command) || "//cut".equals(command)) {
            LocalSession session = WorldEdit.getInstance().getSessionManager().get(event.getActor());
            worldReads.begin(event, session, moving, (position, block) -> {
                requireReadable(position);
                return capture(position, block, moving);
            });
        }
    }

    @Subscribe(priority = LATE)
    public void onCommandFinished(CommandEvent event) {
        worldReads.end(event);
        commands.pop();
    }

    private static Position position(UUID worldId, BlockVector3 pos) {
        return new Position(worldId, pos.x(), pos.y(), pos.z());
    }

    private void requireReadable(Position pos) {
        if (Position.isSupported(pos.getX(), pos.getY(), pos.getZ())
                && !citadels.isChunkLoaded(pos.getWorld(), pos.getX() >> 4, pos.getZ() >> 4)) {
            throw new CitadelResolutionUnavailableException(pos);
        }
    }

    private BaseBlock capture(Position pos, BaseBlock block, boolean explicitAbsence) {
        CitadelHandle handle = citadels.findExact(pos);
        if (handle == null) return explicitAbsence ? CitadelBlockData.clear(block) : CitadelBlockData.withoutTags(block);
        ReadableHandle.CitadelSnapshot snapshot = Objects.requireNonNull(handle.snapshot());
        return CitadelBlockData.capture(block, snapshot.getComponents());
    }

    @Subscribe
    public void onEditSession(EditSessionEvent event) {
        World world = event.getWorld();
        if (world == null) return;

        UUID worldId = BukkitAdapter.adapt(world).getUID();
        boolean moving = MoveCommandBridge.isMoving(world);
        boolean cutting = "//cut".equals(commands.peek()) && MoveCommandBridge.isClipboardSource(world);
        boolean pasting = "//paste".equals(commands.peek());
        boolean setting = !commands.isEmpty() && SET_COMMANDS.contains(commands.peek());
        if (event.getStage() == EditSession.Stage.BEFORE_HISTORY && (cutting || pasting)) {
            event.setExtent(MoveCommandBridge.clipboardWrites(event.getExtent(), cutting));
        } else if (event.getStage() == EditSession.Stage.BEFORE_HISTORY && (moving || setting)) {
            event.setExtent(new AbstractDelegateExtent(event.getExtent()) {
                @Override
                public <T extends BlockStateHolder<T>> boolean setBlock(BlockVector3 pos, T incoming)
                        throws WorldEditException {
                    BaseBlock block = incoming.toBaseBlock();
                    if (moving) {
                        return super.setBlock(pos, MoveCommandBridge.forMoveWrite(world, pos, block));
                    }
                    boolean remove = !super.getBlock(pos).getBlockType().equals(block.getBlockType())
                            && citadels.findExact(position(worldId, pos)) != null;
                    return super.setBlock(pos, remove ? CitadelBlockData.clear(block) : CitadelBlockData.withoutTags(block));
                }
            });
        } else if (event.getStage() == EditSession.Stage.BEFORE_CHANGE) {
            boolean captureAbsence = moving || cutting || pasting;
            event.setExtent(new CitadelExtent(event.getExtent(),
                    (pos, block) -> {
                        Position position = position(worldId, pos);
                        if (captureAbsence) requireReadable(position);
                        return capture(position, block, captureAbsence);
                    },
                    (pos, components) -> {
                        if (components == null && !Position.isSupported(pos.x(), pos.y(), pos.z())) return false;
                        return citadels.replaceExact(position(worldId, pos), components);
                    }));
        }
    }
}
