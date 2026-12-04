package ru.fornax.fornaxcitadel.paper.modules.repair

import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinitionRegistry
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.facade.HealthFacade
import ru.fornax.fornaxcitadel.core.lifecycle.LifecycleService
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.paper.PaperActionRegistration
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.material.consumeOneFromMainHand
import ru.fornax.fornaxcitadel.paper.material.hasMaterial
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderContext
import ru.fornax.fornaxcitadel.paper.modules.placeholder.denialContext
import ru.fornax.fornaxcitadel.paper.modules.placeholder.snapshotAt

/** Restores an authorized, owned reinforcement to its current maximum health. */
class PaperRepairService(
    private val blockFinder: BlockFinderService,
    private val citadels: CitadelFacade,
    private val health: HealthFacade,
    private val definitions: CitadelDefinitionRegistry,
    private val materials: MaterialRegistry
) : LifecycleService {
    private var enabled = false
    override fun enable() {
        enabled = true
    }

    override fun disable() {
        enabled = false
    }

    /** Applies an authorized request to the live reinforcement. */
    fun repair(player: Player, action: RepairAction): Boolean {
        if (!enabled || !blockFinder.isPrimaryThread) return false
        val citadel = citadels.findAvailableProtecting(action.position) ?: return false
        if (citadel.getComponent(CitadelOwner::class.java) == null) return false
        val block = blockFinder.findLoadedWorldBlock(action.position) ?: return false
        if (block.isEmpty) return false
        val currentHealth = citadel.getComponent(Health::class.java)?.health ?: return false
        if (!currentHealth.isFinite() || currentHealth < 0.0) return false
        val maximum = health.maxHealth(citadel) ?: return false
        if (currentHealth >= maximum) return false
        val itemKey = definitions.itemKey(citadel) ?: return false
        val held = player.inventory.itemInMainHand
        if (!held.hasMaterial() || materials.getTypeOrNull(held)?.getKey() != itemKey) return false

        if (!citadel.editComponent(Health::class.java) { it.health = maximum }) return false
        player.consumeOneFromMainHand(held)
        return true
    }

    companion object {
        internal fun register(
            blockFinder: BlockFinderService,
            citadels: CitadelFacade,
            health: HealthFacade,
            definitions: CitadelDefinitionRegistry,
            materials: MaterialRegistry,
            messages: MessageRender,
            placeholders: CitadelPlaceholderService,
            actionRegistration: PaperActionRegistration
        ): PaperRepairService {
            val service = PaperRepairService(blockFinder, citadels, health, definitions, materials)
            actionRegistration.playerActionWithOwnerRule("repair_owner", RepairAction::class.java) { source, action ->
                val success = service.repair(source, action)
                if (success) {
                    messages.sendActionFeedback(source, "repair.success") {
                        PlaceholderContext(type = placeholders.snapshotAt(citadels, action.position))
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
