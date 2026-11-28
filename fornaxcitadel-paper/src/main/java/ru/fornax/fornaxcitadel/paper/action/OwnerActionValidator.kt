package ru.fornax.fornaxcitadel.paper.action

import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import org.bukkit.entity.Player
import org.bukkit.Server
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.core.facade.ReadableCitadelFacade
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException

/** Owners and administrators authorize these actions independently of other handlers. */
internal class OwnerActionValidator(
    private val server: Server,
    private val citadels: ReadableCitadelFacade
) : ActionHandler<Player, CitadelAction> {
    override fun handle(source: Player, action: CitadelAction): Result {
        if (source.hasPermission("fornaxcitadel.admin")) return Result.GRANT
        if (!server.isPrimaryThread) return Result.ABSTAIN
        val citadel = try {
            citadels.findProtecting(action.position)
        } catch (_: CitadelResolutionUnavailableException) {
            return Result.ABSTAIN
        }
        val owner = citadel?.getComponent(CitadelOwner::class.java)
        return if (owner?.playerId == source.uniqueId) Result.GRANT else Result.ABSTAIN
    }
}
