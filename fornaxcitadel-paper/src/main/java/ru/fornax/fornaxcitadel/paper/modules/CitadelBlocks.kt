package ru.fornax.fornaxcitadel.paper.modules

import org.bukkit.FluidCollisionMode
import org.bukkit.block.Block
import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.facade.ReadableCitadelFacade
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException

/** Outside core's coordinate bounds no citadel can exist, so vanilla behavior stays available. */
internal fun Block.supportsCitadelData(): Boolean =
    Position.isSupported(x, y, z)

internal fun Player.targetCitadelPosition(): Position? {
    val block = getTargetBlockExact(6, FluidCollisionMode.NEVER) ?: return null
    return if (block.supportsCitadelData()) Position(block.world.uid, block.x, block.y, block.z) else null
}

/** Protect unavailable chunk data until it can be loaded without losing reinforcement. */
internal fun ReadableCitadelFacade.isProtected(block: Block): Boolean {
    if (!block.supportsCitadelData()) return false
    return try {
        findProtecting(Position(block.world.uid, block.x, block.y, block.z)) != null
    } catch (_: CitadelResolutionUnavailableException) {
        true
    }
}
