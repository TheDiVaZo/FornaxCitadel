package ru.fornax.fornaxcitadel.core.storage

import ru.fornax.fornaxcitadel.core.component.OpaqueComponent
import ru.fornax.fornaxcitadel.core.util.Key
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashMap

internal class OpaqueComponentsData {
    private val data = HashMap<Int, LinkedHashMap<Key, OpaqueComponent>>()

    fun put(
        packedPosition: Int,
        component: OpaqueComponent
    ): OpaqueComponent? {
        return data
            .getOrPut(packedPosition, ::LinkedHashMap)
            .put(component.key, component)
    }

    fun remove(
        packedPosition: Int,
        key: Key
    ): OpaqueComponent? {
        val components = data[packedPosition] ?: return null
        val removed = components.remove(key)
        if (components.isEmpty()) {
            data.remove(packedPosition)
        }
        return removed
    }

    fun removeAll(packedPosition: Int): Boolean {
        return data.remove(packedPosition) != null
    }

    fun forEach(
        packedPosition: Int,
        action: (OpaqueComponent) -> Unit
    ) {
        data[packedPosition]?.values?.forEach(action)
    }

    fun capture(
        key: Key?
    ): List<OpaqueComponentCandidate> {
        val candidates = ArrayList<OpaqueComponentCandidate>()
        for ((packedPosition, components) in data) {
            if (key == null) {
                for (component in components.values) {
                    candidates.add(
                        OpaqueComponentCandidate(
                            packedPosition,
                            component.key,
                            component
                        )
                    )
                }
            } else {
                val component = components[key] ?: continue
                candidates.add(
                    OpaqueComponentCandidate(
                        packedPosition,
                        component.key,
                        component
                    )
                )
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
        return data[candidate.packedPosition]?.get(candidate.key) ===
            candidate.expectedComponent
    }

    fun clear() {
        data.clear()
    }
}
