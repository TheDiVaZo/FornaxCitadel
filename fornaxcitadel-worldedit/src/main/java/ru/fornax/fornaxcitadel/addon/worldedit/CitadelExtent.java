package ru.fornax.fornaxcitadel.addon.worldedit;

import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.extent.AbstractDelegateExtent;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import ru.fornax.fornaxcitadel.core.component.SerializedComponent;

import java.util.List;
import java.util.function.BiFunction;

final class CitadelExtent extends AbstractDelegateExtent {
    private final BiFunction<BlockVector3, BaseBlock, BaseBlock> capture;
    private final BiFunction<BlockVector3, List<SerializedComponent>, Boolean> replace;

    CitadelExtent(Extent delegate, BiFunction<BlockVector3, BaseBlock, BaseBlock> capture,
                  BiFunction<BlockVector3, List<SerializedComponent>, Boolean> replace) {
        super(delegate);
        this.capture = capture;
        this.replace = replace;
    }

    @Override
    public BaseBlock getFullBlock(BlockVector3 pos) {
        return capture.apply(pos, physicalBlock(pos));
    }

    @Override
    public <T extends BlockStateHolder<T>> boolean setBlock(BlockVector3 pos, T incoming) throws WorldEditException {
        BaseBlock block = incoming.toBaseBlock();
        // Reordering may issue intermediate air writes. Only explicit states affect Citadel.
        if (!CitadelBlockData.hasState(block)) return super.setBlock(pos, incoming);
        List<SerializedComponent> desired = CitadelBlockData.components(block);
        BaseBlock physical = CitadelBlockData.withoutTags(block);
        BaseBlock previous = physicalBlock(pos);
        boolean changed = super.setBlock(pos, physical);
        if (!changed && !physicalBlock(pos).equals(physical)) return false;
        try {
            boolean metadataChanged = replace.apply(pos, desired);
            return changed || metadataChanged;
        } catch (Exception failure) {
            if (changed) {
                try {
                    if (!super.setBlock(pos, previous) && !physicalBlock(pos).equals(previous)) {
                        failure.addSuppressed(new IllegalStateException("Could not roll back the physical block at " + pos));
                    }
                } catch (Exception rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw new IllegalStateException("Could not restore Citadel data at " + pos, failure);
        }
    }

    private BaseBlock physicalBlock(BlockVector3 pos) {
        return CitadelBlockData.withoutTags(MoveCommandBridge.withoutProvenance(super.getFullBlock(pos)));
    }
}
