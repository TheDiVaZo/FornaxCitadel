package ru.fornax.fornaxcitadel.paper.config

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.config.PaperMessages.Channel
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderContext
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderParser
import ru.fornax.fornaxcitadel.paper.modules.placeholder.TypeNameRegistry
import java.util.logging.Level
import java.util.logging.Logger

/** Renders command and gameplay messages and delivers them through the configured channel. */
class MessageRender @JvmOverloads constructor(
    private val messages: PaperMessages,
    private val typeNames: TypeNameRegistry,
    internal val placeholders: CitadelPlaceholderService? = null
) {
    private val parser = PlaceholderParser(placeholders)
    internal var externalPlaceholders: ((OfflinePlayer?, String) -> String)? = null

    private class Snapshot(val key: String, val entry: PaperMessages.Entry?, val names: Map<Key, String>)

    private fun snapshot(key: String) = synchronized(messages) {
        Snapshot(key, messages.entries[key], typeNames.snapshot())
    }

    fun render(key: String, vararg parameters: Pair<String, String>): Component =
        snapshot(key).render(null, parameters)

    fun render(key: String, context: PlaceholderContext?, vararg parameters: Pair<String, String>): Component =
        snapshot(key).render(context, parameters)

    private fun Snapshot.render(
        context: PlaceholderContext?, parameters: Array<out Pair<String, String>>, player: OfflinePlayer? = null
    ): Component {
        val template = requireNotNull(entry) { "Unknown language message: $key" }.template
        val external = externalPlaceholders
        if (!template.hasPlaceholders && external == null) return template.component
        val renderLiteral = external?.let { apply -> { text: String -> apply(player, text) } }
        return parser.parse(template.component, context, parameters.toMap(), names, key, renderLiteral)
    }

    internal fun contextFor(sender: CommandSender, key: String, build: () -> PlaceholderContext?): PlaceholderContext? =
        snapshot(key).contextFor(sender, build)

    private fun Snapshot.contextFor(
        sender: CommandSender, build: () -> PlaceholderContext?
    ): PlaceholderContext? {
        if (entry?.channel == Channel.NONE || entry?.template?.needsContext != true) return null
        return try {
            if (sender.server.isPrimaryThread) build() else null
        } catch (failure: Exception) {
            logger.log(Level.WARNING, "Could not read placeholder context for $key", failure)
            null
        }
    }

    fun plainText(key: String, vararg parameters: Pair<String, String>): String =
        PlainTextComponentSerializer.plainText().serialize(render(key, *parameters))

    fun plainText(key: String, context: PlaceholderContext?, vararg parameters: Pair<String, String>): String =
        PlainTextComponentSerializer.plainText().serialize(render(key, context, *parameters))

    internal fun plainText(sender: CommandSender, key: String): String =
        PlainTextComponentSerializer.plainText().serialize(snapshot(key).render(null, emptyArray(), sender as? Player))

    fun sendGameplay(player: Player, key: String, vararg parameters: Pair<String, String>) =
        sendGameplay(player, key, null, *parameters)

    fun sendGameplay(player: Player, key: String, context: PlaceholderContext?, vararg parameters: Pair<String, String>) {
        val snapshot = snapshot(key)
        val channel = requireNotNull(snapshot.entry?.channel) { "Not a gameplay message: $key" }
        snapshot.send(player, channel, context, parameters)
    }

    private fun Snapshot.send(
        player: Player, channel: Channel, context: PlaceholderContext?, parameters: Array<out Pair<String, String>>
    ) {
        when (channel) {
            Channel.ACTION_BAR -> player.sendActionBar(render(context, parameters, player))
            Channel.CHAT -> player.sendMessage(render(context, parameters, player))
            Channel.NONE -> Unit
        }
    }

    fun sendCommand(sender: CommandSender, key: String, vararg parameters: Pair<String, String>) =
        sendCommand(sender, key, null, *parameters)

    fun sendCommand(sender: CommandSender, key: String, context: PlaceholderContext?, vararg parameters: Pair<String, String>) {
        sender.sendMessage(snapshot(key).render(context, parameters, sender as? Player))
    }

    /** A delivery failure must not invalidate a committed action or prevent its event. */
    internal fun sendActionFeedback(player: Player, key: String, context: PlaceholderContext? = null) =
        snapshot(key).sendFeedback(player, context)

    internal fun sendActionFeedback(player: Player, key: String, build: () -> PlaceholderContext?) {
        val snapshot = snapshot(key)
        snapshot.sendFeedback(player, snapshot.contextFor(player, build))
    }

    private fun Snapshot.sendFeedback(player: Player, context: PlaceholderContext?) {
        try {
            send(player, entry?.channel ?: Channel.CHAT, context, emptyArray())
        } catch (failure: Exception) {
            logger.log(Level.WARNING, "Could not deliver action message $key", failure)
        }
    }

    internal fun reportActionDenial(player: Player, action: Action, context: () -> PlaceholderContext? = { null }) {
        val key = when (action) {
            is PlaceAction -> "placement.denied"
            is DamageAction, is RemoveAction -> "breaking.denied"
            is RepairAction -> "repair.denied"
            is UpgradeAction -> "upgrade.denied"
            is DismantleAction -> "dismantle.denied"
            else -> return
        }
        sendActionFeedback(player, key, context)
    }

    internal fun reportUnhandled(player: Player, result: DispatchResult) {
        when (result) {
            DispatchResult.Failed.ABSTAIN -> sendActionFeedback(player, "commands.no-permission")
            DispatchResult.Failed.NO_FOUND_EXECUTOR -> sendActionFeedback(player, "commands.no-executor")
            else -> Unit
        }
    }

    companion object {
        private val logger = Logger.getLogger("FornaxCitadel")

        internal fun defaults(): MessageRender {
            val language = ConfigLang.defaults()
            return MessageRender(language.messages, language.typeNames)
        }
    }
}
