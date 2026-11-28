package ru.fornax.fornaxcitadel.modules.place

import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key

/** Places a reinforcement of the requested definition. */
class PlaceAction(
    override val position: CitadelPosition,
    val definitionKey: Key
) : CitadelAction {
    override val key: Key get() = KEY

    companion object {
        @JvmField val KEY = Key("citadel", "place")
    }
}
