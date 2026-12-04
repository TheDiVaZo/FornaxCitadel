package ru.fornax.fornaxcitadel.addon.worldedit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.command.ClipboardCommands;
import com.sk89q.worldedit.event.extent.EditSessionEvent;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.function.mask.Mask;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.util.eventbus.Subscribe;
import com.sk89q.worldedit.world.block.BaseBlock;
import com.sk89q.worldedit.world.block.BlockTypes;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.junit.jupiter.api.Test;
import ru.fornax.fornaxcitadel.core.component.SerializedComponent;
import ru.fornax.fornaxcitadel.core.util.Key;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CitadelClipboardTest extends WorldEditTestWorld {
    private enum Command { COPY, CUT, PASTE }

    private final ClipboardCommands nativeCommands = new ClipboardCommands();
    private final Actor actor = proxy(Actor.class, (self, method, args) -> {
        if (method.getName().equals("print") || method.getName().equals("printInfo")) return null;
        throw new UnsupportedOperationException(method.toString());
    });
    private BlockVector3 placement = at(0);
    private final LocalSession session = new LocalSession() {
        @Override public BlockVector3 getPlacementPosition(Actor actor) { return placement; }
    };
    private Command command;
    private BlockVector3 failingPosition;

    @Override
    BaseBlock readWorldBlock(BlockVector3 position, BaseBlock block) {
        if (command != Command.COPY && command != Command.CUT) return block;
        return MoveCommandBridge.clipboardSource(block, source -> {
            if (position.equals(failingPosition)) throw new IllegalStateException("Component write failed");
            return citadels.containsKey(position) ? CitadelBlockData.capture(source, citadels.get(position)) : source;
        });
    }

    @Subscribe
    public void installExtents(EditSessionEvent event) {
        if (event.getWorld() != world) return;
        if (event.getStage() == EditSession.Stage.BEFORE_CHANGE) {
            boolean captureAbsence = command == Command.CUT || command == Command.PASTE;
            event.setExtent(new CitadelExtent(event.getExtent(), (pos, block) ->
                    captureAbsence || citadels.containsKey(pos) ? CitadelBlockData.capture(block, citadels.get(pos)) : block,
                    (pos, components) -> {
                        if (components == null) return citadels.remove(pos) != null;
                        citadels.put(pos, components);
                        return true;
                    }));
        } else if (event.getStage() == EditSession.Stage.BEFORE_HISTORY
                && (command == Command.CUT || command == Command.PASTE)) {
            event.setExtent(MoveCommandBridge.clipboardWrites(event.getExtent(), command == Command.CUT));
        }
    }

    @Test
    void preservesAnUnknownComponentFromAnExistingClipboardTag() {
        byte[] payload = {(byte) 0xff, 0, 42};
        LinCompoundTag saved = LinCompoundTag.builder().put("fornaxcitadel",
                LinCompoundTag.builder().putByteArray("absent:shield", payload).build()).build();
        List<SerializedComponent> components = CitadelBlockData.components(stone.toBaseBlock(saved));

        assertEquals(1, components.size());
        assertEquals(Key.key("absent:shield"), components.get(0).getKey());
        assertArrayEquals(payload, components.get(0).toByteArray());
        assertEquals(saved, CitadelBlockData.capture(stone, components).getNbt());
    }

    @Test
    void maskedCopyAndPasteRestoreTheDestinationThroughUndoAndRedo() throws WorldEditException {
        BaseBlock named = stone.toBaseBlock(LinCompoundTag.builder().putString("CustomName", "original").build());
        blocks.put(at(0), named);
        reinforce(0, 10);
        reinforce(2, 20);
        reinforce(3, 30);
        reinforce(4, 40);
        reinforce(5, 50);
        copy(2, pos -> pos.x() != 2);
        reinforce(0, 11);

        EditSession edit = paste(3, false, null);
        assertCitadels(11, null, 20, 10, null, null);
        assertEquals(named, blocks.get(at(3)));
        assertEquals(BlockTypes.AIR.getDefaultState().toBaseBlock(), blocks.get(at(5)));
        undo(edit);
        assertCitadels(11, null, 20, 30, 40, 50);
        assertEquals(stone, blocks.get(at(3)));
        assertEquals(stone, blocks.get(at(5)));
        redo(edit);
        assertCitadels(11, null, 20, 10, null, null);
        assertEquals(named, blocks.get(at(3)));
    }

    @Test
    void ignoredAirAndThePasteSourceMaskLeaveBothDestinationsIntact() throws WorldEditException {
        reinforce(0, 10);
        reinforce(1, 20);
        blocks.put(at(2), BlockTypes.AIR.getDefaultState().toBaseBlock());
        reinforce(4, 40);
        reinforce(5, 50);
        copy(2, null);
        paste(3, true, pos -> pos.x() != 1);
        assertCitadels(10, 20, null, 10, 40, 50);
        assertEquals(stone, blocks.getOrDefault(at(5), stone));
    }

    @Test
    void maskedCutKeepsAClipboardCopyAndTracksSameMaterialChangesInHistory() throws WorldEditException {
        reinforce(0, 10);
        reinforce(1, 20);
        command = Command.CUT;
        EditSession cut;
        try (EditSession edit = editSession()) {
            nativeCommands.cut(actor, session, edit, region(1), stone, false, false, pos -> pos.x() == 0);
            cut = edit;
        } finally {
            command = null;
        }
        assertCitadels(null, 20);
        undo(cut);
        assertCitadels(10, 20);
        redo(cut);
        assertCitadels(null, 20);
        paste(2, true, null);
        assertCitadels(null, 20, 10);
    }

    @Test
    void failedCopyLeavesThePreviousClipboardAvailableForPaste() throws WorldEditException {
        reinforce(0, 10);
        copy(0, null);
        ClipboardHolder previous = session.getClipboard();
        reinforce(0, 11);
        reinforce(1, 20);
        failingPosition = at(1);
        assertThrows(IllegalStateException.class, () -> copy(1, null));
        assertSame(previous, session.getClipboard());
        paste(2, false, null);
        assertCitadels(11, 20, 10);
    }

    private CuboidRegion region(int last) {
        return new CuboidRegion(world, at(0), at(last));
    }

    private void copy(int last, Mask mask) throws WorldEditException {
        placement = at(0);
        command = Command.COPY;
        try (EditSession edit = editSession()) {
            nativeCommands.copy(actor, session, edit, region(last), false, false, mask);
        } finally {
            command = null;
        }
    }

    private EditSession paste(int destination, boolean ignoreAir, Mask sourceMask) throws WorldEditException {
        placement = at(destination);
        command = Command.PASTE;
        try (EditSession edit = editSession()) {
            nativeCommands.paste(actor, world, session, edit, ignoreAir, true, false,
                    false, false, false, false, sourceMask);
            return edit;
        } finally {
            command = null;
        }
    }

    private void undo(EditSession edit) {
        try (EditSession undo = editSession()) {
            edit.undo(undo);
        }
    }

    private void redo(EditSession edit) {
        try (EditSession redo = editSession()) {
            edit.redo(redo);
        }
    }
}
