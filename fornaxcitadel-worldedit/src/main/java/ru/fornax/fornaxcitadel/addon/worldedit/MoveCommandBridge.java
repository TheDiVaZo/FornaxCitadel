package ru.fornax.fornaxcitadel.addon.worldedit;

import com.sk89q.worldedit.IncompleteRegionException;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.bukkit.BukkitWorld;
import com.sk89q.worldedit.event.platform.CommandEvent;
import com.sk89q.worldedit.extent.AbstractDelegateExtent;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.extension.platform.Locatable;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.util.concurrency.LazyReference;
import com.sk89q.worldedit.world.World;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import org.enginehub.linbus.tree.LinCompoundTag;
import ru.fornax.fornaxcitadel.core.citadel.Position;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;

/** Scopes the world reads that native move, copy and cut perform directly through EditSession. */
final class MoveCommandBridge {
    private final LinkedHashMap<CommandEvent, Scope> scopes = new LinkedHashMap<>();

    void begin(CommandEvent event, LocalSession session, boolean moving,
               BiFunction<Position, BaseBlock, BaseBlock> encodeSource) {
        World previous = session.getWorldOverride();
        World effective = previous;
        if (effective == null) {
            Actor actor = WorldEdit.getInstance().getPlatformManager().createProxyActor(event.getActor());
            if (!(actor instanceof Locatable locatable) || !(locatable.getExtent() instanceof World world)) return;
            effective = world;
        }
        if (!(effective instanceof BukkitWorld bukkitWorld)) return;

        Transfers transfers = null;
        if (moving) {
            try {
                transfers = new Transfers(session.getSelection(effective));
            } catch (IncompleteRegionException ignored) {
                return; // The native //move command will report the selection error.
            }
        }
        SourceWorld source = new SourceWorld(bukkitWorld.getWorld(), transfers, encodeSource);
        scopes.put(event, new Scope(session, previous, source));
        session.setWorldOverride(source);
    }

    void end(CommandEvent event) {
        Scope scope = scopes.remove(event);
        if (scope != null) scope.restore();
    }

    void close() {
        // Nested commands on the same LocalSession must release their overrides in reverse order.
        for (Scope scope : scopes.reversed().values()) scope.restore();
        scopes.clear();
    }

    static boolean isMoving(World world) {
        return world instanceof SourceWorld source && source.transfers != null;
    }

    static boolean isClipboardSource(World world) {
        return world instanceof SourceWorld source && source.transfers == null && source.encodeSource != null;
    }

    static BaseBlock forMoveWrite(World world, BlockVector3 destination, BaseBlock incoming) {
        return ((SourceWorld) world).transfers.write(destination, incoming);
    }

    static BaseBlock withoutProvenance(BaseBlock block) {
        return block instanceof SourceBlock source ? source.vanilla : block;
    }

    static BaseBlock clipboardSource(BaseBlock vanilla, UnaryOperator<BaseBlock> capture) {
        return SourceBlock.of(vanilla, null, capture);
    }

    static Extent clipboardWrites(Extent delegate, boolean cutting) {
        return new AbstractDelegateExtent(delegate) {
            @Override
            public <T extends BlockStateHolder<T>> boolean setBlock(BlockVector3 pos, T incoming)
                    throws WorldEditException {
                BaseBlock block = incoming instanceof BaseBlock base ? withoutProvenance(base) : incoming.toBaseBlock();
                // A cut's leave-pattern only supplies physical state. A paste supplies both states.
                if (cutting || !CitadelBlockData.hasState(block)) block = CitadelBlockData.clear(block);
                return super.setBlock(pos, block);
            }
        };
    }

    private record Scope(LocalSession session, World previous, SourceWorld source) {
        void restore() {
            if (session.getWorldOverride() == source) session.setWorldOverride(previous);
            // WorldEdit keeps the EditSession's world for undo/redo after the command has returned.
            source.encodeSource = null;
            source.transfers = null;
        }
    }

    private static final class SourceWorld extends BukkitWorld {
        private final UUID worldId;
        private Transfers transfers;
        private BiFunction<Position, BaseBlock, BaseBlock> encodeSource;

