package ru.fornax.fornaxcitadel.modules.upgrade

import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key

/** Changes a reinforcement to the requested definition. */
class UpgradeAction(
    override val position: CitadelPosition,
    val definitionKey: Key
) : CitadelAction {
    override val key: Key get() = KEY

    companion object {
        @JvmField val KEY = Key("citadel", "upgrade")
    }
}
