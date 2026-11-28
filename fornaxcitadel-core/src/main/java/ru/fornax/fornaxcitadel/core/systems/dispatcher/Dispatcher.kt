package ru.fornax.fornaxcitadel.core.systems.dispatcher

import ru.fornax.fornaxcitadel.core.util.Key

/** Synchronous dispatcher for a single kind of source. Use on the owning game thread. */
class Dispatcher<S : Any> internal constructor(
    private val publisher: EventPublisher<S>
) {

    private val handlers = HandlerCoordinator<S>()
    private val executors = mutableMapOf<Class<out Action>, ExecutorValue<out Action>>()
    internal val isEmpty: Boolean get() = handlers.isEmpty && executors.isEmpty()

    private inner class ExecutorValue<A : Action>(
        private val actionClass: Class<A>,
        private val executor: Executor<S, A>
    ) {
        fun execute(source: S, action: Action): Boolean {
            val castedAction = actionClass.cast(action)
            return executor.execute(source, castedAction)
        }
    }

    internal fun <A : Action> registerHandler(key: Key, actionClass: Class<A>, handler: ActionHandler<S, A>) {
        handlers.register(key, actionClass, handler)
    }

    internal fun unregisterHandler(key: Key) {
        handlers.unregister(key)
    }

    internal fun <A : Action> registerExecutor(
        clazz: Class<A>,
        executor: Executor<S, A>
    ) {
        require(clazz !in executors) { "An executor is already registered for ${clazz.name}" }
        executors[clazz] = ExecutorValue(clazz, executor)
    }

    internal fun unregisterExecutor(clazz: Class<out Action>) {
        executors.remove(clazz)
    }

    internal fun dispatch(source: S, action: Action): DispatchResult {
        val executor = executors[action.javaClass] ?: return DispatchResult.Failed.NO_FOUND_EXECUTOR
        when (handlers.handle(source, action)) {
            ActionHandler.Result.DENY -> return DispatchResult.Failed.DENY
            ActionHandler.Result.ABSTAIN -> return DispatchResult.Failed.ABSTAIN
            ActionHandler.Result.GRANT -> Unit
        }
        if (executor.execute(source, action)) {
            publisher.publish(source, action)
            return DispatchResult.Ok
        } else {
            return DispatchResult.Failed.EXECUTOR_FAILED
        }
    }

    sealed interface DispatchResult {
        val isSuccess: Boolean
            get() = this is Ok
        val isFailure: Boolean
            get() = this is Failed

        data object Ok : DispatchResult
        enum class Failed : DispatchResult {
            NO_FOUND_EXECUTOR,
            DENY,
            ABSTAIN,
            EXECUTOR_FAILED
        }
    }
}
