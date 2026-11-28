package ru.fornax.fornaxcitadel.paper.modules.explosion

import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.modules.health.DamageAction

/** Source-to-target checks belong to the damage request, since the source has no target of its own. */
internal class ExplosionSourceValidator : ActionHandler<ExplosionSource, DamageAction> {

    override fun handle(source: ExplosionSource, action: DamageAction): Result {
        return if (source.position.worldId == action.position.world) Result.ABSTAIN
        else Result.DENY
    }
}
