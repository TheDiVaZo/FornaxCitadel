package ru.fornax.fornaxcitadel.paper.integration.placeholderapi

import me.clip.placeholderapi.expansion.PlaceholderExpansion
import org.bukkit.OfflinePlayer
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderContext
import ru.fornax.fornaxcitadel.paper.modules.placeholder.snapshotAt
import ru.fornax.fornaxcitadel.paper.modules.targetCitadelPosition

internal class CitadelPlaceholderExpansion(
    private val owner: Plugin,
    private val placeholders: CitadelPlaceholderService,
    private val citadels: CitadelFacade
) : PlaceholderExpansion() {
    override fun getIdentifier() = "fornaxcitadel"
    override fun getAuthor() = owner.pluginMeta.authors.joinToString(", ")
    override fun getVersion() = owner.pluginMeta.version
    override fun persist() = true

    override fun onRequest(player: OfflinePlayer?, params: String): String? {
        // Both the live definition registries and the player's target belong to the server thread.
        if (!owner.server.isPrimaryThread) return null
        if (!CitadelPlaceholderService.needsContext(params)) return placeholders.resolve(params)
        if (params.startsWith("old_type")) return null
        val position = player?.player?.targetCitadelPosition() ?: return null
        val target = placeholders.snapshotAt(citadels, position) ?: return null
        return placeholders.resolve(params, PlaceholderContext(type = target))
    }
}
