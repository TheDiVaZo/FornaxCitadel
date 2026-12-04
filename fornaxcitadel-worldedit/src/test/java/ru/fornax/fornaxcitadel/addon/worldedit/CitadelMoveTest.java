package ru.fornax.fornaxcitadel.addon.worldedit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.event.extent.EditSessionEvent;
import com.sk89q.worldedit.extent.AbstractDelegateExtent;
import com.sk89q.worldedit.function.mask.ExistingBlockMask;
import com.sk89q.worldedit.function.mask.Mask;
import com.sk89q.worldedit.function.pattern.Pattern;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.util.eventbus.Subscribe;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import com.sk89q.worldedit.world.block.BlockType;
import com.sk89q.worldedit.world.registry.BlockMaterial;
import com.sk89q.worldedit.world.registry.PassthroughBlockMaterial;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.junit.jupiter.api.Test;
import ru.fornax.fornaxcitadel.core.component.SerializedComponent;
import ru.fornax.fornaxcitadel.core.util.Key;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CitadelMoveTest extends WorldEditTestWorld {
    private boolean moving;
    private MoveCommandBridge.Transfers transfers;

    @Override
    BaseBlock readWorldBlock(BlockVector3 position, BaseBlock block) {
        return moving ? transfers.source(block, CitadelBlockData.capture(block, citadels.get(position))) : block;
    }

    @Subscribe
    public void installExtents(EditSessionEvent event) {
        if (event.getWorld() != world) return;
        if (event.getStage() == EditSession.Stage.BEFORE_CHANGE) {
            event.setExtent(new CitadelExtent(event.getExtent(), (position, block) ->
                    moving || citadels.containsKey(position) ? CitadelBlockData.capture(block, citadels.get(position)) : block,
                    (position, components) -> {
                        if (components == null) return citadels.remove(position) != null;
                        citadels.put(position, components);
                        return true;
                    }));
        } else if (moving && event.getStage() == EditSession.Stage.BEFORE_HISTORY) {
            event.setExtent(new AbstractDelegateExtent(event.getExtent()) {
                @Override
                public <T extends BlockStateHolder<T>> boolean setBlock(BlockVector3 position, T incoming)
                        throws WorldEditException {
                    return super.setBlock(position, transfers.write(position, incoming.toBaseBlock()));
                }
            });
        }
    }

    @Test
    void overlappingSameMaterialWithStoneFillerSurvivesUndoAndRedo() throws WorldEditException {
        reinforce(0, 10);
        reinforce(1, 20);
        BaseBlock namedSource = stone.toBaseBlock(LinCompoundTag.builder().putString("CustomName", "source").build());
        BaseBlock namedTarget = stone.toBaseBlock(LinCompoundTag.builder().putString("CustomName", "target").build());
        blocks.put(at(1), namedSource);
        blocks.put(at(2), namedTarget);
        EditSession edit = move(1, 1, null);
        assertCitadels(null, 10, 20);
        assertEquals(namedSource, blocks.get(at(2)));
        try (EditSession undo = editSession()) {
            edit.undo(undo);
        }
        assertCitadels(10, 20, null);
        assertEquals(namedSource, blocks.get(at(1)));
        assertEquals(namedTarget, blocks.get(at(2)));
        try (EditSession redo = editSession()) {
            edit.redo(redo);
        }
        assertCitadels(null, 10, 20);
        assertEquals(namedSource, blocks.get(at(2)));
    }

    @Test
    void sourceMaskLeavesExcludedCitadelAndEmptySourceClearsDestination() throws WorldEditException {
        reinforce(1, 20);
        reinforce(2, 30);
        reinforce(3, 40);
        move(1, 2, position -> position.x() == 0);
        assertCitadels(null, 20, null, 40);
    }

    @Test
    void ignoredAirDoesNotOverwriteDestination() throws WorldEditException {
        BlockMaterial airMaterial = new PassthroughBlockMaterial(null) {
            @Override public boolean isAir() { return true; }
        };
        BaseBlock air = new BlockType("minecraft:air") {
            @Override public BlockMaterial getMaterial() { return airMaterial; }
        }.getDefaultState().toBaseBlock();
        blocks.put(at(1), air);
        reinforce(0, 10);
        reinforce(3, 40);
        CuboidRegion selection = new CuboidRegion(world, at(0), at(1));
        transfers = new MoveCommandBridge.Transfers(selection);
        moving = true;
        try (EditSession edit = editSession()) {
            edit.moveRegion(selection, at(1), 2, false, false, new ExistingBlockMask(edit), air);
        } finally {
            moving = false;
        }
        assertCitadels(null, null, 10, 40);
        assertEquals(air, blocks.get(at(0)));
    }

    private EditSession move(int endX, int distance, Mask mask) throws WorldEditException {
        CuboidRegion selection = new CuboidRegion(world, at(0), at(endX));
        transfers = new MoveCommandBridge.Transfers(selection);
        moving = true;
        try (EditSession edit = editSession()) {
            edit.moveRegion(selection, at(1), distance, false, false, mask, stone);
            return edit;
        } finally {
            moving = false;
        }
    }

    @Test
    void nativeMoveKeepsBiomeAndEntityOptions() throws WorldEditException {
        BiomeType first = new BiomeType("test:first");
        BiomeType second = new BiomeType("test:second");
        biomes.put(at(0), first);
        biomes.put(at(1), second);
        biomes.put(at(2), second);
        CuboidRegion selection = new CuboidRegion(world, at(0), at(1));
        transfers = new MoveCommandBridge.Transfers(selection);
        moving = true;
        try (EditSession edit = editSession()) {
            edit.moveRegion(selection, at(1), 1, true, true, null, stone);
        } finally {
            moving = false;
        }
        assertTrue(queriedEntities);
        assertSame(first, biomes.get(at(0)));
        assertSame(first, biomes.get(at(1)));
        assertSame(second, biomes.get(at(2)));
    }

    @Test
    void aLeavePatternReadingAnotherReinforcedBlockDoesNotCopyItsProtection() throws WorldEditException {
        reinforce(0, 10);
        reinforce(2, 30);
        CuboidRegion region = new CuboidRegion(world, at(0), at(0));
        transfers = new MoveCommandBridge.Transfers(region);
        moving = true;
        try (EditSession edit = editSession()) {
            Pattern neighbour = new Pattern() {
                @Override
                public BaseBlock applyBlock(BlockVector3 position) {
                    return edit.getFullBlock(at(2));
                }
            };
            edit.moveRegion(region, at(1), 1, false, false, null, neighbour);
        } finally {
            moving = false;
        }
        assertCitadels(null, 10, 30);
    }

    @Test
    void zeroOffsetRestoresOriginalProtectionAfterAClipboardLeavePattern() throws WorldEditException {
        reinforce(0, 10);
        CuboidRegion region = new CuboidRegion(world, at(0), at(0));
        transfers = new MoveCommandBridge.Transfers(region);
        BaseBlock clipboardValue = CitadelBlockData.capture(stone,
                List.of(new SerializedComponent(Key.key("test:owner"), new byte[]{42})));
        moving = true;
        try (EditSession edit = editSession()) {
            edit.moveRegion(region, BlockVector3.ZERO, 1, false, false, null, clipboardValue);
        } finally {
            moving = false;
        }
        assertCitadels(10);
    }
}
