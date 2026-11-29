package ru.fornax.fornaxcitadel.core.storage

/** Accessed under the coordinator's state lock. A ticket follows the same data through unload. */
internal class DirtyChunkQueue {
    private class Ticket(val number: Long, val source: ChunkDirtyState)

    private val waiting = LinkedHashMap<ChunkSlot, Ticket>()
    var lastTicket = 0L
        private set

    fun refresh(slot: ChunkSlot) {
        val source = slot.pendingUnloadSave?.dirtyState ?: slot.chunk?.dirtyState?.takeIf { it.isDirty }
        if (slot.reservedAutosave !== source) slot.reservedAutosave = null
        if (waiting[slot]?.source === source) return

        waiting.remove(slot)
        if (source != null && slot.reservedAutosave !== source) {
            waiting[slot] = Ticket(++lastTicket, source)
        }
    }

    fun hasCandidate(boundary: Long): Boolean =
        waiting.values.firstOrNull()?.let { it.number <= boundary } ?: false

    fun reserveNext(boundary: Long): ChunkSlot? {
        val entries = waiting.entries.iterator()
        if (!entries.hasNext()) return null
        val (slot, ticket) = entries.next()
        if (ticket.number > boundary) return null
        entries.remove()
        slot.reservedAutosave = ticket.source
        return slot
    }
}
