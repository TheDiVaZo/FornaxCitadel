package ru.fornax.fornaxcitadel.paper

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.paper.config.ConfigLang
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderContext
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderParser
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import java.nio.file.Files
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaperMessagesTest {
    @Test
    fun `unresolved placeholders stay visible and produce one warning identifying the message and missing names`() {
        val config = YamlConfiguration().apply {
            set("citadel-types.reinforced", "Iron {inserted_value}")
            set("placement.success.text", "{type_name} / {type_max_health} / {unknown} / {unknown}")
            set("placement.success.fallback", "Old message")
            set("commands.info", "HP {type_health} / {type_max_health}")
        }
        PaperTestFixture().use { fixture ->
            val language = ConfigLang.read(config)
            val messages = MessageRender(language.messages, language.typeNames, CitadelPlaceholderService(fixture.coreGameplay, language.typeNames))
            fixture.coreGameplay.health.unregisterDefinition(PaperCitadelTypes.REINFORCED)
            val noProfile = PlaceholderContext(type = fixture.typeSnapshot(PaperCitadelTypes.REINFORCED))
            fixture.place(PaperCitadelTypes.INVULNERABLE)
            val invulnerable = PlaceholderContext(type = fixture.typeSnapshot())
            val records = mutableListOf<LogRecord>()
            val handler = object : Handler() {
                override fun publish(record: LogRecord) { records.add(record) }
                override fun flush() {}
                override fun close() {}
            }
            val logger = Logger.getLogger("FornaxCitadel")
            logger.addHandler(handler)
            try {
                assertEquals("HP ∞ / ∞", messages.plainText("commands.info", invulnerable))
                assertTrue(records.isEmpty())
                assertEquals("Iron {inserted_value} / {type_max_health} / {unknown} / {unknown}",
                    messages.plainText("placement.success", noProfile))
                val warning = records.single()
                assertEquals(Level.WARNING, warning.level)
                assertTrue(warning.message.contains("placement.success"))
                assertTrue(warning.message.contains("type_max_health"))
                assertTrue(warning.message.contains("unknown"))
                assertFalse(warning.message.contains("inserted_value"))
                assertFalse(warning.message.contains("type_name"))
            } finally {
                logger.removeHandler(handler)
            }
        }
    }

    @Test
    fun `bundled language contains every gameplay and command message`() {
        val messages = MessageRender.defaults()
        val gameplay = listOf(
            "placement.invalid-block", "placement.denied", "placement.success", "placement.error",
            "breaking.chunk-unavailable", "breaking.denied", "breaking.removed", "breaking.damaged", "breaking.error",
            "dismantle.success", "dismantle.denied",
            "repair.success", "repair.denied", "repair.error"
        )
        val commands = listOf(
            "description", "usage.help", "usage.save", "usage.place", "usage.remove", "usage.dismantle", "usage.info", "usage.give",
            "help", "info", "acid.info", "unknown-command", "no-permission", "error", "saved",
            "unknown-command-without-help",
            "give.player-required", "give.invalid-amount", "give.missing-item", "give.unregistered-item",
            "give.success", "give.none", "give.inventory-full", "player-only", "invalid-target", "chunk-unavailable",
            "unknown-type",
            "info-not-reinforced", "info-unknown-type", "info-unknown-health", "info-invulnerable"
        ).map { "commands.$it" }
        for (key in gameplay + commands) assertTrue(messages.plainText(key).isNotBlank(), key)
        assertSame(messages.render("commands.help"), MessageRender.defaults().render("commands.help"))
        assertEquals("/citadel place <тип>", messages.plainText("commands.usage.place"))
        assertEquals("/citadel give <one|two> [игрок] [1–64]",
            messages.plainText("commands.usage.give", "types" to "one|two"))
        for (key in listOf("commands.help", "commands.info", "commands.acid.info")) {
            assertTrue(messages.plainText(key).lines().size > 1, key)
        }
    }

    @Test
    fun `reloading updates existing references and keeps independent bundled defaults`() {
        val language = ConfigLang.defaults()
        val store = language.messages
        val names = language.typeNames
        val existing = MessageRender(store, names)
        val other = MessageRender.defaults()
        val original = other.render("placement.success")
        val originalName = names.typeName(PaperCitadelTypes.REINFORCED)
        language.reload(YamlConfiguration().apply {
            set("placement.success.text", "Reloaded")
            set("placement.success.channel", "CHAT")
            set("commands.saved", "Saved")
            set("citadel-types.reinforced", "Iron")
        })

        val calls = mutableListOf<String>()
        val player = recipient(calls)
        existing.sendActionFeedback(player, "placement.success")
        assertEquals(listOf("sendMessage"), calls)
        assertEquals("Reloaded", existing.plainText("placement.success"))
        assertEquals("Saved", existing.plainText("commands.saved"))
        assertSame(store, language.messages)
        assertSame(names, language.typeNames)
        assertEquals("Iron", names.typeName(PaperCitadelTypes.REINFORCED))
        assertEquals(original, other.render("placement.success"))
        assertEquals(original, MessageRender.defaults().render("placement.success"))

        val invalidUpdates = listOf(
            "upgrade.success.channel" to "invalid",
            "placement.success.text" to 12,
            "citadel-types.addon:ore" to 42
        )
        for ((path, invalid) in invalidUpdates) {
            assertFailsWith<IllegalArgumentException>(path) {
                language.reload(YamlConfiguration().apply {
                    set("placement.success.text", "Unpublished")
                    set("placement.success.channel", "NONE")
                    set("citadel-types.reinforced", "Unpublished name")
                    set(path, invalid)
                })
            }
            assertEquals("Iron", names.typeName(PaperCitadelTypes.REINFORCED))
            assertEquals("Reloaded", existing.plainText("placement.success"))
            calls.clear()
            existing.sendActionFeedback(player, "placement.success")
            assertEquals(listOf("sendMessage"), calls)
        }
        language.reload(YamlConfiguration())
        assertEquals(original, existing.render("placement.success"))
        assertEquals(originalName, names.typeName(PaperCitadelTypes.REINFORCED))
    }

    @Test
    fun `MiniMessage and ampersand legacy templates preserve their formatting`() {
        for ((format, template) in listOf(
            "minimessage" to "<red>Тип: {type}\nЗдоровье: {health}</red>",
            "LeGaCy" to "&cТип: {type}\nЗдоровье: {health}"
        )) {
            val config = ConfigLang.read(YamlConfiguration().apply {
                set("format", format)
                set("commands.info", template)
            })
            val messages = MessageRender(config.messages, config.typeNames)
            val values = arrayOf("type" to "камень", "health" to "8.0 / 10.0")
            assertEquals("Тип: камень\nЗдоровье: 8.0 / 10.0", messages.plainText("commands.info", *values))
            assertEquals(NamedTextColor.RED, messages.render("commands.info", *values).color())
        }
    }

    @Test
    fun `parameter text is neither formatted nor recursively substituted in either format`() {
        for ((format, template) in listOf(
            "MINIMESSAGE" to "<green>{type} | {player} | {type} | {unknown}</green>",
            "LEGACY" to "&a{type} | {player} | {type} | {unknown}"
        )) {
            val config = ConfigLang.read(YamlConfiguration().apply {
                set("format", format)
                set("commands.info", template)
            })
            val messages = MessageRender(config.messages, config.typeNames)
            val parameters = arrayOf("type" to "<red>&c{player}", "player" to "Alex")
            assertEquals("<red>&c{player} | Alex | <red>&c{player} | {unknown}",
                messages.plainText("commands.info", *parameters))
            assertEquals(NamedTextColor.GREEN, messages.render("commands.info", *parameters).color())
        }
    }

    @Test
    fun `parser handles static names without context and formatted contextual messages after reload`() {
        PaperTestFixture().use { fixture ->
            val service = CitadelPlaceholderService(fixture.coreGameplay)
            val parser = PlaceholderParser(service)
            val template = "{reinforced_lvl} {fornaxcitadel:reinforced_lvl} {type_lvl} {unknown}"
            assertEquals("2 2 {type_lvl} {unknown}", parser.parse(template))
            val context = PlaceholderContext(type = service.snapshot(PaperCitadelTypes.REINFORCED))
            assertEquals("2 2 2 {unknown}", parser.parse(template, context))
            val config = ConfigLang.read(YamlConfiguration().apply {
                set("placement.success.text", "$template {type_name}")
                set("citadel-types.reinforced", "Iron")
            })
            val standalone = MessageRender(config.messages, config.typeNames)
            assertEquals("{reinforced_lvl} {fornaxcitadel:reinforced_lvl} 2 {unknown} Iron",
                standalone.plainText("placement.success", context))

            val language = ConfigLang.defaults()
            val messages = MessageRender(language.messages, language.typeNames, CitadelPlaceholderService(fixture.coreGameplay, language.typeNames))
            for ((format, text) in listOf(
                "MINIMESSAGE" to "<green>{type} {type_lvl}</green>",
                "LEGACY" to "&a{type} {type_lvl}"
            )) {
                language.reload(YamlConfiguration().apply {
                    set("format", format)
                    set("citadel-types.reinforced", "<blue>&b{type_key}</blue>")
                    set("repair.success.text", "{type_name}")
                    set("placement.success.text", text)
                    set("placement.denied.text", "{type_lvl}")
                    set("placement.denied.channel", "NONE")
                    set("placement.error.text", "{reinforced_lvl} {player} {health} {unknown}")
                })
                val argument = "<red>{type_lvl}</red>"
                assertEquals("$argument 2", messages.plainText("placement.success", context, "type" to argument))
                assertEquals("<blue>&b{type_key}</blue>", messages.plainText("repair.success", context))
                assertEquals(NamedTextColor.GREEN, messages.render("placement.success", context).color())
                val contextReads = mutableListOf<String>()
                for (key in listOf("placement.success", "placement.denied", "placement.error")) {
                    messages.contextFor(fixture.installer.player, key) { contextReads.add(key); context }
                }
                assertEquals(listOf("placement.success"), contextReads)
            }
        }
    }

    @Test
    fun `missing text keeps bundled format while independently overriding the channel`() {
        val config = ConfigLang.read(YamlConfiguration().apply {
            set("format", "LEGACY")
            set("placement.success.channel", "cHaT")
            set("commands.info", "&bВид: {type}")
        })
        val messages = MessageRender(config.messages, config.typeNames)
        assertEquals(MessageRender.defaults().render("placement.success"), messages.render("placement.success"))
        assertEquals(MessageRender.defaults().render("commands.no-permission"), messages.render("commands.no-permission"))
        assertEquals(NamedTextColor.AQUA, messages.render("commands.info", "type" to "stone").color())
        val delivery = mutableListOf<String>()
        val player = recipient(delivery)
        messages.sendGameplay(player, "placement.success")
        messages.sendGameplay(player, "breaking.denied")
        assertEquals(listOf("sendMessage", "sendActionBar"), delivery)
    }

    @Test
    fun `NONE skips both player delivery methods and command responses still use chat`() {
        val config = ConfigLang.read(YamlConfiguration().apply {
            set("breaking.damaged.channel", "none")
        })
        val messages = MessageRender(config.messages, config.typeNames)
        val delivery = mutableListOf<String>()
        val player = recipient(delivery)
        messages.sendGameplay(player, "breaking.damaged")
        assertFailsWith<IllegalArgumentException> { messages.sendGameplay(player, "commands.no-permission") }
        assertTrue(delivery.isEmpty())
        messages.sendCommand(player, "commands.no-permission")
        assertEquals(listOf("sendMessage"), delivery)
    }

    @Test
    fun `empty configured text is preserved instead of being replaced with a default`() {
        val config = ConfigLang.read(YamlConfiguration().apply {
            set("placement.success.text", "")
        })
        val messages = MessageRender(config.messages, config.typeNames)
        assertEquals(Component.empty(), messages.render("placement.success"))
    }

    @Test
    fun `invalid formats channels fields and ancestor types identify their paths`() {
        val invalid = listOf(
            "format" to 1,
            "format" to "PLAIN",
            "citadel-types" to "wrong shape",
            "citadel-types.reinforced" to 123,
            "placement" to "bad",
            "placement.success" to listOf("bad"),
            "placement.success.text" to 12,
            "placement.success.channel" to false,
            "breaking.denied.channel" to "TITLE",
            "commands" to "bad",
            "commands.help" to listOf("bad"),
            "commands.info" to true,
            "commands.acid.info" to mapOf("type" to "bad"),
            "commands.usage" to 12
        )
        for ((path, value) in invalid) {
            val failure = assertFailsWith<IllegalArgumentException>(path) {
                ConfigLang.read(YamlConfiguration().apply { set(path, value) })
            }
            assertTrue(failure.message.orEmpty().contains(path), "$path: ${failure.message}")
        }
    }

    @Test
    fun `type names require unique valid definition ids`() {
        val duplicate = assertFailsWith<IllegalArgumentException> {
            ConfigLang.read(YamlConfiguration().apply {
                set("citadel-types.reinforced", "")
                set("citadel-types.fornaxcitadel:reinforced", "Duplicate")
            })
        }
        assertTrue(duplicate.message.orEmpty().contains("Duplicate citadel-types ID: fornaxcitadel:reinforced"))
        val invalid = assertFailsWith<IllegalArgumentException> {
            ConfigLang.read(YamlConfiguration().apply { set("citadel-types.Bad!", "Invalid") })
        }
        assertTrue(invalid.message.orEmpty().contains("Bad!"))
    }

    @Test
    fun `loading creates UTF8 language file once preserves edits and rejects invalid YAML`() {
        val directory = Files.createTempDirectory("fornax-language-test").toFile()
        val file = directory.resolve("lang.yml")
        var saves = 0
        val plugin = paperProxy<Plugin>("language plugin") { method, args ->
            when (method.name) {
                "getDataFolder" -> directory
                "saveResource" -> {
                    assertEquals("lang.yml", args[0])
                    assertEquals(false, args[1])
                    saves++
                    checkNotNull(javaClass.getResourceAsStream("/lang.yml")).use { source ->
                        file.outputStream().use(source::copyTo)
                    }
                    null
                }
                else -> unsupported(method)
            }
        }
        try {
            val bundled = ConfigLang.load(plugin)
            assertEquals("Блок укреплён · Железное укрепление",
                MessageRender(bundled.messages, bundled.typeNames).plainText("placement.success", "type_name" to "Железное укрепление"))
            assertEquals(1, saves)
            val customized = """
                format: LEGACY
                commands:
                  dismantle:
                    success: '&aСтарое сообщение.'
                commands.saved: '&aСохранено вручную.'
                citadel-types:
                  'addon.one:ore/heavy': ''
                  'addon.one:ore/heavy.gold': 'Золото'
            """.trimIndent()
            file.writeText(customized, Charsets.UTF_8)
            val language = ConfigLang.load(plugin)
            val messages = MessageRender(language.messages, language.typeNames)
            assertEquals("Сохранено вручную.", messages.plainText("commands.saved"))
            assertEquals("", language.typeNames.typeName(Key("addon.one", "ore/heavy")))
            assertEquals("Золото", language.typeNames.typeName(Key("addon.one", "ore/heavy.gold")))
            assertEquals("Железное укрепление", language.typeNames.typeName(PaperCitadelTypes.REINFORCED))
            assertEquals(MessageRender.defaults().render("dismantle.success"), messages.render("dismantle.success"))
            assertEquals(customized, file.readText(Charsets.UTF_8))
            assertEquals(1, saves)
            file.writeText("commands: [", Charsets.UTF_8)
            assertFailsWith<InvalidConfigurationException> { ConfigLang.load(plugin) }
            assertEquals(1, saves)
        } finally {
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(directory.toPath())
        }
    }

    private fun recipient(delivery: MutableList<String>): Player = paperProxy("language recipient") { method, _ ->
        when (method.name) {
            "sendMessage", "sendActionBar" -> { delivery.add(method.name); null }
            else -> unsupported(method)
        }
    }
}
