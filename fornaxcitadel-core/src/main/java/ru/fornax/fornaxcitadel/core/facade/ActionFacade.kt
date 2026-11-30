package ru.fornax.fornaxcitadel.core.facade

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher
import ru.fornax.fornaxcitadel.core.systems.dispatcher.EventPublisher
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Executor
import ru.fornax.fornaxcitadel.core.util.Key

/**
 * Entry point for gameplay actions requested by players or other sources on the owning game thread.
 * The declared source type selects the handlers and executor for each action.
 * Addons can also use [CitadelFacade] directly to read or edit reinforcements.
 */
class ActionFacade(private val publisher: EventPublisher<Any>) {
    private val dispatchers = mutableMapOf<Class<*>, Dispatcher<*>>()
    private var registrationUndo: MutableList<() -> Unit>? = null

    fun <S : Any> execute(sourceType: Class<S>, source: S, action: Action): Dispatcher.DispatchResult =
        dispatcher(sourceType)?.dispatch(source, action) ?: Dispatcher.DispatchResult.Failed.NO_FOUND_EXECUTOR

    /** One executor per source type and exact action class. A conflict preserves the current executor. */
    fun <S : Any, A : Action> registerExecutor(sourceType: Class<S>, actionClass: Class<A>, executor: Executor<S, A>) {
        dispatcherForRegistration(sourceType).registerExecutor(actionClass, executor)
        registrationUndo?.add { unregisterExecutor(sourceType, actionClass) }
    }

    fun <S : Any> unregisterExecutor(sourceType: Class<S>, actionClass: Class<out Action>) {
        val dispatcher = dispatchers[sourceType] ?: return
        dispatcher.unregisterExecutor(actionClass)
        if (dispatcher.isEmpty) dispatchers.remove(sourceType)
    }

    /** Handlers may be registered before an executor and also match subclasses of the action class. */
    fun <S : Any, A : Action> registerHandler(
        sourceType: Class<S>, key: Key, actionClass: Class<A>, handler: ActionHandler<S, A>
    ) {
        dispatcherForRegistration(sourceType).registerHandler(key, actionClass, handler)
        registrationUndo?.add { unregisterHandler(sourceType, key) }
    }

    fun <S : Any> unregisterHandler(sourceType: Class<S>, key: Key) {
        val dispatcher = dispatchers[sourceType] ?: return
        dispatcher.unregisterHandler(key)
        if (dispatcher.isEmpty) dispatchers.remove(sourceType)
    }

    // Entries are created only by dispatcherForRegistration with the same class token.
    @Suppress("UNCHECKED_CAST")
    private fun <S : Any> dispatcher(sourceType: Class<S>): Dispatcher<S>? = dispatchers[sourceType] as Dispatcher<S>?

    private fun <S : Any> dispatcherForRegistration(sourceType: Class<S>): Dispatcher<S> =
        dispatcher(sourceType) ?: Dispatcher<S>(publisher).also { dispatchers[sourceType] = it }

    internal fun install(registrations: () -> Unit) {
        val parent = registrationUndo
        val undo = mutableListOf<() -> Unit>()
        registrationUndo = undo
        try {
            registrations()
            parent?.addAll(undo)
        } catch (failure: Throwable) {
            for (remove in undo.asReversed()) remove()
            throw failure
        } finally {
            registrationUndo = parent
        }
    }
}

/** Groups handler and executor additions during startup. A failed installation undoes its own additions. */
@JvmSynthetic
fun withActionRegistrations(actions: ActionFacade, registrations: () -> Unit) = actions.install(registrations)
