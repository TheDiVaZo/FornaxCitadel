package ru.fornax.fornaxcitadel.modules.remove

import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelHandle

/**
 * Removes core data after authorization. Minecraft block changes belong to a platform integration.
 * The dispatcher publishes the action event after successful removal.
 */
class RemoveService(private val citadels: CitadelFacade) {
    /** Removes the authorized target if it is still available. */
    fun request(action: RemoveAction): Boolean {
        val citadel = citadels.findAvailableProtecting(action.position) ?: return false
        return remove(citadel)
    }

    /** Removes the reinforcement if the supplied handle is still current. */
    fun remove(citadel: CitadelHandle): Boolean = citadels.removeCitadel(citadel)

    /** Trusted batch completion. Each handle is checked independently; stale handles are skipped. */
    fun removeAll(citadels: Iterable<CitadelHandle>): Int {
        var removed = 0
        for (citadel in citadels) if (remove(citadel)) removed++
        return removed
    }
}
