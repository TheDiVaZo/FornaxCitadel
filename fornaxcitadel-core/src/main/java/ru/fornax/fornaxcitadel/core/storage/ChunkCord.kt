package ru.fornax.fornaxcitadel.core.storage

import ru.fornax.fornaxcitadel.core.component.Component
import ru.fornax.fornaxcitadel.core.component.ComponentType
import ru.fornax.fornaxcitadel.core.component.OpaqueComponent
import ru.fornax.fornaxcitadel.core.util.Key

/** Must only be applied to the ChunkCord from which it was captured. */
internal class OpaqueComponentCandidate internal constructor(
    val packedPosition: Int,
    val key: Key,
    component: OpaqueComponent
) {
    internal val expectedComponent = component

    fun toSnapshot(): ComponentSnapshot {
        return ComponentSnapshot(key, expectedComponent.payloadData)
    }
}

class ChunkCord(val location: WXZCord) {
    companion object {
        internal const val MIN_Y = -64
        internal const val WORLD_HEIGHT = 384
        internal const val CHUNK_SIZE = 16
        internal const val POSITION_COUNT = CHUNK_SIZE * CHUNK_SIZE * WORLD_HEIGHT
        internal const val MAX_PACKED_POSITION = POSITION_COUNT - 1

        private const val LOCAL_COORDINATE_MASK = CHUNK_SIZE - 1
        private const val Z_SHIFT = 4
        private const val Y_SHIFT = 8

        internal fun packPosition(
            locX: Int,
            y: Int,
            locZ: Int
        ): Int {
            require(locX in 0 until CHUNK_SIZE) { "Invalid local x: $locX" }
            require(locZ in 0 until CHUNK_SIZE) { "Invalid local z: $locZ" }
            require(y in MIN_Y until (MIN_Y + WORLD_HEIGHT)) {
                "Invalid y: $y"
            }

            return ((y - MIN_Y) shl Y_SHIFT) or
                (locZ shl Z_SHIFT) or
                locX
        }

        internal fun unpackX(packedPosition: Int): Int {
            requireValidPackedPosition(packedPosition)
            return packedPosition and LOCAL_COORDINATE_MASK
        }

        internal fun unpackY(packedPosition: Int): Int {
            requireValidPackedPosition(packedPosition)
            return (packedPosition ushr Y_SHIFT) + MIN_Y
        }

        internal fun unpackZ(packedPosition: Int): Int {
            requireValidPackedPosition(packedPosition)
            return (packedPosition ushr Z_SHIFT) and LOCAL_COORDINATE_MASK
        }

        internal fun requireValidYRange(y: Int, yDelta: Int) {
            require(y in MIN_Y until (MIN_Y + WORLD_HEIGHT)) { "Invalid y: $y" }
            require(yDelta >= 0) { "Invalid yDelta: $yDelta" }
        }

        private fun requireValidPackedPosition(packedPosition: Int) {
            require(packedPosition in 0..MAX_PACKED_POSITION) {
                "Invalid packed position: $packedPosition"
            }
        }
    }

    internal val dirtyState = ChunkDirtyState()
    /** Installed and called on the owner thread while this instance is published in storage. */
    internal var onDirtyStateChanged: (() -> Unit)? = null

    private val citadels = CitadelsData()
    private val components = ComponentsData()
    private val opaqueComponents = OpaqueComponentsData()

    val size: Int
        get() = citadels.size

    val isEmpty: Boolean
        get() = size == 0

    val isDirty: Boolean
        get() = dirtyState.isDirty

    /** Call on the owning thread after changing a component's fields directly. */
    fun markDirty() {
        if (dirtyState.markDirty()) onDirtyStateChanged?.invoke()
    }

    /** Marks the current contents clean without saving them. */
    fun resetDirty() {
        dirtyState.resetDirty()
        onDirtyStateChanged?.invoke()
    }

