package ru.fornax.fornaxcitadel.paper.config

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import ru.fornax.fornaxcitadel.paper.modules.placeholder.MessageTemplate
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderContext
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderParser
import ru.fornax.fornaxcitadel.paper.modules.placeholder.TypeNameRegistry
import java.io.File
import java.io.Reader
import java.util.Locale
import java.util.logging.Level
import java.util.logging.Logger

/** Shares the current language and delivery settings with commands and gameplay listeners. */
class PaperMessages private constructor(@Volatile private var catalog: Catalog) {
    private class Catalog(
        val templates: Map<String, MessageTemplate>,
        val channels: Map<String, Channel>,
        val typeNames: Map<Key, String>
    ) {
        // A message uses the names from the same language version as its template.
        val typeNameRegistry = TypeNameRegistry(PaperMessages(this))
    }

    private var parser = PlaceholderParser(null)
    internal var externalPlaceholders: ((OfflinePlayer?, String) -> String)? = null
    internal val placeholders: CitadelPlaceholderService? get() = parser.service
    internal fun typeName(key: Key): String? = catalog.typeNames[key]

    internal fun usePlaceholders(service: CitadelPlaceholderService) {
        parser = PlaceholderParser(service)
    }

    internal fun replaceWith(next: PaperMessages) {
        catalog = next.catalog
    }

    fun render(key: String, vararg parameters: Pair<String, String>): Component =
        catalog.render(key, null, parameters)

    fun render(key: String, context: PlaceholderContext?, vararg parameters: Pair<String, String>): Component =
        catalog.render(key, context, parameters)

    private fun Catalog.render(
        key: String, context: PlaceholderContext?, parameters: Array<out Pair<String, String>>, player: OfflinePlayer? = null
    ): Component {
        val template = requireNotNull(templates[key]) { "Unknown language message: $key" }
        val external = externalPlaceholders
        if (!template.hasPlaceholders && external == null) return template.component
        val renderLiteral = external?.let { apply -> { text: String -> apply(player, text) } }
        return parser.parse(template.component, context, parameters.toMap(), typeNameRegistry, key, renderLiteral)
    }

