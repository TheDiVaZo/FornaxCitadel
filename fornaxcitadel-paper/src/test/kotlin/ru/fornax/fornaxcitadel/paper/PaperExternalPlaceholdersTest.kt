package ru.fornax.fornaxcitadel.paper

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.bukkit.configuration.file.YamlConfiguration
import ru.fornax.fornaxcitadel.paper.config.ConfigLang
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PaperExternalPlaceholdersTest {
    @Test
    fun `native and external substitutions insert plain text in one pass in both formats`() {
        val source = "Before %demo_value% {type} / %demo_value% after"
        val local = "{type} %demo_value%"
        val external = "<red>&c{type}%demo_value%</red>"
        for ((format, template) in listOf(
            "MINIMESSAGE" to "<green>$source</green>",
            "LEGACY" to "&a$source"
        )) {
            val config = ConfigLang.read(YamlConfiguration().apply {
                set("format", format)
                set("commands.info", template)
            })
            val language = MessageRender(config.messages, config.typeNames)
            val calls = mutableListOf<String>()
            language.externalPlaceholders = { player, text ->
                assertEquals(null, player)
                calls.add(text)
                text.replace("%demo_value%", external)
            }
            val rendered = language.render("commands.info", "type" to local)
            assertEquals("Before $external $local / $external after", plain(rendered))
            assertEquals(NamedTextColor.GREEN, rendered.color())
            assertEquals(listOf("Before %demo_value% ", " / %demo_value% after"), calls)
        }
    }

    @Test
    fun `percent-only templates use each receiving player and pass null for console`() {
        val template = "100% / %demo_name%%demo_suffix% / %missing_value%"
        val config = ConfigLang.read(YamlConfiguration().apply {
            set("placement.success.text", template)
            set("commands.saved", template)
        })
        val language = MessageRender(config.messages, config.typeNames)
        val audience = mutableListOf<OfflinePlayer?>()
        language.externalPlaceholders = { player, text ->
            assertEquals(template, text)
            audience.add(player)
            text.replace("%demo_name%", player?.name ?: "server").replace("%demo_suffix%", "!")
        }
        PaperTestFixture().use { f ->
            val fromConsole = mutableListOf<Component>()
            val console = paperProxy<CommandSender>("console") { method, args ->
                when (method.name) {
                    "sendMessage" -> { fromConsole.add(args.last() as Component); null }
                    else -> unsupported(method)
                }
            }
            language.sendGameplay(f.stranger.player, "placement.success")
            language.sendCommand(f.installer.player, "commands.saved")
            language.sendCommand(console, "commands.saved")
            assertEquals("100% / stranger! / %missing_value%", plain(f.stranger.actionBarMessages.single() as Component))
            assertEquals("100% / installer! / %missing_value%", plain(f.installer.chatMessages.single() as Component))
            assertEquals("100% / server! / %missing_value%", plain(fromConsole.single()))
            assertEquals(listOf<OfflinePlayer?>(f.stranger.player, f.installer.player, null), audience)
        }
    }

    @Test
    fun `external placeholders preserve formatting and resolve inside hover text`() {
        val config = ConfigLang.read(YamlConfiguration().apply {
            set("commands.saved", "<hover:show_text:'Hover %demo_name%'><green>Hello %demo_name%</green></hover>")
        })
        val language = MessageRender(config.messages, config.typeNames)
        language.externalPlaceholders = { _, text -> text.replace("%demo_name%", "Alex") }
        val rendered = language.render("commands.saved")
        assertEquals("Hello Alex", plain(rendered))
        assertEquals(NamedTextColor.GREEN, rendered.color())
        assertEquals("Hover Alex", plain(rendered.hoverEvent()?.value() as Component))
    }

    @Test
    fun `Fornax percent placeholders use PAPI alongside local action values`() {
        val template = "{type} / %fornaxcitadel_type%"
        val config = ConfigLang.read(YamlConfiguration().apply {
            set("commands.saved", template)
        })
        val language = MessageRender(config.messages, config.typeNames)
        val calls = mutableListOf<String>()
        language.externalPlaceholders = { _, text ->
            calls.add(text)
            text.replace("%fornaxcitadel_type%", "target")
        }
        assertEquals("action / target", language.plainText("commands.saved", "type" to "action"))
        assertEquals(listOf(" / %fornaxcitadel_type%"), calls)
    }

    @Test
    fun `NONE skips expansions and reload keeps the resolver until detached`() {
        val config = ConfigLang.read(YamlConfiguration().apply {
            set("breaking.damaged.text", "%demo_value%")
            set("breaking.damaged.channel", "NONE")
        })
        val language = MessageRender(config.messages, config.typeNames)
        var calls = 0
        language.externalPlaceholders = { _, text ->
            calls++
            text.replace("%demo_value%", "resolved")
        }
        PaperTestFixture().use { f ->
            language.sendGameplay(f.installer.player, "breaking.damaged")
            assertEquals(0, calls)
            assertTrue(f.installer.messages.isEmpty())
            config.reload(YamlConfiguration().apply {
                set("breaking.damaged.text", "%demo_value%/{type}")
                set("breaking.damaged.channel", "CHAT")
            })
            language.sendGameplay(f.installer.player, "breaking.damaged", "type" to "iron")
            assertEquals("resolved/iron", plain(f.installer.chatMessages.single() as Component))
            assertEquals(1, calls)
            language.externalPlaceholders = null
            assertEquals("%demo_value%/iron", language.plainText("breaking.damaged", "type" to "iron"))
            assertEquals(1, calls)
        }
    }

    @Test
    fun `a reload during delivery uses one language version for the template channel and names`() {
        PaperTestFixture().use { f ->
            val config = ConfigLang.read(YamlConfiguration().apply {
                set("placement.success.text", "Before {reinforced_name} %reload% {reinforced_name}")
                set("placement.success.channel", "CHAT")
                set("citadel-types.reinforced", "Iron")
            })
            val next = YamlConfiguration().apply {
                set("placement.success.text", "After {reinforced_name}")
                set("placement.success.channel", "ACTION_BAR")
                set("citadel-types.reinforced", "Steel")
            }
            val messages = MessageRender(config.messages, config.typeNames, CitadelPlaceholderService(f.coreGameplay, config.typeNames))
            messages.externalPlaceholders = { _, text ->
                if ("%reload%" in text) {
                    assertFalse(Thread.holdsLock(config.messages))
                    config.reload(next)
                }
                text.replace("%reload%", "→")
            }

            messages.sendGameplay(f.installer.player, "placement.success")
            messages.sendGameplay(f.installer.player, "placement.success")
            assertEquals("Before Iron → Iron", plain(f.installer.chatMessages.single() as Component))
            assertEquals("After Steel", plain(f.installer.actionBarMessages.single() as Component))
        }
    }

    private fun plain(component: Component): String = PlainTextComponentSerializer.plainText().serialize(component)
}
