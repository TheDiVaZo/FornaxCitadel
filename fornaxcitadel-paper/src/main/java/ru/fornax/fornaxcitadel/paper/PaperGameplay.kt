package ru.fornax.fornaxcitadel.paper

import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.systems.observation.ObservationService
import ru.fornax.fornaxcitadel.paper.config.PaperMessages
import ru.fornax.fornaxcitadel.paper.config.PaperSettings
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidRegistry
import ru.fornax.fornaxcitadel.paper.modules.acid.AcidService
import ru.fornax.fornaxcitadel.paper.modules.breaking.PaperBreakingService
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageModifierService
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.modifiers.NerfingNewcomersModifier
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleSettings
import ru.fornax.fornaxcitadel.paper.modules.dismantle.PaperDismantleService
import ru.fornax.fornaxcitadel.paper.modules.environment.PaperEnvironmentService
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionPowerSettings
import ru.fornax.fornaxcitadel.paper.modules.explosion.PaperExplosionService
import ru.fornax.fornaxcitadel.paper.modules.hpdisplay.CrackHealthObservationSystem
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperPlacementService
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementSettings
import ru.fornax.fornaxcitadel.paper.modules.repair.PaperRepairService
import ru.fornax.fornaxcitadel.paper.modules.resolver.MaterialPlacementService
import ru.fornax.fornaxcitadel.paper.modules.upgrade.PaperUpgradeService

/** Registers gameplay actions at construction and manages the Paper services' lifecycle. */
class PaperGameplay(
    plugin: Plugin,
    settings: PaperSettings,
    messages: PaperMessages,
    actions: ActionFacade,
    citadels: CitadelFacade,
    core: CoreGameplay,
    materials: MaterialRegistry,
    materialPlacement: MaterialPlacementService,
    blockFinder: BlockFinderService,
    private val observation: ObservationService<Player>
) {
    private val definitions = core.definitions
    private val health = core.healthFacade

    val placement = PaperPlacementService(
        plugin, actions, citadels, health, definitions, materials, blockFinder, settings.placement, messages
    )
    val dismantle = PaperDismantleService(
        plugin, citadels, health, definitions, materials, blockFinder, settings.dismantle
    )
    val repair = PaperRepairService(blockFinder, citadels, health, definitions, materials)
    val upgrade = PaperUpgradeService(
        plugin, citadels, definitions, health, materials, blockFinder, settings.dismantle
    )
    /** Register modifiers for ordinary player damage on the main thread. */
    val playerDamage = PlayerDamageModifierService()
    private val breaking = PaperBreakingService(
        plugin, actions, citadels, playerDamage, messages, settings.playerDamage.creativeModeEnabled
    )
    val acid = AcidService(
        plugin, citadels, core.maturationFacade, definitions, materials,
        materialPlacement, blockFinder, AcidRegistry(settings.acid)
    )
    private val explosion = PaperExplosionService(plugin, actions, citadels, settings.explosionPowers)
    private val environment = PaperEnvironmentService(plugin, citadels)
    private val display = CrackHealthObservationSystem(plugin, health)

    init {
        PaperActionRegistration(plugin, messages, actions, core, citadels, placement, dismantle, repair, upgrade,
            acid, settings.playerDamage.creativeModeEnabled).register()
        if (settings.playerDamage.newcomersEnabled) {
            playerDamage.register(NerfingNewcomersModifier(
                settings.playerDamage.newcomerFirstJoin, settings.playerDamage.newcomerPlayTimeTicks
            ))
        }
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
            placement.enable()
            dismantle.enable()
            repair.enable()
            upgrade.enable()
            breaking.enable()
            acid.enable()
            explosion.enable()
            environment.enable()
            observation.registerSystem(display)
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
        fun stop(action: () -> Unit) {
            try {
                action()
            } catch (cleanup: Throwable) {
                val first = failure
                if (first == null) failure = cleanup
                else if (first !== cleanup) first.addSuppressed(cleanup)
            }
        }
        stop { observation.unregisterSystem(display) }
        stop { environment.disable() }
        stop { explosion.disable() }
        stop { acid.disable() }
        stop { breaking.disable() }
        stop { upgrade.disable() }
        stop { repair.disable() }
        stop { dismantle.disable() }
        stop { placement.disable() }
        state = State.STOPPED
        return failure
    }
}
