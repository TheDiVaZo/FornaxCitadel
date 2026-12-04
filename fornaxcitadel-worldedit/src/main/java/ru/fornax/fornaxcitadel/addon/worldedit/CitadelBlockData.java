package ru.fornax.fornaxcitadel.addon.worldedit;

import com.sk89q.worldedit.world.block.BaseBlock;
import org.enginehub.linbus.tree.LinByteArrayTag;
import org.enginehub.linbus.tree.LinCompoundTag;
import org.enginehub.linbus.tree.LinTag;
import org.enginehub.linbus.tree.LinTagType;
import ru.fornax.fornaxcitadel.core.component.SerializedComponent;
import ru.fornax.fornaxcitadel.core.util.Key;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** WorldEdit snapshots distinguish a missing reinforcement from one with zero components. */
final class CitadelBlockData {
    private static final String STORAGE_TAG = "fornaxcitadel";
    private static final String CLEAR_TAG = "fornaxcitadel:clear";
    private static final LinCompoundTag CLEAR = LinCompoundTag.builder().putByte(CLEAR_TAG, (byte) 1).build();

    private CitadelBlockData() {
    }

    static boolean hasState(BaseBlock block) {
        LinCompoundTag nbt = block.getNbt();
        return nbt != null && (nbt.value().containsKey(CLEAR_TAG) || nbt.value().containsKey(STORAGE_TAG));
    }

    static boolean isClear(BaseBlock block) {
        LinCompoundTag nbt = block.getNbt();
        return nbt != null && nbt.findTag(CLEAR_TAG, LinTagType.byteTag()) != null;
    }

    static BaseBlock withoutTags(BaseBlock block) {
        if (!hasState(block)) return block;
        LinCompoundTag rest = block.getNbt().toBuilder().remove(CLEAR_TAG).remove(STORAGE_TAG).build();
        return rest.value().isEmpty() ? block.toImmutableState().toBaseBlock() : block.toBaseBlock(rest);
    }

    static BaseBlock clear(BaseBlock block) {
        LinCompoundTag nbt = block.getNbt();
        if (nbt == null) return block.toBaseBlock(CLEAR);
        return block.toBaseBlock(nbt.toBuilder().remove(STORAGE_TAG).putByte(CLEAR_TAG, (byte) 1).build());
    }

    static BaseBlock capture(BaseBlock block, List<SerializedComponent> components) {
        if (components == null) return clear(block);
        LinCompoundTag.Builder data = LinCompoundTag.builder();
        for (SerializedComponent component : components) {
            data.putByteArray(component.getKey().asString(), component.toByteArray());
        }
        LinCompoundTag nbt = block.getNbt();
        LinCompoundTag.Builder root = nbt == null ? LinCompoundTag.builder() : nbt.toBuilder();
        return block.toBaseBlock(root.remove(CLEAR_TAG).put(STORAGE_TAG, data.build()).build());
    }

    static List<SerializedComponent> components(BaseBlock marked) {
        LinCompoundTag root = marked.getNbt();
        if (root.findTag(CLEAR_TAG, LinTagType.byteTag()) != null) return null;
        LinCompoundTag data = root.getTag(STORAGE_TAG, LinTagType.compoundTag());
        List<SerializedComponent> components = new ArrayList<>(data.value().size());
        for (Map.Entry<String, ? extends LinTag<?>> entry : data.value().entrySet()) {
            LinByteArrayTag bytes = LinTagType.byteArrayTag().cast(entry.getValue());
            components.add(new SerializedComponent(Key.key(entry.getKey()), bytes.value()));
        }
        return components;
    }
}
