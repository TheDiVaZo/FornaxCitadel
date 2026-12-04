package ru.fornax.fornaxcitadel.paper.integration.placeholderapi

import me.clip.placeholderapi.PlaceholderAPI
import org.bukkit.OfflinePlayer
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import java.util.logging.Level

internal object PAPIIntegration {
    fun register(
        plugin: Plugin, placeholders: CitadelPlaceholderService, citadels: CitadelFacade, messages: MessageRender
    ): AutoCloseable {
        val expansion = CitadelPlaceholderExpansion(plugin, placeholders, citadels)
        val registered = expansion.register()
        if (!registered) {
            plugin.logger.warning("Could not register the '${expansion.identifier}' PlaceholderAPI expansion")
        }
        messages.externalPlaceholders = plugin::applyPlaceholders
        return AutoCloseable {
            messages.externalPlaceholders = null
            if (registered) expansion.unregister()
        }
    }
}

private fun Plugin.applyPlaceholders(player: OfflinePlayer?, text: String): String {
    if (!server.isPrimaryThread || !server.pluginManager.isPluginEnabled("PlaceholderAPI")) return text
    return try {
        PlaceholderAPI.setPlaceholders(player, text)
    } catch (failure: Exception) {
        logger.log(Level.WARNING, "Could not apply PlaceholderAPI to message text", failure)
        text
    }
}
