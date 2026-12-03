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
import ru.fornax.fornaxcitadel.paper.config.MessageRender

/** Checks player permission nodes; other sources are left to other authorizers. */
class PaperPermissionValidator private constructor(
    private val health: HealthFacade,
    private val messages: MessageRender?
) : ActionHandler<Player, CitadelAction> {

    constructor(health: HealthFacade) : this(health, null)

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
            return deny(player)
        }
        if (action is UpgradeAction && !admin && !player.hasPermission("fornaxcitadel.place")) {
            return deny(player)
        }
        val destination = when (action) {
            is PlaceAction -> action.definitionKey
            is UpgradeAction -> action.definitionKey
            else -> null
        }
        if (destination != null && health.isInvulnerable(destination) && !admin) {
            return deny(player)
        }
        return if (action is DamageAction || action is DismantleAction || action is RepairAction || action is UpgradeAction) Result.ABSTAIN
        else Result.GRANT
    }

    private fun deny(player: Player): Result {
        messages?.sendActionFeedback(player, "commands.no-permission")
        return Result.DENY
    }

    companion object {
        internal fun register(registration: PaperModuleRegistration) {
            val validator = PaperPermissionValidator(registration.core.healthFacade, registration.messages)
            registration.actions.registerHandler(
                Player::class.java, Key("paper", "player_permission"), CitadelAction::class.java, validator
            )
        }
    }
}
