package ru.fornax.fornaxcitadel.modules.dismantle

import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key

/** Requests dismantling of a reinforcement. */
class DismantleAction(override val position: CitadelPosition) : CitadelAction {
    override val key: Key get() = KEY

    companion object {
        @JvmField val KEY = Key("citadel", "dismantle")
    }
}
