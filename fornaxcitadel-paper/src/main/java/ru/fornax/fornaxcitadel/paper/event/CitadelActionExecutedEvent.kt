package ru.fornax.fornaxcitadel.paper.event

import org.bukkit.event.Event
import org.bukkit.event.HandlerList
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.EventPublisher

/** A synchronous notification after the executor has committed the action successfully. */
class CitadelActionExecutedEvent(val source: Any, val action: Action) : Event() {
    override fun getHandlers(): HandlerList = HANDLERS

    companion object {
        private val HANDLERS = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = HANDLERS
    }
}

internal class CitadelActionEventPublisher(private val plugin: Plugin) : EventPublisher<Any> {
    override fun publish(source: Any, action: Action) {
        plugin.server.pluginManager.callEvent(CitadelActionExecutedEvent(source, action))
    }
}
