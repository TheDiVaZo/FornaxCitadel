package ru.fornax.fornaxcitadel.paper.integration.placeholderapi

import me.clip.placeholderapi.PlaceholderAPI
import org.bukkit.OfflinePlayer
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.paper.FornaxCitadelAPI
import ru.fornax.fornaxcitadel.paper.config.PaperMessages
import java.util.logging.Level

internal object PlaceholderApiIntegration {
    fun register(plugin: Plugin, api: FornaxCitadelAPI, messages: PaperMessages): AutoCloseable {
        val expansion = CitadelPlaceholderExpansion(plugin, api.placeholders, api.citadel)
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
