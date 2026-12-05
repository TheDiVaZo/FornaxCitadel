package ru.fornax.fornaxcitadel.paper.modules.permission

import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinitionRegistry
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.config.MessageRender

/** Checks player permission nodes; other sources are left to other authorizers. */
class PaperPermissionValidator private constructor(
    private val definitions: CitadelDefinitionRegistry,
    private val messages: MessageRender?
) : ActionHandler<Player, CitadelAction> {

    constructor(definitions: CitadelDefinitionRegistry) : this(definitions, null)

    override fun handle(source: Player, action: CitadelAction): Result {
        val allowed = when (action) {
            is PlaceAction -> source.hasPermission(definitions.find(action.definitionKey)?.permission ?: PLACE)
            is UpgradeAction -> {
                val permission = definitions.find(action.definitionKey)?.permission
                if (permission != null) source.hasPermission(permission)
                else source.hasPermission(PLACE) && source.hasPermission(REPAIR)
            }
            is RepairAction -> source.hasPermission(REPAIR)
            is DamageAction -> source.hasPermission("fornaxcitadel.damage")
            is DismantleAction -> source.hasPermission("fornaxcitadel.dismantle")
            is RemoveAction -> false // Only administrators can remove a reinforcement this way.
            else -> return Result.ABSTAIN
        }
        if (!allowed && !source.hasPermission("fornaxcitadel.admin")) {
            messages?.sendActionFeedback(source, "commands.no-permission")
            return Result.DENY
        }
        return if (action is PlaceAction || action is RemoveAction) Result.GRANT else Result.ABSTAIN
    }

    companion object {
        private const val PLACE = "fornaxcitadel.place"
        private const val REPAIR = "fornaxcitadel.repair"

        internal fun register(actions: ActionFacade, definitions: CitadelDefinitionRegistry, messages: MessageRender) {
            val validator = PaperPermissionValidator(definitions, messages)
            actions.registerHandler(
                Player::class.java, Key("paper", "player_permission"), CitadelAction::class.java, validator
            )
        }
    }
}
