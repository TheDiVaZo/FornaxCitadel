package ru.fornax.fornaxcitadel.modules.remove

import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key

/** Requests administrative removal of a reinforcement. */
class RemoveAction(override val position: CitadelPosition) : CitadelAction {
    override val key: Key get() = KEY

    companion object {
        @JvmField val KEY = Key("citadel", "remove")
    }
}
