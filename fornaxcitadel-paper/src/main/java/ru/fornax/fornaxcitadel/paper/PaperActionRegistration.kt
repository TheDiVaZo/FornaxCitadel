package ru.fornax.fornaxcitadel.paper

import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.withActionRegistrations
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Executor
import ru.fornax.fornaxcitadel.core.systems.dispatcher.NamedSource
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.paper.action.OwnerActionValidator
import ru.fornax.fornaxcitadel.paper.config.PaperMessages
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionSource

/** Installs common rules before source-specific handlers, in module registration order. */
internal class PaperActionRegistration(
    private val actions: ActionFacade,
    private val messages: PaperMessages,
    private val core: CoreGameplay,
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
        commonActions { source -> actions.registerRule(source, key, type, messages, evaluate) }
    }

    fun <A : CitadelAction> playerActionWithOwnerRule(key: String, type: Class<A>, executor: Executor<Player, A>) {
        playerActions { facade ->
            facade.registerRule(Player::class.java, key, type, messages, owner::handle)
            facade.registerExecutor(Player::class.java, type, executor)
        }
    }

    fun install() = withActionRegistrations(actions) {
        val playerType = Player::class.java
        common.forEach { it(playerType) }
        val feedback = messages
        core.registerActions(actions, playerType, feedback::reportActionDenial, feedback::reportSuccess,
            onDamageRemoved = { source, _ -> feedback.sendActionFeedback(source, "breaking.removed") }) { it.uniqueId }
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
}

private fun <S : Any, A : Action> ActionFacade.registerRule(
    sourceType: Class<S>, key: String, type: Class<A>, messages: PaperMessages, evaluate: (S, A) -> Result
) {
    registerHandler(sourceType, Key("paper", key), type) { source, action ->
        evaluate(source, action).also {
            if (it == Result.DENY && source is Player) messages.reportActionDenial(source, action)
        }
    }
}

private fun PaperMessages.reportSuccess(player: Player, action: Action) {
    val key = when (action) {
        is PlaceAction -> "placement.success"
        is RemoveAction -> "commands.remove.success"
        is DamageAction -> "breaking.damaged"
        else -> return
    }
    sendActionFeedback(player, key)
}
