package ru.fornax.fornaxcitadel.paper

import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.lifecycle.LifecycleService
import ru.fornax.fornaxcitadel.core.systems.observation.ObservationService
import ru.fornax.fornaxcitadel.paper.action.OwnerActionValidator
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.config.ConfigPlugin
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidService
import ru.fornax.fornaxcitadel.paper.modules.breaking.PaperBreakingService
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageModifierService
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleSettings
import ru.fornax.fornaxcitadel.paper.modules.dismantle.PaperDismantleService
import ru.fornax.fornaxcitadel.paper.modules.environment.PaperEnvironmentService
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionPowerSettings
import ru.fornax.fornaxcitadel.paper.modules.explosion.PaperExplosionService
import ru.fornax.fornaxcitadel.paper.modules.health.PaperDamageValidator
import ru.fornax.fornaxcitadel.paper.modules.hpdisplay.CrackHealthObservationSystem
import ru.fornax.fornaxcitadel.paper.modules.permission.PaperPermissionValidator
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperPlacementService
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementSettings
import ru.fornax.fornaxcitadel.paper.modules.repair.PaperRepairService
import ru.fornax.fornaxcitadel.paper.modules.resolver.MaterialPlacementService
import ru.fornax.fornaxcitadel.paper.modules.upgrade.PaperUpgradeService
import ru.fornax.fornaxcitadel.paper.modules.validation.PaperActionStateValidator

/** Registers gameplay actions at construction and manages the Paper services' lifecycle. */
class PaperGameplay(
    plugin: Plugin,
    settings: ConfigPlugin.Settings,
    messages: MessageRender,
    placeholders: CitadelPlaceholderService,
    actions: ActionFacade,
    citadels: CitadelFacade,
    core: CoreGameplay,
    materials: MaterialRegistry,
    materialPlacement: MaterialPlacementService,
    blockFinder: BlockFinderService,
    observation: ObservationService<Player>
) {
    val placement: PaperPlacementService
    val dismantle: PaperDismantleService
    val repair: PaperRepairService
    val upgrade: PaperUpgradeService
    /** Register modifiers for ordinary player damage on the main thread. */
    val playerDamage: PlayerDamageModifierService
    val acid: AcidService
    private val explosion: PaperExplosionService
    private val services: List<LifecycleService>

    init {
        val actionRegistration = PaperActionRegistration(
            actions, messages, core, citadels, placeholders, OwnerActionValidator(plugin.server, citadels)
        )
        val health = core.healthFacade
        val definitions = core.definitions
        val creativeModeEnabled = settings.playerDamage.creativeModeEnabled

        PaperActionStateValidator.register(actionRegistration)
        placement = PaperPlacementService.register(
            plugin, actions, citadels, health, definitions, materials, blockFinder,
            settings.placement, messages, actionRegistration
        )
        PaperDamageValidator.register(actionRegistration, creativeModeEnabled)
        PaperPermissionValidator.register(actions, definitions, messages)
        dismantle = PaperDismantleService.register(
            plugin, citadels, health, definitions, materials, blockFinder, settings.dismantle, messages, actionRegistration
        )
        repair = PaperRepairService.register(
            blockFinder, citadels, health, definitions, materials, messages, placeholders, actionRegistration
        )
        upgrade = PaperUpgradeService.register(
            plugin, citadels, health, definitions, materials, blockFinder, settings.dismantle,
            messages, placeholders, actionRegistration
        )
        playerDamage = PlayerDamageModifierService.register(settings.playerDamage)
        val breaking = PaperBreakingService(plugin, actions, citadels, playerDamage, messages, creativeModeEnabled)
        acid = AcidService.register(
            plugin, citadels, core.maturationFacade, definitions, materials, materialPlacement,
            blockFinder, settings.acid, actions, actionRegistration, messages
        )
        explosion = PaperExplosionService.register(plugin, actions, citadels, settings.explosionPowers)
        val environment = PaperEnvironmentService(plugin, citadels)
        val healthDisplay = CrackHealthObservationSystem.register(plugin, health, observation)
        actionRegistration.registerBaseActions()

        services = listOf(placement, dismantle, repair, upgrade, breaking, acid, explosion, environment, healthDisplay)
    }

    private enum class State { STOPPED, STARTING, RUNNING, STOPPING }
    private var state = State.STOPPED

    internal fun updateSettings(
        placement: PlacementSettings, dismantle: DismantleSettings, explosionPowers: ExplosionPowerSettings
    ) {
        explosion.updateSettings(explosionPowers)
        this.placement.blockList.updateSettings(placement)
        this.dismantle.updateSettings(dismantle)
        upgrade.updateSettings(dismantle)
    }

    fun onEnable() {
        if (state == State.RUNNING) return
        check(state == State.STOPPED) { "Paper gameplay is changing state" }
        state = State.STARTING
        try {
            for (service in services) service.enable()
            state = State.RUNNING
        } catch (failure: Throwable) {
            stopServices(failure)
            throw failure
        }
    }

    fun onDisable() {
        if (state == State.STOPPED) return
        check(state == State.RUNNING) { "Paper gameplay is changing state" }
        stopServices(null)?.let { throw it }
    }

    private fun stopServices(initialFailure: Throwable?): Throwable? {
        state = State.STOPPING
        var failure = initialFailure
        for (service in services.asReversed()) {
            try {
                service.disable()
            } catch (cleanup: Throwable) {
                if (failure == null) failure = cleanup
                else if (failure !== cleanup) failure.addSuppressed(cleanup)
            }
        }
        state = State.STOPPED
        return failure
    }
}
