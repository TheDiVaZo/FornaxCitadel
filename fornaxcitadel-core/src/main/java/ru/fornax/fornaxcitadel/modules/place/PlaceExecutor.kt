package ru.fornax.fornaxcitadel.modules.place

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Executor
import java.util.UUID

internal class PlaceExecutor<S : Any>(
    private val service: PlaceService,
    private val ownerId: (S) -> UUID?,
    private val report: (S, PlaceAction, Boolean) -> Unit
) : Executor<S, PlaceAction> {
    override fun execute(source: S, action: PlaceAction): Boolean {
        val placed = service.place(action, ownerId(source))
        report(source, action, placed)
        return placed
    }
}
