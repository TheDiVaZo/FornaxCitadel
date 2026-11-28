package ru.fornax.fornaxcitadel.modules.acid

import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key

/** Activates the acid reinforcement at the target position. */
class AcidAction(override val position: CitadelPosition) : CitadelAction {
    override val key: Key get() = KEY

    companion object {
        @JvmField val KEY = Key("citadel", "acid")
    }
}
