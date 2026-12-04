package ru.fornax.fornaxcitadel.core.facade

import ru.fornax.fornaxcitadel.core.citadel.CitadelDraft
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.citadel.MutableCitadelDraft
import ru.fornax.fornaxcitadel.core.component.Component
import ru.fornax.fornaxcitadel.core.component.SerializedComponent
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolver
import ru.fornax.fornaxcitadel.core.serialization.validatedComponentList
import ru.fornax.fornaxcitadel.core.util.Key
import java.util.UUID

/**
 * Resolves gameplay positions and gives addons direct read and write access to reinforcements on the owning game thread.
 * For example, an editor can use [replaceExact] to restore a reinforcement during undo.
 * Use [ActionFacade] when requesting a gameplay action on behalf of a player or another source.
 */
class CitadelFacade(
    private val citadelManager: CitadelManager,
    private val resolver: CitadelResolver
) : ReadableCitadelFacade {
    fun <T : Component<*>> registerComponent(key: Key, componentClass: Class<T>) =
        citadelManager.registerComponent(key, componentClass)

    override fun getResponsiblePosition(position: Position): Position {
        requireAvailable(position)
        return resolver.getResponsiblePosition(position).also(::requireAvailable)
    }

    /** Null means no reinforcement; unavailable data is reported separately. */
    override fun findProtecting(position: Position): CitadelHandle? {
        if (!isSupported(position)) return null
        requireAvailable(position)
        return resolver.getProtectionCandidates(position).firstNotNullOfOrNull { candidate ->
            requireAvailable(candidate)
            findExact(candidate)
        }
    }

    /** Returns a current target only when its protection data can be read without loading a chunk. */
    fun findAvailableProtecting(position: Position): CitadelHandle? = try {
        findProtecting(position)
    } catch (_: CitadelResolutionUnavailableException) {
        null
    }

    /** Looks up the stored reinforcement at these exact coordinates. Unavailable positions return null. */
    fun findExact(position: Position): CitadelHandle? {
        if (!isSupported(position)) return null
        return citadelManager.findCitadel(position.world, position.x, position.y, position.z)
    }

    fun isChunkLoaded(world: UUID, chunkX: Int, chunkZ: Int): Boolean =
        citadelManager.isChunkLoaded(world, chunkX, chunkZ)

    override fun forEachCitadel(
        world: UUID,
        chunkX: Int,
        chunkZ: Int,
        minY: Int,
        maxY: Int,
        visit: (ReadableHandle) -> Unit
    ) = citadelManager.forEachCitadel(world, chunkX, chunkZ, minY, maxY, visit)

    /** Checks that the handle identifies a currently loaded entity owned by this facade's manager. */
    fun isCurrent(handle: ReadableHandle): Boolean = citadelManager.isCurrent(handle)

    /** Removes the entity identified by this handle. Returns false for expired or foreign handles. */
    fun removeCitadel(handle: CitadelHandle): Boolean = citadelManager.removeCitadel(handle)

    /**
     * Replaces the reinforcement at these exact coordinates on the owning thread.
     * Null removes it; an empty list creates a reinforcement with no components.
     * Returns true only when the stored contents change. Unavailable positions throw
     * [CitadelResolutionUnavailableException] without loading a chunk.
     */
    fun replaceExact(position: Position, components: List<SerializedComponent>?): Boolean {
        requireAvailable(position)
        return citadelManager.replaceExact(position, components?.let(::validatedComponentList))
    }

    /**
     * Rejects unavailable or protected positions before allocating a draft. The callback runs once
     * at the resolved position and may only fill its draft. It must not mutate the world or storage.
     * Callback/commit failures propagate without publishing a partially initialized reinforcement.
     */
    fun createCitadel(position: Position, fillDraft: (CitadelDraft) -> Unit): CitadelHandle? =
        createCitadel(position, { true }, fillDraft)

    fun createCitadel(position: Position, components: List<SerializedComponent>): CitadelHandle? {
        return createCitadel(position, { true }) { draft ->
            draft.restoreComponents(validatedComponentList(components), citadelManager.typeManager)
        }
    }

    internal fun createCitadel(
        position: Position,
        canReinforce: (Position) -> Boolean,
        fillDraft: (MutableCitadelDraft) -> Unit
    ): CitadelHandle? {
        val responsible = findPlacementPosition(position) ?: return null
        if (!canReinforce(responsible)) return null
        val draft = MutableCitadelDraft(responsible)
        fillDraft(draft)
        // A draft does not reserve storage. Keep the chosen position, but recheck before publishing.
        if (!canCreate(position, responsible)) return null
        if (!citadelManager.createCitadel(draft)) return null
        return checkNotNull(findExact(responsible))
    }

    /** The loaded, unoccupied location where placement at [position] would create a reinforcement. */
    private fun findPlacementPosition(position: Position): Position? {
        val responsible = try {
            getResponsiblePosition(position)
        } catch (_: CitadelResolutionUnavailableException) {
            return null
        }
        return responsible.takeIf { canCreate(position, it) }
    }

    private fun canCreate(source: Position, responsible: Position): Boolean = try {
        requireAvailable(source)
        requireAvailable(responsible)
        findProtecting(source) == null && (source == responsible || findProtecting(responsible) == null)
    } catch (_: CitadelResolutionUnavailableException) {
        false
    }

    private fun requireAvailable(position: Position) {
        if (!isSupported(position) || !isChunkLoaded(position.world, position.x shr 4, position.z shr 4)) {
            throw CitadelResolutionUnavailableException(position)
        }
    }

    private fun isSupported(position: Position): Boolean =
        Position.isSupported(position.x, position.y, position.z)
}
