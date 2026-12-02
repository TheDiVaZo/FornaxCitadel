package ru.fornax.fornaxcitadel.paper.integration.placeholderapi

import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.paper.FornaxCitadelAPI

internal object PlaceholderApiIntegration {
    fun register(plugin: Plugin, api: FornaxCitadelAPI): AutoCloseable? {
        val expansion = CitadelPlaceholderExpansion(plugin, api.placeholders, api.citadel)
        if (!expansion.register()) {
            plugin.logger.warning("Could not register the '${expansion.identifier}' PlaceholderAPI expansion")
            return null
        }
        val manager = expansion.placeholderAPI.localExpansionManager
        return AutoCloseable {
            if (manager.getExpansion(expansion.identifier) === expansion) expansion.unregister()
        }
    }
}
