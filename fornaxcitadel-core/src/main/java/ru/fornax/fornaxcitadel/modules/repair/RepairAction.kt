package ru.fornax.fornaxcitadel.modules.repair

import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key

/** Requests repair of a reinforcement. */
class RepairAction(override val position: CitadelPosition) : CitadelAction {
    override val key: Key get() = KEY

    companion object {
        @JvmField val KEY = Key("citadel", "repair")
    }
}
