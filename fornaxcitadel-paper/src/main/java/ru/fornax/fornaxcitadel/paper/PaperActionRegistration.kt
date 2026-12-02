package ru.fornax.fornaxcitadel.paper

import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.facade.withActionRegistrations
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Executor
import ru.fornax.fornaxcitadel.core.systems.dispatcher.NamedSource
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.health.HealthService.DamageResult
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.paper.action.OwnerActionValidator
import ru.fornax.fornaxcitadel.paper.config.PaperMessages
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionSource
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderContext
import ru.fornax.fornaxcitadel.paper.modules.placeholder.denialContext
import ru.fornax.fornaxcitadel.paper.modules.placeholder.snapshotAt

/** Installs common rules before source-specific handlers, in module registration order. */
internal class PaperActionRegistration(
    private val actions: ActionFacade,
    private val messages: PaperMessages,
    private val core: CoreGameplay,
    private val citadels: CitadelFacade,
    private val placeholders: CitadelPlaceholderService,
    private val owner: OwnerActionValidator
) {
    private val common = mutableListOf<(Class<out Any>) -> Unit>()
    private val playerRegistrations = mutableListOf<(ActionFacade) -> Unit>()
    private val explosionRegistrations = mutableListOf<(ActionFacade) -> Unit>()

    fun commonActions(install: (Class<out Any>) -> Unit) {
        common.add(install)
    }

    fun playerActions(install: (ActionFacade) -> Unit) {
        playerRegistrations.add(install)
    }

    fun explosionActions(install: (ActionFacade) -> Unit) {
        explosionRegistrations.add(install)
    }

    fun <A : Action> commonRule(key: String, type: Class<A>, evaluate: (Any, A) -> Result) {
        commonActions { source -> actions.registerRule(source, key, type, evaluate) }
    }

    fun <A : CitadelAction> playerActionWithOwnerRule(key: String, type: Class<A>, executor: Executor<Player, A>) {
        playerActions { facade ->
            facade.registerRule(Player::class.java, key, type, owner::handle)
            facade.registerExecutor(Player::class.java, type, executor)
        }
    }

    fun install() = withActionRegistrations(actions) {
        val playerType = Player::class.java
        common.forEach { it(playerType) }
        actions.registerExecutor(playerType, PlaceAction::class.java, ::place)
        actions.registerExecutor(playerType, RemoveAction::class.java, ::remove)
        actions.registerExecutor(playerType, DamageAction::class.java, ::damage)
        playerRegistrations.forEach { it(actions) }

        val explosionType = ExplosionSource::class.java
        common.forEach { it(explosionType) }
        core.registerActions(actions, explosionType) { null }
        explosionRegistrations.forEach { it(actions) }

        common.forEach { it(SystemSource::class.java) }
        core.registerSystemActions(actions)
        common.forEach { it(NamedSource::class.java) }
        core.registerActions(actions, NamedSource::class.java) { it.actorId }
    }

    private fun <S : Any, A : Action> ActionFacade.registerRule(
        sourceType: Class<S>, key: String, type: Class<A>, evaluate: (S, A) -> Result
    ) {
        registerHandler(sourceType, Key("paper", key), type) { source, action ->
            evaluate(source, action).also {
                if (it == Result.DENY && source is Player) deny(source, action)
            }
        }
    }

    private fun deny(player: Player, action: Action) =
        messages.reportActionDenial(player, action) { placeholders.denialContext(action, citadels) }

    private fun place(player: Player, action: PlaceAction): Boolean {
        val placed = core.place.place(action, player.uniqueId)
        if (placed) {
            messages.sendActionFeedback(player, "placement.success") {
                PlaceholderContext(type = placeholders.snapshotAt(citadels, action.position))
            }
        } else deny(player, action)
        return placed
    }

    private fun remove(player: Player, action: RemoveAction): Boolean {
        val target = citadels.findAvailableProtecting(action.position)
        val context = messages.contextFor(player, "breaking.removed") { PlaceholderContext(type = target?.let(placeholders::snapshot)) }
        val removed = target != null && core.remove.remove(target)
        if (removed) messages.sendActionFeedback(player, "breaking.removed", context)
        else deny(player, action)
        return removed
    }

    private fun damage(player: Player, action: DamageAction): Boolean {
        // Removal expires the handle, so preserve the type before applying the hit.
        val removedContext = messages.contextFor(player, "breaking.removed") {
            val before = placeholders.snapshotAt(citadels, action.position)
            val type = if (action.mode == DamageAction.Mode.DAMAGE) before?.copy(health = 0.0, maturationHealth = 0.0) else before
            PlaceholderContext(type = type)
        }
        val result = core.health.applyDamage(player, action)
        when (result) {
            DamageResult.DAMAGED -> messages.sendActionFeedback(player, "breaking.damaged") {
                PlaceholderContext(type = placeholders.snapshotAt(citadels, action.position))
            }
            DamageResult.REMOVED -> messages.sendActionFeedback(player, "breaking.removed", removedContext)
            DamageResult.FAILED -> deny(player, action)
        }
        return result != DamageResult.FAILED
    }
}
