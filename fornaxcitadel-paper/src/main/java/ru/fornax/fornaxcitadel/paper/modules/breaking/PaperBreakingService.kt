package ru.fornax.fornaxcitadel.paper.modules.breaking

import org.bukkit.GameMode
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.event.HandlerList
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolutionUnavailableException
import ru.fornax.fornaxcitadel.core.lifecycle.LifecycleService
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.paper.PaperModuleRegistration
import ru.fornax.fornaxcitadel.paper.config.PaperMessages
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageModifierService
import ru.fornax.fornaxcitadel.paper.modules.supportsCitadelData
import java.util.logging.Level

/** Submits ordinary mining damage or creative destruction through the shared action pipeline. */
class PaperBreakingService @JvmOverloads constructor(
    private val plugin: Plugin,
    private val actions: ActionFacade,
    private val citadels: CitadelFacade,
    private val damageModifiers: PlayerDamageModifierService = PlayerDamageModifierService(),
    private val messages: PaperMessages = PaperMessages.defaults(),
    private val creativeModeEnabled: Boolean = true
) : LifecycleService {
    private val listener = PaperBreakingListener(this)
    private var enabled = false

    override fun enable() {
        if (enabled) return
        try {
            plugin.server.pluginManager.registerEvents(listener, plugin)
            enabled = true
        } catch (failure: Throwable) {
            HandlerList.unregisterAll(listener)
            throw failure
        }
    }

    override fun disable() {
        if (!enabled) return
        HandlerList.unregisterAll(listener)
        enabled = false
    }

    fun canStartBreaking(player: Player, block: Block): Boolean {
        if (!enabled || !block.supportsCitadelData()) return true
        return try {
            if (!citadels.isChunkLoaded(block.world.uid, block.x shr 4, block.z shr 4)) {
                messages.sendGameplay(player, "breaking.chunk-unavailable")
                return false
            }
            citadels.findProtecting(Position(block.world.uid, block.x, block.y, block.z))
            true
        } catch (_: CitadelResolutionUnavailableException) {
            messages.sendGameplay(player, "breaking.chunk-unavailable")
            false
        } catch (exception: Exception) {
            report(player, "Could not check a citadel breaking attempt", exception)
            false
        }
    }

    /** Cancels the original reinforced break; after removal, Player.breakBlock performs destruction separately. */
    fun breakBlock(player: Player, block: Block): Boolean {
        if (!enabled) return false
        if (!block.supportsCitadelData()) return false
        try {
            if (!citadels.isChunkLoaded(block.world.uid, block.x shr 4, block.z shr 4)) {
                messages.sendGameplay(player, "breaking.chunk-unavailable")
                return true
            }
            val position = Position(block.world.uid, block.x, block.y, block.z)
            val citadel = citadels.findProtecting(position) ?: return false
            val destroy = creativeModeEnabled && player.gameMode == GameMode.CREATIVE
            val mode = if (destroy) DamageAction.Mode.DESTROY else DamageAction.Mode.DAMAGE
            val damage = if (destroy) Double.MAX_VALUE else damageModifiers.getDamage(citadel, player)
            val result = actions.execute(Player::class.java, player, DamageAction(position, damage, mode))
            messages.reportUnhandled(player, result)
            if (result.isSuccess && !citadel.isCurrent) {
                try {
                    if (!block.isEmpty) player.breakBlock(block)
                } catch (failure: Exception) {
                    plugin.logger.log(Level.SEVERE, "Could not break the block after removing its reinforcement", failure)
                }
            }
        } catch (_: CitadelResolutionUnavailableException) {
            messages.sendGameplay(player, "breaking.chunk-unavailable")
        } catch (exception: Exception) {
            report(player, "Could not process a citadel breaking attempt", exception)
        }
        return true
    }

    private fun report(player: Player, message: String, exception: Exception) {
        plugin.logger.log(Level.SEVERE, message, exception)
        messages.sendGameplay(player, "breaking.error")
    }

    companion object {
        internal fun register(
            registration: PaperModuleRegistration, modifiers: PlayerDamageModifierService
        ): PaperBreakingService = registration.manage(PaperBreakingService(
            registration.plugin, registration.actions, registration.citadels, modifiers, registration.messages,
            registration.settings.playerDamage.creativeModeEnabled
        ))
    }
}

internal fun Block.citadelPosition() = Position(world.uid, x, y, z)