        SourceWorld(org.bukkit.World world, Transfers transfers, BiFunction<Position, BaseBlock, BaseBlock> encodeSource) {
            super(world);
            this.worldId = world.getUID();
            this.transfers = transfers;
            this.encodeSource = encodeSource;
        }

        @Override
        public BaseBlock getFullBlock(BlockVector3 pos) {
            BaseBlock block = super.getFullBlock(pos);
            BiFunction<Position, BaseBlock, BaseBlock> capture = encodeSource;
            if (capture == null) return block;
            Position source = new Position(worldId, pos.x(), pos.y(), pos.z());
            if (transfers == null) return clipboardSource(block, physical -> capture.apply(source, physical));
            return transfers.source(block, capture.apply(source, block));
        }
    }

    static final class Transfers {
        private final Region sourceRegion;
        private final Object operation = new Object();
        private long writes;

        Transfers(Region sourceRegion) {
            this.sourceRegion = sourceRegion;
        }

        BaseBlock source(BaseBlock vanilla, BaseBlock encoded) {
            if (CitadelBlockData.isClear(encoded)) return vanilla;
            return SourceBlock.of(vanilla, new Read(operation, writes, encoded), null);
        }

        BaseBlock write(BlockVector3 destination, BaseBlock incoming) {
            long beforeWrite = writes++;
            // ForgetfulExtentBuffer forwards outside destinations immediately. Destinations inside
            // the source region are replayed after the source fill, even with a zero displacement.
            // A freshly read block written inside the region is therefore a leave-pattern result.
            if (incoming instanceof SourceBlock source && source.read != null && source.read.operation == operation
                    && (source.read.writes < beforeWrite || !sourceRegion.contains(destination))) {
                return source.read.encoded;
            }
            return CitadelBlockData.clear(withoutProvenance(incoming));
        }
    }

    private record Read(Object operation, long writes, BaseBlock encoded) {}

    // Native block copy passes the full BaseBlock through its overlap buffer. Keep our identity
    // and snapshot outside NBT so source masks and patterns observe the ordinary block.
    private static final class SourceBlock extends BaseBlock {
        private final BaseBlock vanilla;
        private final Read read;
        private final UnaryOperator<BaseBlock> clipboardCapture;

        private SourceBlock(BaseBlock vanilla, Read read, UnaryOperator<BaseBlock> clipboardCapture) {
            super(vanilla.toImmutableState());
            this.vanilla = vanilla;
            this.read = read;
            this.clipboardCapture = clipboardCapture;
        }

        private SourceBlock(BaseBlock vanilla, Read read, UnaryOperator<BaseBlock> clipboardCapture,
                            LazyReference<LinCompoundTag> nbt) {
            super(vanilla.toImmutableState(), nbt);
            this.vanilla = vanilla;
            this.read = read;
            this.clipboardCapture = clipboardCapture;
        }

        static SourceBlock of(BaseBlock vanilla, Read read, UnaryOperator<BaseBlock> clipboardCapture) {
            LazyReference<LinCompoundTag> nbt = vanilla.getNbtReference();
            return nbt == null ? new SourceBlock(vanilla, read, clipboardCapture)
                    : new SourceBlock(vanilla, read, clipboardCapture, nbt);
        }

        @Override
        public BaseBlock toBaseBlock() {
            // BlockArrayClipboard converts an accepted source block here, before publishing the clipboard.
            return clipboardCapture == null ? this : clipboardCapture.apply(vanilla);
        }

        @Override
        public BaseBlock toBaseBlock(LazyReference<LinCompoundTag> nbt) {
            // ExtentBlockCopy can transform vanilla tile NBT (e.g. skull rotation) before buffering.
            BaseBlock transformed = vanilla.toBaseBlock(nbt);
            if (clipboardCapture != null) return clipboardSource(transformed, clipboardCapture);
            BaseBlock marked = CitadelBlockData.capture(transformed, CitadelBlockData.components(read.encoded));
            return of(transformed, new Read(read.operation, read.writes, marked), null);
        }
    }
}
