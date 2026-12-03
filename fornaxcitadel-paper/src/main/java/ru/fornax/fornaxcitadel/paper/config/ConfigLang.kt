package ru.fornax.fornaxcitadel.paper.config

import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.paper.config.PaperMessages.Channel
import ru.fornax.fornaxcitadel.paper.config.PaperMessages.Entry
import ru.fornax.fornaxcitadel.paper.modules.placeholder.MessageTemplate
import ru.fornax.fornaxcitadel.paper.modules.placeholder.TypeNameRegistry
import java.io.File
import java.io.Reader
import java.util.Locale

/** Publishes templates, delivery channels and type names together when lang.yml is reloaded. */
class ConfigLang private constructor(initial: Contents) {
    private class Contents(val entries: Map<String, Entry>, val typeNames: Map<Key, String>)
    private enum class Format { MINIMESSAGE, LEGACY }

    val typeNames = TypeNameRegistry(initial.typeNames)
    val messages = PaperMessages(initial.entries)

    fun reload(config: ConfigurationSection) {
        val next = readContents(config)
        synchronized(messages) {
            messages.entries = next.entries
            typeNames.replaceWith(next.typeNames)
        }
    }

    internal fun reload(file: File) = reload(readFile(file))

    companion object {
        private val bundled: Contents by lazy {
            val resource = requireNotNull(ConfigLang::class.java.getResourceAsStream("/lang.yml")) {
                "The bundled lang.yml is missing"
            }
            val config = resource.bufferedReader(Charsets.UTF_8).use { loadLanguage(it, "lang.yml") }
            Contents(readBundledEntries(config), TypeNameRegistry.read(config))
        }

        @JvmStatic
        fun defaults(): ConfigLang = ConfigLang(bundled)

        @JvmStatic
        fun read(config: ConfigurationSection): ConfigLang = ConfigLang(readContents(config))

        @JvmStatic
        fun load(plugin: Plugin): ConfigLang {
            val file = File(plugin.dataFolder, "lang.yml")
            if (!file.exists()) plugin.saveResource("lang.yml", false)
            return read(readFile(file))
        }

        private fun readContents(config: ConfigurationSection): Contents {
            val format = readFormat(config.get("format", null) ?: Format.MINIMESSAGE.name)
            val entries = bundled.entries.mapValues { (key, default) ->
                val value = valueAt(config, key) ?: return@mapValues default
                if (default.channel == null) return@mapValues Entry(readTemplate(value, key, format))
                val template = field(value, "text", key)?.let { readTemplate(it, "$key.text", format) } ?: default.template
                val channel = field(value, "channel", key)?.let { readChannel(it, "$key.channel") } ?: default.channel
                Entry(template, channel)
            }
            val names = buildMap {
                putAll(bundled.typeNames)
                putAll(TypeNameRegistry.read(config))
            }
            return Contents(entries, names)
        }

        private fun readBundledEntries(config: ConfigurationSection): Map<String, Entry> = buildMap {
            val format = readFormat(config.get("format", null))
            for (group in listOf("placement", "breaking", "dismantle", "repair", "upgrade")) {
                val section = requireNotNull(config.getConfigurationSection(group)) { "$group must be a mapping" }
                for ((name, value) in section.getValues(false)) {
                    val key = "$group.$name"
                    val template = readTemplate(field(value, "text", key), "$key.text", format)
                    val channel = readChannel(field(value, "channel", key), "$key.channel")
                    put(key, Entry(template, channel))
                }
            }
            fun addCommands(section: ConfigurationSection, prefix: String) {
                for ((name, value) in section.getValues(false)) {
                    val key = "$prefix.$name"
                    if (value is ConfigurationSection) addCommands(value, key)
                    else put(key, Entry(readTemplate(value, key, format)))
                }
            }
            addCommands(requireNotNull(config.getConfigurationSection("commands")) { "commands must be a mapping" }, "commands")
        }

        private fun readTemplate(value: Any?, path: String, format: Format): MessageTemplate {
            require(value is String) { "$path must be a string" }
            val component = when (format) {
                Format.MINIMESSAGE -> MiniMessage.miniMessage().deserialize(value)
                Format.LEGACY -> LegacyComponentSerializer.legacyAmpersand().deserialize(value)
            }
            return MessageTemplate(component, value)
        }

        private fun readFormat(value: Any?): Format {
            require(value is String) { "format must be a string" }
            val name = value.uppercase(Locale.ROOT)
            return Format.entries.firstOrNull { it.name == name }
                ?: throw IllegalArgumentException("format must be MINIMESSAGE or LEGACY: $value")
        }

        private fun readChannel(value: Any?, path: String): Channel {
            require(value is String) { "$path must be a string" }
            val name = value.uppercase(Locale.ROOT)
            return Channel.entries.firstOrNull { it.name == name }
                ?: throw IllegalArgumentException("$path must be ACTION_BAR, CHAT or NONE: $value")
        }

        /** Checks the full path so a malformed parent section reports its own name. */
        private fun valueAt(config: ConfigurationSection, path: String): Any? {
            var value: Any = config
            var prefix = ""
            for (part in path.split('.')) {
                value = field(value, part, prefix) ?: return null
                prefix = if (prefix.isEmpty()) part else "$prefix.$part"
            }
            return value
        }

        private fun field(parent: Any?, key: String, path: String): Any? = when (parent) {
            is ConfigurationSection -> parent.get(key, null)
            is Map<*, *> -> parent[key]
            else -> throw IllegalArgumentException("$path must be a mapping")
        }

        private fun readFile(file: File): YamlConfiguration =
            file.bufferedReader(Charsets.UTF_8).use { loadLanguage(it, file.name) }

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
    }
}
