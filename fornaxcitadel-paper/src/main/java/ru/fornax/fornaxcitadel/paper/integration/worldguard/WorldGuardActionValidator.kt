package ru.fornax.fornaxcitadel.paper.integration.worldguard

import com.sk89q.worldedit.bukkit.BukkitAdapter
import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldguard.WorldGuard
import com.sk89q.worldguard.bukkit.WorldGuardPlugin
import com.sk89q.worldguard.protection.ApplicableRegionSet
import com.sk89q.worldguard.protection.FlagValueCalculator
import com.sk89q.worldguard.protection.association.RegionAssociable
import com.sk89q.worldguard.protection.flags.StateFlag
import com.sk89q.worldguard.protection.regions.ProtectedRegion
import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.facade.ReadableCitadelFacade
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction

internal class WorldGuardActionValidator(
    private val citadels: ReadableCitadelFacade,
    private val regionAccess: (player: Player, position: Position, placing: Boolean) -> Result
) : ActionHandler<Player, CitadelAction> {
    constructor(reinforceFlag: StateFlag, citadels: ReadableCitadelFacade) :
        this(citadels, { player, position, placing -> queryWorldGuard(player, position, placing, reinforceFlag) })

    override fun handle(source: Player, action: CitadelAction): Result {
        val placing = action is PlaceAction
        if (!placing && action !is DismantleAction && action !is RepairAction && action !is UpgradeAction) return Result.ABSTAIN
        if (!source.server.isPrimaryThread) return Result.DENY
        val position = try {
            if (placing) citadels.getResponsiblePosition(action.position)
            else citadels.findProtecting(action.position)?.position ?: return Result.DENY
        } catch (_: CitadelResolutionUnavailableException) {
            return Result.DENY
        }
        return regionAccess(source, position, placing)
    }
}

private fun queryWorldGuard(player: Player, position: Position, placing: Boolean, reinforceFlag: StateFlag): Result {
    val world = player.server.getWorld(position.world) ?: return Result.DENY
    val worldEditWorld = BukkitAdapter.adapt(world)
    val platform = WorldGuard.getInstance().platform
    if (!platform.globalStateManager.get(worldEditWorld).useRegions) return Result.ABSTAIN
    val manager = platform.regionContainer.get(worldEditWorld) ?: return Result.DENY
    val regions = manager.getApplicableRegions(BlockVector3.at(position.x, position.y, position.z))
    val subject = WorldGuardPlugin.inst().wrapPlayer(player)
    return validateWorldGuardRegions(placing, subject, regions, manager.getRegion(ProtectedRegion.GLOBAL_REGION), reinforceFlag)
}

internal fun validateWorldGuardRegions(
    placing: Boolean,
    player: RegionAssociable,
    regions: ApplicableRegionSet,
    globalRegion: ProtectedRegion?,
    reinforceFlag: StateFlag
): Result {
    if (placing && !regions.testState(player, reinforceFlag)) return Result.DENY

    // RegionManager returns local regions in WorldGuard's priority and inheritance order.
    // Its result iterator omits __global__, which the membership calculator handles separately.
    val membership = FlagValueCalculator(regions.toList(), globalRegion).getMembership(player)
    return when (membership) {
        FlagValueCalculator.Result.NO_REGIONS -> Result.ABSTAIN
        FlagValueCalculator.Result.SUCCESS -> Result.GRANT
        FlagValueCalculator.Result.FAIL -> Result.DENY
    }
}
