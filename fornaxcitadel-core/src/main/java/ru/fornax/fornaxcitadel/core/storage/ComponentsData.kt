package ru.fornax.fornaxcitadel.core.storage

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap
import ru.fornax.fornaxcitadel.core.component.Component
import ru.fornax.fornaxcitadel.core.component.ComponentType
import ru.fornax.fornaxcitadel.core.component.TypeManager
import java.util.ArrayList

internal class ComponentsData {

    private class ComponentsStore<T : Component<*>>(
        val type: ComponentType<T>
    ) {
        private val owners = ArrayList<CitadelEntity>()
        private val components = ArrayList<T>()
        private val indices = Int2IntOpenHashMap().apply {
            defaultReturnValue(MISSING_INDEX)
        }

        val isEmpty: Boolean
            get() = components.isEmpty()

        private fun indexOf(packedPosition: Int): Int {
            return indices.get(packedPosition)
        }

        fun get(packedPosition: Int): T? {
            val index = indexOf(packedPosition)
            if (index == MISSING_INDEX) return null

            return components[index]
        }

        fun put(
            packedPosition: Int,
            entity: CitadelEntity,
            component: T
        ): T? {
            val index = indexOf(packedPosition)

            if (index != MISSING_INDEX) {
                return components.set(index, component)
            }

            indices.put(packedPosition, components.size)
            owners.add(entity)
            components.add(component)

            return null
        }

        fun remove(packedPosition: Int): T? {
            val index = indexOf(packedPosition)
            if (index == MISSING_INDEX) return null

            val last = components.lastIndex

            val removed = components[index]
            indices.remove(packedPosition)

            // Swap-remove
            if (index != last) {
                val movedEntity = owners[last]

                owners[index] = movedEntity
                components[index] = components[last]
                indices.put(movedEntity.packedPosition, index)
            }

            owners.removeAt(last)
            components.removeAt(last)

            return removed
        }

        private companion object {
            const val MISSING_INDEX = -1
        }

        fun forEach(
            action: (CitadelEntity, T) -> Unit
        ) {
            for (i in components.indices) {
                action(owners[i], components[i])
            }
        }
    }

    private val componentsType: Array<ComponentsStore<*>?> =
        arrayOfNulls(TypeManager.MAX_COMPONENT_COUNT)

    @Suppress("UNCHECKED_CAST")
    private fun <T : Component<*>> getStore(
        type: ComponentType<T>
    ): ComponentsStore<T>? {
        require(type.id.toInt() in componentsType.indices)

        val store = componentsType[type.id.toInt()] ?: return null

        check(store.type === type) {
            "Component type index ${type.id.toInt()} is already occupied"
        }

        return store as ComponentsStore<T>
    }

    private fun <T : Component<*>> getOrCreateStore(
        type: ComponentType<T>
    ): ComponentsStore<T> {
        return getStore(type)
            ?: ComponentsStore(type).also {
                componentsType[type.id.toInt()] = it
            }
    }

    fun <T : Component<*>> getComponent(
        packedPosition: Int,
        type: ComponentType<T>
    ): T? {
        return getStore(type)?.get(packedPosition)
    }

    fun <T : Component<*>> putComponent(
        packedPosition: Int,
        entity: CitadelEntity,
        type: ComponentType<T>,
        component: T
    ): T? {
        require(type.componentClass.isInstance(component)) {
            "Component ${component.javaClass.name} does not match type ${type.componentClass.name}"
        }

        return getOrCreateStore(type).put(
            packedPosition,
            entity,
            component
        )
    }

    fun <T : Component<*>> removeComponent(
        packedPosition: Int,
        type: ComponentType<T>
    ): T? {
        val store = getStore(type) ?: return null
        val removed = store.remove(packedPosition)

        if (store.isEmpty) {
            componentsType[type.id.toInt()] = null
        }

        return removed
    }

    fun removeAllComponents(packedPosition: Int): Boolean {
        var removed = false
        for (i in componentsType.indices) {
            val store = componentsType[i] ?: continue

            if (store.remove(packedPosition) != null) removed = true

            if (store.isEmpty) {
                componentsType[i] = null
            }
        }
        return removed
    }

    fun forEachComponent(
        packedPosition: Int,
        action: (ComponentType<*>, Component<*>) -> Unit
    ) {
        for (store in componentsType) {
            if (store == null) continue

            val component = store.get(packedPosition) ?: continue
            action(store.type, component)
        }
    }

    fun <T : Component<*>> forEachOfType(
        type: ComponentType<T>,
        action: (CitadelEntity, T) -> Unit
    ) {
        getStore(type)?.forEach(action)
    }

    fun clear() {
        componentsType.fill(null)
    }
}
