package ru.fornax.fornaxcitadel.paper.modules.acid

import org.bukkit.GameMode
import org.bukkit.Server
import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.citadel.isOwnerOrUnowned
import ru.fornax.fornaxcitadel.core.facade.ReadableCitadelFacade
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.modules.acid.AcidAction
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionSource
import java.util.logging.Level

internal class AcidActionHandler(
    private val server: Server,
    private val citadels: ReadableCitadelFacade,
    private val messages: MessageRender
) : ActionHandler<Any, AcidAction> {
    override fun handle(source: Any, action: AcidAction): Result {
        if (source !is Player && source !is ExplosionSource) return Result.GRANT
        if (!server.isPrimaryThread) return Result.ABSTAIN
        val player = source as? Player
        if (player != null && (!player.isOnline || player.gameMode == GameMode.SPECTATOR)) {
            return deny(player, "commands.acid.denied")
        }
        val admin = player?.hasPermission("fornaxcitadel.admin") == true
        if (player != null && !admin && !player.hasPermission("fornaxcitadel.acid")) {
            return deny(player, "commands.no-permission")
        }

        val citadel = try {
            citadels.findProtecting(action.position)
        } catch (_: CitadelResolutionUnavailableException) {
            null
        } catch (failure: Exception) {
            server.logger.log(Level.SEVERE, "Could not resolve acid ownership at ${action.position}", failure)
            return deny(player, "commands.acid.error")
        }
        val targetWorld = citadel?.position?.world ?: action.position.world
        val sourceWorld = player?.world?.uid ?: (source as ExplosionSource).position.worldId
        if (sourceWorld != targetWorld) return deny(player, "commands.acid.denied")
        if (player == null || admin) return Result.GRANT
        if (citadel == null) return Result.ABSTAIN
        return if (citadel.isOwnerOrUnowned(player.uniqueId)) Result.GRANT else deny(player, "commands.acid.not-owner")
    }

    private fun deny(player: Player?, message: String): Result {
        if (player != null) messages.sendActionFeedback(player, message)
        return Result.DENY
    }
}
