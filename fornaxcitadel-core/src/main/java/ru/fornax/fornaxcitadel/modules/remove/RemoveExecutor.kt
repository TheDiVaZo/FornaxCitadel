package ru.fornax.fornaxcitadel.modules.remove

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Executor

internal class RemoveExecutor<S : Any>(
    private val service: RemoveService,
    private val report: (S, RemoveAction, Boolean) -> Unit
) : Executor<S, RemoveAction> {
    override fun execute(source: S, action: RemoveAction): Boolean {
        val removed = service.request(action)
        report(source, action, removed)
        return removed
    }
}