    fun getCitadel(
        locX: Int,
        y: Int,
        locZ: Int
    ): CitadelEntity? {
        return citadels.getCitadel(locX, y, locZ)
    }

    fun putCitadel(
        locX: Int,
        y: Int,
        locZ: Int
    ): CitadelEntity {
        val packedPosition = packPosition(locX, y, locZ)
        check(citadels.getCitadel(locX, y, locZ) == null) {
            "Citadel position is already occupied: [$locX, $y, $locZ]"
        }

        val entity = CitadelEntity(packedPosition)
        citadels.putCitadel(locX, y, locZ, entity)
        markDirty()
        return entity
    }

    fun removeCitadel(
        locX: Int,
        y: Int,
        locZ: Int
    ): CitadelEntity? {
        val packedPosition = packPosition(locX, y, locZ)
        val removed = citadels.removeCitadel(locX, y, locZ) ?: return null
        removeAllComponentsAt(packedPosition)
        markDirty()
        return removed
    }

    /** Validates all component store slots before publishing the new entity and its data. */
    internal fun replaceCitadel(
        locX: Int, y: Int, locZ: Int,
        decoded: List<Pair<ComponentType<Component<*>>, Component<*>>>,
        opaque: List<OpaqueComponent>
    ) {
        val packed = packPosition(locX, y, locZ)
        for ((type, component) in decoded) {
            require(type.componentClass.isInstance(component))
            components.getComponent(packed, type) // Checks compatibility with the chunk's type registry.
        }
        val entity = CitadelEntity(packed)
        if (citadels.removeCitadel(locX, y, locZ) != null) {
            components.removeAllComponents(packed)
            opaqueComponents.removeAll(packed)
        }
        citadels.putCitadel(locX, y, locZ, entity)
        for ((type, component) in decoded) components.putComponent(packed, entity, type, component)
        for (component in opaque) opaqueComponents.put(packed, component)
        markDirty()
    }

    fun forEachCitadel(
        action: (
            x: Int,
            y: Int,
            z: Int,
            entity: CitadelEntity
        ) -> Unit
    ) {
        citadels.forEachCitadel(action)
    }

    /**
     * Visits existing entities in ascending Y within the inclusive [minY]..[maxY] range.
     * The range is clipped to storage bounds; entirely outside ranges produce no callbacks.
     * Empty height groups, planes and rows are skipped. Coordinates are local X/Z and global Y.
     * Do not add, remove or replace citadels/components, or unload the chunk, during iteration.
     */
    fun forEachCitadelInYRange(
        minY: Int,
        maxY: Int,
        action: (x: Int, y: Int, z: Int, entity: CitadelEntity) -> Unit
    ) {
        require(minY <= maxY) { "Minimum height $minY exceeds maximum height $maxY" }
        val firstY = maxOf(minY, MIN_Y)
        val lastY = minOf(maxY, MIN_Y + WORLD_HEIGHT - 1)
        if (firstY > lastY) return
        citadels.forEachCitadelInYRange(firstY, lastY, action)
    }

    fun <T : Component<*>> getComponent(
        entity: CitadelEntity,
        type: ComponentType<T>
    ): T? {
        val packedPosition = requireCurrentPosition(entity)
        return components.getComponent(packedPosition, type)
    }

    fun <T : Component<*>> putComponent(
        entity: CitadelEntity,
        type: ComponentType<T>,
        component: T
    ): T? {
        val packedPosition = requireCurrentPosition(entity)
        val previous = components.putComponent(
            packedPosition,
            entity,
            type,
            component
        )
        opaqueComponents.remove(packedPosition, type.key)
        markDirty()
        return previous
    }

    fun <T : Component<*>> removeComponent(
        entity: CitadelEntity,
        type: ComponentType<T>
    ): T? {
        val packedPosition = requireCurrentPosition(entity)
        val removed = components.removeComponent(packedPosition, type)
        val removedOpaque = opaqueComponents.remove(packedPosition, type.key)
        if (removed != null || removedOpaque != null) markDirty()
        return removed
    }

