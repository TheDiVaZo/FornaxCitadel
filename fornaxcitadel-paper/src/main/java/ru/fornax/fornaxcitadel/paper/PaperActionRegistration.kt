package ru.fornax.fornaxcitadel.paper

import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.facade.withActionRegistrations
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.systems.dispatcher.NamedSource
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.acid.AcidAction
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.action.OwnerActionValidator
import ru.fornax.fornaxcitadel.paper.config.PaperMessages
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidActionHandler
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidExecutor
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidService
import ru.fornax.fornaxcitadel.paper.modules.dismantle.PaperDismantleService
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleExecutor
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionSource
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionSourceValidator
import ru.fornax.fornaxcitadel.paper.modules.health.PaperDamageValidator
import ru.fornax.fornaxcitadel.paper.modules.permission.PaperPermissionValidator
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperPlacementService
import ru.fornax.fornaxcitadel.paper.modules.repair.PaperRepairService
import ru.fornax.fornaxcitadel.paper.modules.upgrade.PaperUpgradeService
import ru.fornax.fornaxcitadel.paper.modules.validation.PaperActionStateValidator

internal class PaperActionRegistration(
    plugin: Plugin,
    private val messages: PaperMessages,
    private val actions: ActionFacade,
    private val core: CoreGameplay,
    citadels: CitadelFacade,
    private val placement: PaperPlacementService,
    private val dismantle: PaperDismantleService,
    private val repair: PaperRepairService,
    private val upgrade: PaperUpgradeService,
    acid: AcidService?,
    creativeModeEnabled: Boolean
) {
    private val state = PaperActionStateValidator()
    private val damage = PaperDamageValidator(creativeModeEnabled)
    private val permission = PaperPermissionValidator(core.healthFacade)
    private val owner = OwnerActionValidator(plugin.server, citadels)
    private val acidHandler = AcidActionHandler(plugin.server, citadels, messages)
    private val acidExecutor = acid?.let { AcidExecutor(it, messages) }

    fun register() = withActionRegistrations(actions) {
        val player = Player::class.java
        registerCommonActions(player)
        core.registerActions(actions, player, ::reportDenial, ::reportSuccess,
            onDamageRemoved = { source, _ -> messages.sendActionFeedback(source, "breaking.removed") }) { it.uniqueId }
        actions.registerHandler(player, Key("paper", "player_permission"), CitadelAction::class.java) { source, action ->
            permission.handle(source, action).also {
                if (it == Result.DENY) messages.sendActionFeedback(source, "commands.no-permission")
            }
        }
        registerRule(player, "dismantle_owner", DismantleAction::class.java, owner::handle)
        registerRule(player, "repair_owner", RepairAction::class.java, owner::handle)
        registerRule(player, "upgrade_owner", UpgradeAction::class.java, owner::handle)
        actions.registerExecutor(player, DismantleAction::class.java, DismantleExecutor(dismantle, messages))
        actions.registerExecutor(player, RepairAction::class.java) { source, action ->
            repair.repair(source, action).also { ok ->
                messages.sendActionFeedback(source, if (ok) "repair.success" else "repair.denied")
            }
        }
        actions.registerExecutor(player, UpgradeAction::class.java) { source, action ->
            upgrade.upgrade(source, action).also { ok ->
                messages.sendActionFeedback(source, if (ok) "upgrade.success" else "upgrade.denied")
            }
        }

        val explosion = ExplosionSource::class.java
        registerCommonActions(explosion)
        core.registerActions(actions, explosion) { null }
        actions.registerHandler(explosion, Key("paper", "explosion_world"), DamageAction::class.java, ExplosionSourceValidator())

        registerCommonActions(SystemSource::class.java)
        core.registerSystemActions(actions)
        registerCommonActions(NamedSource::class.java)
        core.registerActions(actions, NamedSource::class.java) { it.actorId }
    }

    private fun <S : Any> registerCommonActions(sourceType: Class<S>) {
        registerRule(sourceType, "state", CitadelAction::class.java, state::handle)
        registerRule(sourceType, "block_list", CitadelAction::class.java, placement.blockList::handle)
        registerRule(sourceType, "damage", DamageAction::class.java, damage::handle)
        if (acidExecutor != null) {
            actions.registerHandler(sourceType, Key("paper", "acid"), AcidAction::class.java, acidHandler::handle)
            actions.registerExecutor(sourceType, AcidAction::class.java, acidExecutor::execute)
        }
    }

    private fun <S : Any, A : Action> registerRule(
        sourceType: Class<S>, key: String, type: Class<A>, evaluate: (S, A) -> Result
    ) {
        actions.registerHandler(sourceType, Key("paper", key), type) { source, action ->
            evaluate(source, action).also { if (it == Result.DENY && source is Player) reportDenial(source, action) }
        }
    }

    private fun reportDenial(player: Player, action: Action) {
        val key = when (action) {
            is PlaceAction -> "placement.denied"
            is DamageAction -> "breaking.denied"
            is RepairAction -> "repair.denied"
            is UpgradeAction -> "upgrade.denied"
            is DismantleAction -> "commands.dismantle.denied"
            is RemoveAction -> "commands.remove.denied"
            else -> return
        }
        messages.sendActionFeedback(player, key)
    }

    private fun reportSuccess(player: Player, action: Action) {
        val key = when (action) {
            is PlaceAction -> "placement.success"
            is RemoveAction -> "commands.remove.success"
            is DamageAction -> "breaking.damaged"
            else -> return
        }
        messages.sendActionFeedback(player, key)
    }
}
