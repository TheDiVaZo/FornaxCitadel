package ru.fornax.fornaxcitadel.addon.worldedit;

import com.sk89q.worldedit.extent.NullExtent;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import com.sk89q.worldedit.world.block.BlockType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CitadelExtentTest extends WorldEditTestWorld {
    private static final BlockVector3 POS = BlockVector3.at(4, 5, 6);
    private final BaseBlock original = new BlockType("minecraft:stone").getDefaultState().toBaseBlock();
    private final BaseBlock replacement = new BlockType("minecraft:dirt").getDefaultState().toBaseBlock();
    private final IllegalArgumentException metadataFailure = new IllegalArgumentException("Invalid component");
    private final PhysicalExtent delegate = new PhysicalExtent();
    private final CitadelExtent extent = new CitadelExtent(delegate, (pos, physical) -> physical,
            (pos, components) -> { throw metadataFailure; });

    @Test
    void reportsRejectedRollbackAlongsideTheMetadataFailure() {
        delegate.rejectRollback = true;
        var failure = attemptReplacement(replacement);
        assertSame(metadataFailure, failure.getCause());
        assertEquals(1, metadataFailure.getSuppressed().length);
        assertTrue(metadataFailure.getSuppressed()[0].getMessage().contains(POS.toString()));
        assertEquals(replacement, delegate.physical);
        assertEquals(2, delegate.writes);
    }

    @Test
    void rollbackReturningFalseWithTheOriginalBlockPresentIsSuccessful() {
        var failure = attemptReplacement(replacement);
        assertSame(metadataFailure, failure.getCause());
        assertEquals(0, metadataFailure.getSuppressed().length);
        assertEquals(original, delegate.physical);
        assertEquals(2, delegate.writes);
    }

    @Test
    void metadataFailureAfterAPhysicalNoOpDoesNotAttemptRollback() {
        var failure = attemptReplacement(original);
        assertSame(metadataFailure, failure.getCause());
        assertEquals(0, metadataFailure.getSuppressed().length);
        assertEquals(original, delegate.physical);
        assertEquals(1, delegate.writes);
    }

    private IllegalStateException attemptReplacement(BaseBlock incoming) {
        return assertThrows(IllegalStateException.class, () -> extent.setBlock(POS, CitadelBlockData.clear(incoming)));
    }

    private final class PhysicalExtent extends NullExtent {
        private BaseBlock physical = original;
        private int writes;
        private boolean rejectRollback;

        @Override
        public BaseBlock getFullBlock(BlockVector3 pos) {
            return physical;
        }

        @Override
        public <T extends BlockStateHolder<T>> boolean setBlock(BlockVector3 pos, T incoming) {
            writes++;
            BaseBlock requested = incoming.toBaseBlock();
            if (writes == 1) {
                boolean changed = !physical.equals(requested);
                physical = requested;
                return changed;
            }
            if (!rejectRollback) physical = requested;
            return false;
        }
    }
}
