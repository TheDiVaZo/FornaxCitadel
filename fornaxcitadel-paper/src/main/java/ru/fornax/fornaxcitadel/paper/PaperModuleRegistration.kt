package ru.fornax.fornaxcitadel.paper

import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.lifecycle.LifecycleService
import ru.fornax.fornaxcitadel.paper.action.OwnerActionValidator
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.config.ConfigPlugin
import ru.fornax.fornaxcitadel.paper.material.MaterialRegistry
import ru.fornax.fornaxcitadel.paper.modules.BlockFinderService
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import ru.fornax.fornaxcitadel.paper.modules.resolver.MaterialPlacementService

/** Dependencies and registrations shared by the modules of one Paper gameplay instance. */
internal class PaperModuleRegistration(
    val plugin: Plugin,
    val settings: ConfigPlugin.Settings,
    val messages: MessageRender,
    val placeholders: CitadelPlaceholderService,
    val actions: ActionFacade,
    val citadels: CitadelFacade,
    val core: CoreGameplay,
    val materials: MaterialRegistry,
    val materialPlacement: MaterialPlacementService,
    val blockFinder: BlockFinderService
) {
    val actionRegistration = PaperActionRegistration(actions, messages, core, citadels, placeholders,
        OwnerActionValidator(plugin.server, citadels))
    private val lifecycle = mutableListOf<LifecycleService>()
    val services: List<LifecycleService> get() = lifecycle

    fun <T : LifecycleService> manage(service: T): T {
        lifecycle.add(service)
        return service
    }
}
