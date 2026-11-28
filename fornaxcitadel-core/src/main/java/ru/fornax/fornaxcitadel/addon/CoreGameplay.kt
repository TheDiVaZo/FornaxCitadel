package ru.fornax.fornaxcitadel.addon

import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinition
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinitionRegistry
import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.facade.HealthFacade
import ru.fornax.fornaxcitadel.core.facade.MaturationFacade
import ru.fornax.fornaxcitadel.core.facade.withActionRegistrations
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.modules.health.HealthService
import ru.fornax.fornaxcitadel.modules.health.HealthService.DamageResult
import ru.fornax.fornaxcitadel.modules.health.MaturationService
import ru.fornax.fornaxcitadel.modules.health.Maturing
import ru.fornax.fornaxcitadel.modules.health.MaturingDamageModifier
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.place.PlaceExecutor
import ru.fornax.fornaxcitadel.modules.place.PlaceService
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveExecutor
import ru.fornax.fornaxcitadel.modules.remove.RemoveService
import java.util.UUID

/** Registers the persisted core types at construction, before the first chunk is loaded. */
class CoreGameplay @JvmOverloads constructor(
    citadelFacade: CitadelFacade,
    canReinforce: (CitadelPosition) -> Boolean = { true }
) {
    val definitions = CitadelDefinitionRegistry()

    val place = PlaceService(definitions, citadelFacade, canReinforce)
    val remove = RemoveService(citadelFacade)
    val health = HealthService(citadelFacade)
    val maturation = MaturationService()
    val healthFacade = HealthFacade(health)
    val maturationFacade = MaturationFacade(maturation)

    init {
        citadelFacade.registerComponent(CitadelKind.KEY, CitadelKind::class.java)
        citadelFacade.registerComponent(CitadelOwner.KEY, CitadelOwner::class.java)
        citadelFacade.registerComponent(Health.KEY, Health::class.java)
        citadelFacade.registerComponent(Maturing.KEY, Maturing::class.java)
        health.registerFirstModifier(MaturingDamageModifier(maturation))
    }

    /** Installs the core executors for one source type. */
    fun <S : Any> registerActions(
        actions: ActionFacade,
        sourceType: Class<S>,
        onDeny: (S, Action) -> Unit = { _, _ -> },
        ownerId: (S) -> UUID?
    ) = registerActions(actions, sourceType, onDeny, { _, _ -> }, { _, _ -> }, ownerId)

    /** Reports each executor outcome to the source before the dispatcher publishes successful actions. */
    fun <S : Any> registerActions(
        actions: ActionFacade,
        sourceType: Class<S>,
        onDeny: (S, Action) -> Unit,
        onSuccess: (S, Action) -> Unit,
        onDamageRemoved: (S, DamageAction) -> Unit,
        ownerId: (S) -> UUID?
    ) = withActionRegistrations(actions) {
        fun report(source: S, action: Action, success: Boolean) {
            if (success) onSuccess(source, action) else onDeny(source, action)
        }
        actions.registerExecutor(sourceType, PlaceAction::class.java, PlaceExecutor(place, ownerId, ::report))
        actions.registerExecutor(sourceType, RemoveAction::class.java, RemoveExecutor(remove, ::report))
        actions.registerExecutor(sourceType, DamageAction::class.java) { source, action ->
            val result = health.applyDamage(source, action)
            when (result) {
                DamageResult.DAMAGED -> onSuccess(source, action)
                DamageResult.REMOVED -> onDamageRemoved(source, action)
                DamageResult.FAILED -> onDeny(source, action)
            }
            result != DamageResult.FAILED
        }
    }

    fun registerSystemActions(actions: ActionFacade) = withActionRegistrations(actions) {
        registerActions(actions, SystemSource::class.java) { null }
        actions.registerHandler(SystemSource::class.java, SYSTEM_PLACE_RULE, PlaceAction::class.java) { _, _ -> Result.GRANT }
    }

    /** Registers the initial components of a citadel type before its chunks are loaded. */
    fun registerDefinition(definition: CitadelDefinition) {
        require(definitions.find(definition.key) == null) { "Citadel definition already registered: ${definition.key}" }
        definitions.register(definition)
    }

    private companion object {
        val SYSTEM_PLACE_RULE = Key("citadel", "system_place")
    }
}
