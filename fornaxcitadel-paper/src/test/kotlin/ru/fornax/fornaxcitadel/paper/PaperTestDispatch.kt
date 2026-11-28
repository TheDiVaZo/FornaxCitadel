package ru.fornax.fornaxcitadel.paper

import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher
import ru.fornax.fornaxcitadel.core.systems.dispatcher.NamedSource
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.paper.event.CitadelActionExecutedEvent
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionSource
import java.util.UUID

internal fun ActionFacade.runAction(source: Any, action: Action): Dispatcher.DispatchResult = when (source) {
    is Player -> execute(Player::class.java, source, action)
    is ExplosionSource -> execute(ExplosionSource::class.java, source, action)
    is SystemSource -> execute(SystemSource::class.java, source, action)
    is NamedSource -> execute(NamedSource::class.java, source, action)
    else -> error("No test dispatcher for " + source.javaClass)
}

internal fun <A : Action> ActionFacade.rule(type: Class<A>, vote: (Any, A) -> ActionHandler.Result): AutoCloseable {
    val key = Key("test", UUID.randomUUID().toString())
    fun <S : Any> register(sourceType: Class<S>) {
        registerHandler(sourceType, key, type, ActionHandler(vote))
    }
    register(Player::class.java)
    register(ExplosionSource::class.java)
    register(SystemSource::class.java)
    register(NamedSource::class.java)
    return AutoCloseable {
        unregisterHandler(Player::class.java, key)
        unregisterHandler(ExplosionSource::class.java, key)
        unregisterHandler(SystemSource::class.java, key)
        unregisterHandler(NamedSource::class.java, key)
    }
}

internal fun <A : Action> PaperTestFixture.onExecuted(type: Class<A>, callback: (Any, A) -> Unit) {
    val previous = afterEvent
    afterEvent = { event ->
        previous(event)
        if (event is CitadelActionExecutedEvent && type.isInstance(event.action)) {
            callback(event.source, type.cast(event.action))
        }
    }
}
