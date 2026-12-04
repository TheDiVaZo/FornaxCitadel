package ru.fornax.fornaxcitadel.core.serialization

import ru.fornax.fornaxcitadel.core.component.Component
import ru.fornax.fornaxcitadel.core.component.ComponentType
import ru.fornax.fornaxcitadel.core.component.SerializedComponent
import ru.fornax.fornaxcitadel.core.storage.ChunkCord
import ru.fornax.fornaxcitadel.core.storage.CitadelEntity
import ru.fornax.fornaxcitadel.core.util.Key
import java.io.IOException

internal const val MAX_STORED_COMPONENT_COUNT = 4_096

/** Captures the components of one live entity on its owning thread. */
internal fun captureComponents(chunk: ChunkCord, entity: CitadelEntity): List<SerializedComponent> {
    val components = ArrayList<SerializedComponent>()
    chunk.forEachComponent(entity) { type, component ->
        components.add(ComponentSerializer.encode(type, component))
    }
    chunk.forEachOpaqueComponent(entity, components::add)
    return validatedComponentList(components)
}

/** Holds the same entries throughout validation, component callbacks, and commit. */
internal fun validatedComponentList(components: Collection<SerializedComponent>): List<SerializedComponent> {
    val entries = java.util.List.copyOf(components)
    require(entries.size <= MAX_STORED_COMPONENT_COUNT) {
        "Too many components: ${entries.size}"
    }
    val keys = HashSet<Key>(entries.size)
    for (component in entries) {
        require(keys.add(component.key)) { "Duplicate component key ${component.key}" }
    }
    return entries
}

/** A null result keeps the original serialized entry available for a later restore. */
internal inline fun decodeForRestore(
    component: SerializedComponent,
    type: ComponentType<out Component<*>>?,
    onCorrupted: (Throwable) -> Unit = {}
): ComponentDecodeResult.Decoded? {
    return when (val result = ComponentSerializer.decodeSafely(component, type)) {
        is ComponentDecodeResult.Decoded -> result
        ComponentDecodeResult.Unknown -> null
        is ComponentDecodeResult.Corrupted -> {
            onCorrupted(result.cause)
            null
        }
        is ComponentDecodeResult.InfrastructureFailure ->
            throw IOException("Cannot restore component ${component.key}", result.cause)
    }
}
