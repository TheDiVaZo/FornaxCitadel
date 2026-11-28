package ru.fornax.fornaxcitadel.modules.place

import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinitionRegistry
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import java.util.UUID

/** Creates an authorized reinforcement at its current, available position. */
class PlaceService @JvmOverloads constructor(
    private val definitions: CitadelDefinitionRegistry,
    private val citadels: CitadelFacade,
    private val canReinforce: (CitadelPosition) -> Boolean = { true }
) {
    fun place(action: PlaceAction, ownerId: UUID?): Boolean {
        val definition = definitions.find(action.definitionKey) ?: return false
        citadels.createCitadel(action.position, canReinforce) { draft ->
            ownerId?.let { draft.addComponent(CitadelOwner::class.java, CitadelOwner(it)) }
            definition.initialize(draft)
        } ?: return false
        return true
    }
}
