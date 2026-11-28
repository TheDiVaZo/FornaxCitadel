package ru.fornax.fornaxcitadel.paper.modules.placement

import org.bukkit.Server
import org.bukkit.Material
import org.bukkit.block.Block
import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.facade.ReadableCitadelFacade
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException
import ru.fornax.fornaxcitadel.paper.modules.findLoadedBlock

/** Place and upgrade use the material of the responsible block, including for multipart targets. */
internal fun Material.isReinforceable(): Boolean =
    isBlock && isSolid && this != Material.PISTON && this != Material.STICKY_PISTON &&
        this != Material.PISTON_HEAD && this != Material.MOVING_PISTON

internal fun Server.isReinforceable(position: CitadelPosition): Boolean =
    isPrimaryThread && findLoadedBlock(position)?.type?.isReinforceable() == true

internal fun Server.findLoadedPlacementBlock(target: CitadelPosition, citadels: ReadableCitadelFacade?): Block? {
    if (!isPrimaryThread) return null
    val position = try {
        citadels?.getResponsiblePosition(target) ?: target
    } catch (_: CitadelResolutionUnavailableException) {
        return null
    }
    return findLoadedBlock(position)
}