    fun removeAllComponents(entity: CitadelEntity) {
        val packedPosition = requireCurrentPosition(entity)
        removeAllComponentsAt(packedPosition)
    }

    fun forEachComponent(
        entity: CitadelEntity,
        action: (ComponentType<*>, Component<*>) -> Unit
    ) {
        val packedPosition = requireCurrentPosition(entity)
        components.forEachComponent(packedPosition, action)
    }

    fun <T : Component<*>> forEachComponentOfType(
        type: ComponentType<T>,
        action: (CitadelEntity, T) -> Unit
    ) {
        components.forEachOfType(type, action)
    }

    /**
     * Visits components on layers `y, y - 1, y + 1, ...` within [yDelta] blocks, inclusively.
     * [y] must be a valid storage height and [yDelta] nonnegative. The range is clipped to
     * the storage bounds. Do not structurally modify the chunk during iteration.
     * Reading does not mark dirty; call [markDirty] after mutating a component's fields.
     */
    fun <T : Component<*>> forEachComponentOfType(
        type: ComponentType<T>,
        y: Int,
        yDelta: Int,
        action: (CitadelEntity, T) -> Unit
    ) {
        citadels.forEachCitadel(y, yDelta) { entity ->
            val component = components.getComponent(entity.packedPosition, type)
                ?: return@forEachCitadel
            action(entity, component)
        }
    }

    internal fun putOpaqueComponent(
        entity: CitadelEntity,
        component: OpaqueComponent
    ): OpaqueComponent? {
        val packedPosition = requireCurrentPosition(entity)
        val previous = opaqueComponents.put(packedPosition, component)
        markDirty()
        return previous
    }

    internal fun forEachOpaqueComponent(
        entity: CitadelEntity,
        action: (OpaqueComponent) -> Unit
    ) {
        val packedPosition = requireCurrentPosition(entity)
        opaqueComponents.forEach(packedPosition, action)
    }

    internal fun captureOpaqueComponents(
        key: Key? = null
    ): List<OpaqueComponentCandidate> {
        return opaqueComponents.capture(key)
    }

    internal fun isOpaqueComponentCurrent(
        candidate: OpaqueComponentCandidate
    ): Boolean {
        return citadels.getPacked(candidate.packedPosition) != null &&
            opaqueComponents.isCurrent(candidate)
    }

    internal fun replaceOpaqueComponent(
        candidate: OpaqueComponentCandidate,
        type: ComponentType<out Component<*>>,
        component: Component<*>
    ): Boolean {
        require(candidate.key == type.key) {
            "Opaque key ${candidate.key} does not match component type ${type.key}"
        }

        val entity = citadels.getPacked(candidate.packedPosition) ?: return false
        if (!opaqueComponents.isCurrent(candidate)) return false

        putUntypedComponent(entity, type, component)
        return true
    }

    fun clear() {
        if (isEmpty) return
        opaqueComponents.clear()
        components.clear()
        citadels.clear()
        markDirty()
    }

    private fun requireCurrentPosition(entity: CitadelEntity): Int {
        val packedPosition = entity.packedPosition
        check(citadels.getPacked(packedPosition) === entity) {
            "Citadel ${entity.id} is not present in this chunk"
        }
        return packedPosition
    }

    private fun removeAllComponentsAt(packedPosition: Int) {
        val removed = components.removeAllComponents(packedPosition)
        val removedOpaque = opaqueComponents.removeAll(packedPosition)
        if (removed || removedOpaque) markDirty()
    }

    @Suppress("UNCHECKED_CAST")
    private fun putUntypedComponent(
        entity: CitadelEntity,
        type: ComponentType<out Component<*>>,
        component: Component<*>
    ) {
        putComponent(
            entity,
            type as ComponentType<Component<*>>,
            component
        )
    }
}
