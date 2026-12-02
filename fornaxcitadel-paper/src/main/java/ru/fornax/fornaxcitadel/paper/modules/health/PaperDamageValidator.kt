package ru.fornax.fornaxcitadel.paper.modules.health

import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import org.bukkit.entity.Player
import org.bukkit.GameMode
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.paper.PaperModuleRegistration

/** Allows ordinary damage and restricts direct destruction to creative players. */
class PaperDamageValidator(private val creativeModeEnabled: Boolean) : ActionHandler<Any, DamageAction> {

    override fun handle(source: Any, action: DamageAction): Result {
        if (action.mode != DamageAction.Mode.DESTROY) return Result.GRANT
        return if (creativeModeEnabled && source is Player && source.gameMode == GameMode.CREATIVE) Result.GRANT
        else Result.DENY
    }

    companion object {
        internal fun register(registration: PaperModuleRegistration) {
            val validator = PaperDamageValidator(registration.settings.playerDamage.creativeModeEnabled)
            registration.actionRegistration.commonRule("damage", DamageAction::class.java, validator::handle)
        }
    }
}
