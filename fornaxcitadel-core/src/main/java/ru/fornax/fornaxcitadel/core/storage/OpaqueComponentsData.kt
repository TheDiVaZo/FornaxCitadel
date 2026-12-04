package ru.fornax.fornaxcitadel.core.storage

import ru.fornax.fornaxcitadel.core.component.SerializedComponent
import ru.fornax.fornaxcitadel.core.util.Key
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashMap

/** Identifies one insertion, even when a later insertion reuses the same immutable component. */
internal class OpaqueComponentCandidate(val packedPosition: Int, val component: SerializedComponent) {
    val key: Key get() = component.key
}

internal class OpaqueComponentsData {
    private val data = HashMap<Int, LinkedHashMap<Key, OpaqueComponentCandidate>>()

    fun put(
        packedPosition: Int,
        component: SerializedComponent
    ): SerializedComponent? {
        return data
            .getOrPut(packedPosition, ::LinkedHashMap)
            .put(component.key, OpaqueComponentCandidate(packedPosition, component))?.component
    }

    fun remove(
        packedPosition: Int,
        key: Key
    ): SerializedComponent? {
        val components = data[packedPosition] ?: return null
        val removed = components.remove(key)
        if (components.isEmpty()) {
            data.remove(packedPosition)
        }
        return removed?.component
    }

    fun removeAll(packedPosition: Int): Boolean {
        return data.remove(packedPosition) != null
    }

    fun forEach(
        packedPosition: Int,
        action: (SerializedComponent) -> Unit
    ) {
        data[packedPosition]?.values?.forEach { action(it.component) }
    }

    fun capture(
        key: Key?
    ): List<OpaqueComponentCandidate> {
        val candidates = ArrayList<OpaqueComponentCandidate>()
        for (components in data.values) {
            if (key == null) {
                candidates.addAll(components.values)
            } else {
                components[key]?.let(candidates::add)
            }
        }
        candidates.sortWith(
            compareBy<OpaqueComponentCandidate>(
                { it.packedPosition },
                { it.key }
            )
        )
        return Collections.unmodifiableList(candidates)
    }

    fun isCurrent(candidate: OpaqueComponentCandidate): Boolean {
        return data[candidate.packedPosition]?.get(candidate.key) === candidate
    }

    fun clear() {
        data.clear()
    }
}
