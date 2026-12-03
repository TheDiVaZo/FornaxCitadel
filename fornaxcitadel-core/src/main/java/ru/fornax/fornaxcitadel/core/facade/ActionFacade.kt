package ru.fornax.fornaxcitadel.core.facade

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher
import ru.fornax.fornaxcitadel.core.systems.dispatcher.EventPublisher
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Executor
import ru.fornax.fornaxcitadel.core.util.Key
import java.util.logging.Logger

/**
 * Entry point for gameplay actions requested by players or other sources on the owning game thread.
 * The declared source type selects the handlers and executor for each action.
 * Addons can also use [CitadelFacade] directly to read or edit reinforcements.
 */
class ActionFacade(private val publisher: EventPublisher<Any>, private val logger: Logger) {
    private val dispatchers = mutableMapOf<Class<*>, Dispatcher<*>>()

    constructor(publisher: EventPublisher<Any>) : this(publisher, Logger.getLogger(ActionFacade::class.java.name))

    fun <S : Any> execute(sourceType: Class<S>, source: S, action: Action): Dispatcher.DispatchResult =
        dispatcher(sourceType)?.dispatch(source, action) ?: Dispatcher.DispatchResult.Failed.NO_FOUND_EXECUTOR

    /** One executor per source type and exact action class. A duplicate logs a warning and keeps the first executor. */
    fun <S : Any, A : Action> registerExecutor(sourceType: Class<S>, actionClass: Class<A>, executor: Executor<S, A>) {
        if (!dispatcherForRegistration(sourceType).registerExecutor(actionClass, executor)) {
            logger.warning("Skipped duplicate executor for source=${sourceType.name}, action=${actionClass.name}")
        }
    }

    fun <S : Any> unregisterExecutor(sourceType: Class<S>, actionClass: Class<out Action>) {
        val dispatcher = dispatchers[sourceType] ?: return
        dispatcher.unregisterExecutor(actionClass)
        if (dispatcher.isEmpty) dispatchers.remove(sourceType)
    }

    /**
     * Handlers may be registered before an executor and also match subclasses of the action class.
     * A duplicate key for a source type logs a warning and keeps the first handler.
     */
    fun <S : Any, A : Action> registerHandler(
        sourceType: Class<S>, key: Key, actionClass: Class<A>, handler: ActionHandler<S, A>
    ) {
        if (!dispatcherForRegistration(sourceType).registerHandler(key, actionClass, handler)) {
            logger.warning("Skipped duplicate handler for source=${sourceType.name}, action=${actionClass.name}, key=$key")
        }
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
}
