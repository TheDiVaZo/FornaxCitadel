package ru.fornax.fornaxcitadel.core.systems.dispatcher

import ru.fornax.fornaxcitadel.core.util.Key

class HandlerCoordinator<S> {
    private val handlers = mutableMapOf<Key, RegisteredHandler<out Action>>()
    private var checking = false

    fun <A : Action> register(key: Key, actionClass: Class<A>, handler: ActionHandler<S, A>) {
        if (checking) throw IllegalStateException("Handler already checked")
        if (handlers.containsKey(key)) throw IllegalStateException("Handler key $key already registered")
        handlers[key] = RegisteredHandler(actionClass, handler)
    }

    fun unregister(key: Key) {
        if (checking) throw IllegalStateException("Handler already checked")
        handlers.remove(key)
    }

    fun handle(source: S, action: Action): ActionHandler.Result {
        if (checking) throw IllegalStateException("Handler already checked")
        checking=true

        var granted = false

        try {
            for (handler in handlers.values) {
                when (handler.handle(source, action)) {
                    ActionHandler.Result.DENY -> return ActionHandler.Result.DENY
                    ActionHandler.Result.GRANT -> granted = true
                    ActionHandler.Result.ABSTAIN -> continue
                }
            }
        } finally {
            checking = false
        }

        return if (granted) ActionHandler.Result.GRANT else ActionHandler.Result.ABSTAIN
    }

    private inner class RegisteredHandler<A : Action>(
        val actionClass: Class<A>,
        val handler: ActionHandler<S, A>
    ) {
        fun handle(source: S, action: Action): ActionHandler.Result {
            if (!actionClass.isInstance(action)) {
                return ActionHandler.Result.ABSTAIN
            }

            return handler.handle(source, actionClass.cast(action))
        }
    }
}