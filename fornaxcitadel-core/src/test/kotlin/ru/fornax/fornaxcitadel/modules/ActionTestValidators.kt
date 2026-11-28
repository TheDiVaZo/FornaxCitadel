package ru.fornax.fornaxcitadel.modules

import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.facade.ReadableHandle
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction

internal fun <S : Any> ActionFacade.validateDamage(
    sourceType: Class<S>,
    citadels: CitadelFacade,
    definitionKey: Key? = null,
    mode: DamageAction.Mode = DamageAction.Mode.DAMAGE,
    allowed: (S, ReadableHandle) -> Boolean = { _, _ -> true }
) {
    val key = Key("test", "damage_${mode.name.lowercase()}_${definitionKey?.key ?: "all"}")
    registerHandler(sourceType, key, DamageAction::class.java) { source, action ->
        if (action.mode != mode) return@registerHandler Result.ABSTAIN
        val target = citadels.findAvailableProtecting(action.position) ?: return@registerHandler Result.ABSTAIN
        if (definitionKey != null && target.getComponent(CitadelKind::class.java)?.definitionKey != definitionKey) {
            return@registerHandler Result.ABSTAIN
        }
        if (allowed(source, target)) Result.GRANT else Result.DENY
    }
}

internal fun <S : Any> ActionFacade.validateRemoval(
    sourceType: Class<S>,
    citadels: CitadelFacade,
    allowed: (S, ReadableHandle) -> Boolean = { _, _ -> true }
) {
    registerHandler(sourceType, Key("test", "remove"), RemoveAction::class.java) { source, action ->
        val target = citadels.findAvailableProtecting(action.position) ?: return@registerHandler Result.ABSTAIN
        if (allowed(source, target)) Result.GRANT else Result.DENY
    }
}