    internal fun contextFor(sender: CommandSender, key: String, build: () -> PlaceholderContext?): PlaceholderContext? {
        val language = catalog
        if (language.channels[key] == Channel.NONE || language.templates[key]?.needsContext != true) return null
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
        PlainTextComponentSerializer.plainText().serialize(catalog.render(key, null, emptyArray(), sender as? Player))

    fun sendGameplay(player: Player, key: String, vararg parameters: Pair<String, String>) =
        sendGameplay(player, key, null, *parameters)

    fun sendGameplay(player: Player, key: String, context: PlaceholderContext?, vararg parameters: Pair<String, String>) {
        val language = catalog
        when (requireNotNull(language.channels[key]) { "Not a gameplay message: $key" }) {
            Channel.ACTION_BAR -> player.sendActionBar(language.render(key, context, parameters, player))
            Channel.CHAT -> player.sendMessage(language.render(key, context, parameters, player))
            Channel.NONE -> Unit
        }
    }

    fun sendCommand(sender: CommandSender, key: String, vararg parameters: Pair<String, String>) =
        sendCommand(sender, key, null, *parameters)

    fun sendCommand(sender: CommandSender, key: String, context: PlaceholderContext?, vararg parameters: Pair<String, String>) {
        sender.sendMessage(catalog.render(key, context, parameters, sender as? Player))
    }

    /** A delivery failure must not invalidate a committed action or prevent its event. */
    internal fun sendActionFeedback(player: Player, key: String, context: PlaceholderContext? = null) {
        try {
            if (key in bundled.channels) sendGameplay(player, key, context) else sendCommand(player, key, context)
        } catch (failure: Exception) {
            logger.log(Level.WARNING, "Could not deliver action message $key", failure)
        }
    }

    internal fun sendActionFeedback(player: Player, key: String, build: () -> PlaceholderContext?) =
        sendActionFeedback(player, key, contextFor(player, key, build))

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

    private enum class Channel { ACTION_BAR, CHAT, NONE }
    private enum class Format { MINIMESSAGE, LEGACY }

    companion object {
        private val logger = Logger.getLogger("FornaxCitadel")
        private val bundled: Catalog by lazy {
            val configuration = requireNotNull(PaperMessages::class.java.getResourceAsStream("/lang.yml")) {
                "The bundled lang.yml is missing"
            }.bufferedReader(Charsets.UTF_8).use { loadLanguage(it, "lang.yml") }
            val format = format(value(configuration, "format"))
            val templates = linkedMapOf<String, MessageTemplate>()
            val channels = linkedMapOf<String, Channel>()
            for (group in listOf("placement", "breaking", "dismantle", "repair", "upgrade")) {
                val section = requireNotNull(configuration.getConfigurationSection(group)) {
                    "$group must be a mapping"
                }
                for (name in section.getKeys(false)) {
                    val key = "$group.$name"
                    templates[key] = parse(requiredString(configuration, "$key.text"), format)
                    channels[key] = channel(value(configuration, "$key.channel"), "$key.channel")
                }
            }
            fun commandTemplates(section: ConfigurationSection, prefix: String) {
                for (name in section.getKeys(false)) {
                    val key = "$prefix.$name"
                    val entry = section.get(name, null)
                    if (entry is ConfigurationSection) commandTemplates(entry, key)
                    else templates[key] = parse(string(entry, key), format)
                }
            }
            commandTemplates(requireNotNull(configuration.getConfigurationSection("commands")) {
                "commands must be a mapping"
            }, "commands")
            Catalog(templates, channels, typeNames(configuration))
        }

        @JvmStatic
        fun defaults(): PaperMessages = PaperMessages(bundled)

        /** Missing entries retain already parsed bundled text, even when the custom format differs. */
        @JvmStatic
        fun read(config: ConfigurationSection): PaperMessages {
            val defaults = bundled
            val format = format(value(config, "format") ?: Format.MINIMESSAGE.name)
            val templates = defaults.templates.mapValues { (key, bundledTemplate) ->
                val path = if (key in defaults.channels) "$key.text" else key
                value(config, path)?.let { parse(string(it, path), format) } ?: bundledTemplate
            }
            val channels = defaults.channels.mapValues { (key, defaultChannel) ->
                val path = "$key.channel"
                value(config, path)?.let { channel(it, path) } ?: defaultChannel
            }
            return PaperMessages(Catalog(templates, channels, defaults.typeNames + typeNames(config)))
        }

        @JvmStatic
        fun load(plugin: Plugin): PaperMessages {
            val file = File(plugin.dataFolder, "lang.yml")
            if (!file.exists()) plugin.saveResource("lang.yml", false)
            return read(file)
        }

        internal fun read(file: File): PaperMessages =
            file.bufferedReader(Charsets.UTF_8).use { read(loadLanguage(it, file.name)) }

        /** Keep type IDs literal while preserving Bukkit path syntax in message sections. */
        private fun loadLanguage(reader: Reader, filename: String): YamlConfiguration {
            val contents = reader.readText()
            val config = YamlConfiguration()
            try {
                config.loadFromString(contents)
                if (config.isConfigurationSection("citadel-types")) {
                    val literal = YamlConfiguration()
                    literal.options().pathSeparator('\u0000')
                    literal.loadFromString(contents)
                    literal.getConfigurationSection("citadel-types")?.let { config.set("citadel-types", it.getValues(false)) }
                }
            } catch (failure: InvalidConfigurationException) {
                throw InvalidConfigurationException("$filename: ${failure.message}", failure)
            }
            return config
        }

        private fun typeNames(config: ConfigurationSection): Map<Key, String> {
            val entries = value(config, "citadel-types") ?: return emptyMap()
            val names = mutableMapOf<Key, String>()
            for ((id, entry) in readLocalMapping(entries, "citadel-types")) {
                val key = requireNotNull(CitadelPlaceholderService.definitionKey(id)) { "Invalid citadel-types ID: $id" }
                require(names.put(key, string(entry, "citadel-types.$id")) == null) {
                    "Duplicate citadel-types ID: $key"
                }
            }
            return names
        }

        private fun parse(text: String, format: Format): MessageTemplate {
            val component = when (format) {
                Format.MINIMESSAGE -> MiniMessage.miniMessage().deserialize(text)
                Format.LEGACY -> LegacyComponentSerializer.legacyAmpersand().deserialize(text)
            }
            return MessageTemplate(component, text)
        }

        private fun format(value: Any?): Format {
            val text = string(value, "format")
            return Format.entries.firstOrNull { it.name == text.uppercase(Locale.ROOT) }
                ?: throw IllegalArgumentException("format must be MINIMESSAGE or LEGACY: $text")
        }

        private fun channel(value: Any?, path: String): Channel {
            val text = string(value, path)
            return Channel.entries.firstOrNull { it.name == text.uppercase(Locale.ROOT) }
                ?: throw IllegalArgumentException("$path must be ACTION_BAR, CHAT or NONE: $text")
        }

        private fun requiredString(config: ConfigurationSection, path: String): String = string(value(config, path), path)

        private fun string(value: Any?, path: String): String {
            require(value is String) { "$path must be a string" }
            return value
        }

        /** Read local values and validate every ancestor instead of treating malformed groups as absent. */
        private fun value(config: ConfigurationSection, path: String): Any? {
            var current: Any? = config
            var prefix = ""
            for (part in path.split('.')) {
                if (current == null) return null
                current = when (val parent = current) {
                    is ConfigurationSection -> if (parent.contains(part, true)) parent.get(part, null) else null
                    is Map<*, *> -> parent[part]
                    else -> throw IllegalArgumentException("$prefix must be a mapping")
                }
                prefix = if (prefix.isEmpty()) part else "$prefix.$part"
            }
            return current
        }
    }
}
