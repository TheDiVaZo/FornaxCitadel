package ru.fornax.fornaxcitadel.modules.dismantle

import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key

/** Requests dismantling of a reinforcement. */
class DismantleAction(override val position: Position) : CitadelAction {
    override val key: Key get() = KEY

    companion object {
        @JvmField val KEY = Key("citadel", "dismantle")
    }
}
