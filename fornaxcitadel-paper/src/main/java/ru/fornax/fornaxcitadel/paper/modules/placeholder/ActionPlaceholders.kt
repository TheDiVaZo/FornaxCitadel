package ru.fornax.fornaxcitadel.paper.modules.placeholder

import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction

internal fun CitadelPlaceholderService.snapshotAt(citadels: CitadelFacade, position: Position): CitadelPlaceholderSnapshot? =
    citadels.findAvailableProtecting(position)?.let(::snapshot)

internal fun CitadelPlaceholderService.denialContext(action: Action, citadels: CitadelFacade): PlaceholderContext? =
    when (action) {
        is PlaceAction -> PlaceholderContext(type = snapshot(action.definitionKey))
        is UpgradeAction -> PlaceholderContext(type = snapshot(action.definitionKey), oldType = snapshotAt(citadels, action.position))
        is RepairAction -> snapshotAt(citadels, action.position)?.let { PlaceholderContext(type = it, oldType = it) }
        else -> null
    }
