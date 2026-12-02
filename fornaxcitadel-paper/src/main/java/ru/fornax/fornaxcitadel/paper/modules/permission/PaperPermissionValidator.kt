package ru.fornax.fornaxcitadel.paper.modules.permission

import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.facade.HealthFacade
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.PaperModuleRegistration

/** Checks player permission nodes; other sources are left to other authorizers. */
class PaperPermissionValidator(
    private val health: HealthFacade
) : ActionHandler<Player, CitadelAction> {

    override fun handle(source: Player, action: CitadelAction): Result {
        val player = source
        val permission = when (action) {
            is PlaceAction -> "fornaxcitadel.place"
            is DamageAction -> "fornaxcitadel.damage"
            is DismantleAction -> "fornaxcitadel.dismantle"
            is RepairAction -> "fornaxcitadel.repair"
            is UpgradeAction -> "fornaxcitadel.repair"
            is RemoveAction -> "fornaxcitadel.admin"
            else -> return Result.ABSTAIN
        }
        val admin = player.hasPermission("fornaxcitadel.admin")
        if (!admin && !player.hasPermission(permission)) {
            return Result.DENY
        }
        if (action is UpgradeAction && !admin && !player.hasPermission("fornaxcitadel.place")) {
            return Result.DENY
        }
        val destination = when (action) {
            is PlaceAction -> action.definitionKey
            is UpgradeAction -> action.definitionKey
            else -> null
        }
        if (destination != null && health.isInvulnerable(destination) && !admin) {
            return Result.DENY
        }
        return if (action is DamageAction || action is DismantleAction || action is RepairAction || action is UpgradeAction) Result.ABSTAIN
        else Result.GRANT
    }

    companion object {
        internal fun register(registration: PaperModuleRegistration) {
            val validator = PaperPermissionValidator(registration.core.healthFacade)
            val messages = registration.messages
            registration.actionRegistration.playerActions { actions ->
                actions.registerHandler(
                    Player::class.java, Key("paper", "player_permission"), CitadelAction::class.java
                ) { source, action ->
                    val result = validator.handle(source, action)
                    if (result == Result.DENY) messages.sendActionFeedback(source, "commands.no-permission")
                    result
                }
            }
        }
    }
}
