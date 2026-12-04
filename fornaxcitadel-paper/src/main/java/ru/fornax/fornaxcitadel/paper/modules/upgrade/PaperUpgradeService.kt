package ru.fornax.fornaxcitadel.paper.modules.upgrade

import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinitionRegistry
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.facade.HealthFacade
import ru.fornax.fornaxcitadel.core.lifecycle.LifecycleService
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.PaperActionRegistration
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.material.consumeOneFromMainHand
import ru.fornax.fornaxcitadel.paper.material.hasMaterial
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService
import ru.fornax.fornaxcitadel.paper.modules.breaking.citadelPosition
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleSettings
import ru.fornax.fornaxcitadel.paper.modules.dismantle.ReinforcementRefunds
import ru.fornax.fornaxcitadel.paper.modules.placement.findLoadedPlacementBlock
import ru.fornax.fornaxcitadel.paper.modules.placement.isReinforceable
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderContext
import ru.fornax.fornaxcitadel.paper.modules.placeholder.denialContext
import ru.fornax.fornaxcitadel.paper.modules.placeholder.snapshotAt
import java.util.logging.Level
import kotlin.random.Random

/** Upgrades a live entity in place; neither dismantles it nor emits a separate placement action. */
class PaperUpgradeService @JvmOverloads constructor(
    private val plugin: Plugin,
    private val citadels: CitadelFacade,
    private val definitions: CitadelDefinitionRegistry,
    private val health: HealthFacade,
    private val materials: MaterialRegistry,
    private val blockFinder: BlockFinderService,
    settings: DismantleSettings = DismantleSettings(),
    random: () -> Double = { Random.nextDouble() }
) : LifecycleService {
    private val refunds = ReinforcementRefunds(materials, settings, random)
    private var enabled = false

    internal fun updateSettings(settings: DismantleSettings) {
        refunds.settings = settings
    }

    override fun enable() {
        enabled = true
    }

    override fun disable() {
        enabled = false
    }

    /** Applies an authorized request to the live reinforcement. */
    fun upgrade(player: Player, action: UpgradeAction): Boolean {
        if (!enabled || !plugin.server.isPrimaryThread) return false
        val citadel = citadels.findAvailableProtecting(action.position) ?: return false
        if (citadel.getComponent(CitadelOwner::class.java) == null) return false
        val oldLevel = definitions.level(citadel) ?: return false
        val destination = definitions.find(action.definitionKey) ?: return false
        val newLevel = destination.level ?: return false
        if (newLevel <= oldLevel) return false
        val itemKey = destination.itemKey ?: return false
        val held = player.inventory.itemInMainHand
        if (!held.hasMaterial()) return false

        val responsible = blockFinder.findLoadedPlacementBlock(action.position, citadels) ?: return false
        if (!responsible.type.isReinforceable()) return false
        val responsiblePosition = responsible.citadelPosition()
        if (action.position != responsiblePosition && blockFinder.findLoadedWorldBlock(action.position)?.isEmpty != false) return false
        val oldMaximum = health.maxHealth(citadel)
        val block = if (citadel.position == responsiblePosition) responsible
            else blockFinder.findLoadedWorldBlock(citadel.position)?.takeUnless { it.isEmpty } ?: return false
        if (materials.getTypeOrNull(held)?.getKey() != itemKey) return false
        val currentHealth = health.currentHealth(citadel)
        val refundChance = refunds.chance(
            currentHealth != null && currentHealth.isFinite() && oldMaximum != null && currentHealth >= oldMaximum)
        val refund = try {
            refunds.create(definitions.itemKey(citadel), refundChance)
        } catch (failure: Exception) {
            plugin.logger.log(Level.WARNING, "Could not create upgrade refund at ${citadel.position}", failure)
            return false
        }
        val dropRefund = refund != null && refunds.shouldDrop(refundChance)

        destination.update(citadel)
        player.consumeOneFromMainHand(held)
        if (dropRefund) block.world.dropItemNaturally(block.location.add(0.5, 0.5, 0.5), checkNotNull(refund))
        return true
    }

    companion object {
        internal fun register(
            plugin: Plugin,
            citadels: CitadelFacade,
            health: HealthFacade,
            definitions: CitadelDefinitionRegistry,
            materials: MaterialRegistry,
            blockFinder: BlockFinderService,
            settings: DismantleSettings,
            messages: MessageRender,
            placeholders: CitadelPlaceholderService,
            actionRegistration: PaperActionRegistration,
            random: () -> Double = { Random.nextDouble() }
        ): PaperUpgradeService {
            val service = PaperUpgradeService(
                plugin, citadels, definitions, health, materials, blockFinder, settings, random
            )
            actionRegistration.playerActionWithOwnerRule("upgrade_owner", UpgradeAction::class.java) { source, action ->
                val oldContext = messages.contextFor(source, "upgrade.success") {
                    PlaceholderContext(oldType = placeholders.snapshotAt(citadels, action.position))
                }
                val success = service.upgrade(source, action)
                if (success) {
                    messages.sendActionFeedback(source, "upgrade.success") {
                        PlaceholderContext(type = placeholders.snapshotAt(citadels, action.position), oldType = oldContext?.oldType)
                    }
                } else messages.reportActionDenial(source, action) {
                    placeholders.denialContext(action, citadels)
                }
                success
            }
            return service
        }
    }
}
