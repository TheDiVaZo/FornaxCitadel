package ru.fornax.fornaxcitadel.paper.modules.validation

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import org.bukkit.entity.Player
import org.bukkit.GameMode
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.PaperModuleRegistration

/** Restricts which players may act and which actions may target another world. */
class PaperActionStateValidator private constructor(
    private val deny: (Any, Action) -> Result
) : ActionHandler<Any, CitadelAction> {
    constructor() : this({ _, _ -> Result.DENY })

    override fun handle(source: Any, action: CitadelAction): Result {
        if (action !is PlaceAction && action !is DamageAction && action !is RemoveAction &&
            action !is DismantleAction && action !is RepairAction && action !is UpgradeAction) {
            return Result.ABSTAIN
        }
        val player = source as? Player
        if (player != null && (!player.isOnline || player.gameMode == GameMode.SPECTATOR)) {
            return deny(source, action)
        }
        val position = action.position
        val requiresPlayerBlock = action is DismantleAction || action is RepairAction || action is UpgradeAction
        if (requiresPlayerBlock && (player == null || player.world.uid != position.world)) {
            return deny(source, action)
        }
        return Result.ABSTAIN
    }

    companion object {
        internal fun register(registration: PaperModuleRegistration) {
            val validator = PaperActionStateValidator(registration.actionRegistration::deny)
            registration.actionRegistration.commonRule("state", CitadelAction::class.java, validator)
        }
    }
}
