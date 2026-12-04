package ru.fornax.fornaxcitadel.paper.modules.dismantle

import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinitionRegistry
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.facade.HealthFacade
import ru.fornax.fornaxcitadel.core.lifecycle.LifecycleService
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.paper.PaperActionRegistration
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService
import java.util.logging.Level
import kotlin.random.Random

/** Removes an authorized reinforcement and optionally refunds its material, preserving the block. */
class PaperDismantleService @JvmOverloads constructor(
    private val plugin: Plugin,
    private val citadels: CitadelFacade,
    private val health: HealthFacade,
    private val definitions: CitadelDefinitionRegistry,
    materials: MaterialRegistry,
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

    /** Checks the live target and prepares its refund before removing the reinforcement. */
    fun dismantle(action: DismantleAction): Boolean {
        if (!enabled || !plugin.server.isPrimaryThread) return false
        val position = action.position
        val citadel = citadels.findAvailableProtecting(position) ?: return false
        if (citadel.getComponent(CitadelOwner::class.java) == null) return false
        val block = blockFinder.findLoadedWorldBlock(position) ?: return false
        if (block.isEmpty) return false
        val healthComponent = citadel.getComponent(Health::class.java)
        val maximum = health.maxHealth(citadel)
        val refundChance = refunds.chance(healthComponent == null || maximum != null && healthComponent.health >= maximum)
        val itemKey = definitions.itemKey(citadel)
        val refund = try {
            refunds.create(itemKey, refundChance)
        } catch (failure: Exception) {
            plugin.logger.log(Level.WARNING, "Could not create dismantling refund for $itemKey", failure)
            return false
        }
        val dropLocation = block.location.add(0.5, 0.5, 0.5)
        if (!citadels.removeCitadel(citadel)) return false
        if (refund != null && refunds.shouldDrop(refundChance)) {
            block.world.dropItemNaturally(dropLocation, refund)
        }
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
            actionRegistration: PaperActionRegistration,
            random: () -> Double = { Random.nextDouble() }
        ): PaperDismantleService {
            val service = PaperDismantleService(
                plugin, citadels, health, definitions, materials, blockFinder, settings, random
            )
            actionRegistration.playerActionWithOwnerRule(
                "dismantle_owner", DismantleAction::class.java, DismantleExecutor(service, messages)
            )
            return service
        }
    }
}
