package ru.fornax.fornaxcitadel.paper.modules.placement

import org.bukkit.Material
import org.bukkit.block.Block
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.facade.ReadableCitadelFacade
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService

/** Place and upgrade use the material of the responsible block, including for multipart targets. */
internal fun Material.isReinforceable(): Boolean =
    isBlock && isSolid && this != Material.PISTON && this != Material.STICKY_PISTON &&
        this != Material.PISTON_HEAD && this != Material.MOVING_PISTON

internal fun BlockFinderService.isReinforceable(position: Position): Boolean =
    isPrimaryThread && findLoadedWorldBlock(position)?.type?.isReinforceable() == true

internal fun BlockFinderService.findLoadedPlacementBlock(target: Position, citadels: ReadableCitadelFacade?): Block? {
    if (!isPrimaryThread) return null
    val position = try {
        citadels?.getResponsiblePosition(target) ?: target
    } catch (_: CitadelResolutionUnavailableException) {
        return null
    }
    return findLoadedWorldBlock(position)
}
