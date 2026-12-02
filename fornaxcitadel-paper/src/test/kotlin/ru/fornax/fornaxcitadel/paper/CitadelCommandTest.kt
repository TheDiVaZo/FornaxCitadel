package ru.fornax.fornaxcitadel.paper

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.configuration.file.YamlConfiguration
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinition
import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import org.bukkit.entity.Player
import ru.fornax.fornaxcitadel.paper.config.PaperMessages
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CitadelCommandTest {
    @Test
    fun `admin commands reject unauthorized callers before target lookup or save`() {
        val fixture = PaperTestFixture()
        fixture.installer.target = fixture.block()
        var saves = 0
        val commands = fixture.command { saves++ }

        commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("place", "invulnerable"))
        commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("save"))

        assertEquals(0, fixture.installer.targetLookups)
        assertEquals(0, saves)
        assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
    }

    @Test
    fun `admin target placement and removal go through core and leave the block intact`() {
        val fixture = PaperTestFixture()
        fixture.installer.permissions.add("fornaxcitadel.admin")
        fixture.installer.target = fixture.block()
        val commands = fixture.command()

        commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("place", "invulnerable"))

        val placed = assertNotNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
        assertEquals(PaperCitadelTypes.INVULNERABLE, placed.getComponent(CitadelKind::class.java)?.definitionKey)
        assertEquals(fixture.installer.id, placed.getComponent(CitadelOwner::class.java)?.playerId)
        assertEquals(fixture.citadelTypes.itemKey(PaperCitadelTypes.INVULNERABLE),
            fixture.citadelTypes.itemKey(placed))
        val context = PlaceholderContext(type = fixture.typeSnapshot())
        commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("remove"))
        assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
        assertEquals(0, fixture.vanillaBlockChanges)
        val language = fixture.messages
        assertEquals(listOf(language.plainText("placement.success", context), language.plainText("breaking.removed", context)),
            fixture.installer.actionBarMessages.plainText())
        assertTrue(fixture.installer.chatMessages.isEmpty())
    }

    @Test
    fun `rejected target commands use the configured action feedback`() {
        val messages = PaperMessages.read(YamlConfiguration().apply {
            set("placement.denied.text", "Placement denied")
            set("breaking.denied.text", "Removal denied")
            set("breaking.denied.channel", "CHAT")
            set("dismantle.denied.text", "Dismantling denied")
        })
        PaperTestFixture(messages = messages).use { fixture ->
            val player = fixture.installer
            player.permissions.add("fornaxcitadel.admin")
            player.gameMode = GameMode.SPECTATOR
            player.target = fixture.block()
            val commands = fixture.command(messages = messages)
            commands.onCommand(player.player, TestCommand, "citadel", arrayOf("place", "invulnerable"))
            commands.onCommand(player.player, TestCommand, "citadel", arrayOf("remove"))
            commands.onCommand(player.player, TestCommand, "citadel", arrayOf("dismantle"))

            assertEquals(listOf("Placement denied", "Dismantling denied"), player.actionBarMessages.plainText())
            assertEquals(listOf("Removal denied"), player.chatMessages.plainText())
        }
    }

    @Test
    fun `addon type without item or level is visible to commands and dismantles without a refund`() {
        PaperTestFixture().use { f ->
            val messages = PaperMessages.read(YamlConfiguration().apply {
                set("commands.give.missing-item", "No item for {type}")
            })
            val commands = f.command(messages = messages)
            val key = Key("addon", "reinforced")
            f.coreGameplay.definitions.register(CitadelDefinition(key, emptyList()))
            f.installer.permissions.add("fornaxcitadel.admin")
            f.installer.target = f.block()
            val sender = f.installer.player
            assertEquals(listOf(key.asString()), commands.onTabComplete(sender, TestCommand, "citadel", arrayOf("place", "addon:")))

            commands.onCommand(sender, TestCommand, "citadel", arrayOf("give", key.asString()))
            assertEquals(listOf("No item for addon:reinforced"), f.installer.chatMessages.plainText())
            assertTrue(f.installer.addedItems.isEmpty())
            commands.onCommand(sender, TestCommand, "citadel", arrayOf("place", key.asString()))
            assertEquals(key, f.citadels.findExact(f.position)?.getComponent(CitadelKind::class.java)?.definitionKey)
            commands.onCommand(sender, TestCommand, "citadel", arrayOf("dismantle"))
            assertNull(f.citadels.findExact(f.position))
            assertTrue(f.droppedItems.isEmpty())
        }
    }

    @Test
    fun `an ordinary owner can dismantle through the command and receives configured chat feedback`() {
        val messages = PaperMessages.read(YamlConfiguration().apply {
            set("dismantle.success.text", "Dismantled")
            set("dismantle.success.channel", "CHAT")
        })
        PaperTestFixture(dismantleSettings = DismantleSettings(0.0), messages = messages).use { fixture ->
            fixture.place()
            fixture.installer.target = fixture.block()
            val commands = fixture.command(messages = messages)
            assertFalse("fornaxcitadel.admin" in fixture.installer.permissions)
            assertEquals(listOf("dismantle"), commands.onTabComplete(
                fixture.installer.player, TestCommand, "citadel", arrayOf("dis")))

            commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("dismantle"))

            assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
            assertEquals(Material.STONE, fixture.block().type)
            assertTrue(fixture.playerBreaks.isEmpty())
            assertEquals(Material.IRON_INGOT, fixture.droppedItems.single().second.type)
            assertEquals(listOf("Dismantled"), fixture.installer.chatMessages.plainText())
            assertTrue(fixture.installer.actionBarMessages.isEmpty())
        }
    }

    @Test
    fun `administrator can dismantle another player's block without the operation node`() {
        val messages = PaperMessages.read(YamlConfiguration().apply {
            set("dismantle.success.text", "Dismantled")
            set("commands.no-permission", "No permission")
        })
        PaperTestFixture(messages = messages).use { fixture ->
            fixture.place()
            fixture.stranger.target = fixture.block()
            fixture.stranger.permissions.remove("fornaxcitadel.dismantle")
            val commands = fixture.command(messages = messages)
            commands.onCommand(fixture.stranger.player, TestCommand, "citadel", arrayOf("dismantle"))
            assertNotNull(fixture.citadels.findProtecting(fixture.position))
            assertEquals(1, fixture.stranger.targetLookups)
            assertEquals(listOf("No permission"), fixture.stranger.chatMessages.plainText())

            fixture.stranger.permissions.add("fornaxcitadel.admin")
            assertEquals(listOf("dismantle"), commands.onTabComplete(
                fixture.stranger.player, TestCommand, "citadel", arrayOf("dis")))
            commands.onCommand(fixture.stranger.player, TestCommand, "citadel", arrayOf("dismantle"))

            assertNull(fixture.citadels.findProtecting(fixture.position))
            assertEquals(Material.STONE, fixture.block().type)
            assertEquals(listOf("No permission"), fixture.stranger.chatMessages.plainText())
            assertEquals(listOf("Dismantled"), fixture.stranger.actionBarMessages.plainText())
        }
    }

    @Test
    fun `command reports abstention and a missing executor once`() {
        val messages = PaperMessages.read(YamlConfiguration().apply {
            set("commands.no-permission", "No grant")
            set("commands.no-executor", "Missing executor")
        })
        PaperTestFixture(messages = messages).use { fixture ->
            fixture.place()
            fixture.stranger.target = fixture.block()
            val command = fixture.command(messages = messages)

            command.onCommand(fixture.stranger.player, TestCommand, "citadel", arrayOf("dismantle"))
            fixture.actions.unregisterExecutor(Player::class.java, DismantleAction::class.java)
            command.onCommand(fixture.stranger.player, TestCommand, "citadel", arrayOf("dismantle"))

            assertEquals(listOf("No grant", "Missing executor"), fixture.stranger.messages.plainText())
            assertNotNull(fixture.citadels.findProtecting(fixture.position))
        }
    }

    @Test
    fun `missing target and invalid give quantity do not mutate state`() {
        val fixture = PaperTestFixture()
        fixture.installer.permissions.add("fornaxcitadel.admin")
        val commands = fixture.command()

        commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("place", "invulnerable"))
        commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("give", "invulnerable", "installer", "0"))

        assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
        assertEquals(0, fixture.installer.held.amount)
        assertTrue(fixture.installer.messages.isNotEmpty())
    }

    @Test
    fun `custom help and usage remain in chat for ordinary players and administrators`() {
        PaperTestFixture().use { fixture ->
            val help = "Inspect with /citadel info\nAdmin commands\n/citadel save"
            val messages = PaperMessages.read(YamlConfiguration().apply {
                set("commands.help", help)
                for (operation in listOf("info", "place", "remove", "dismantle", "save")) {
                    set("commands.usage.$operation", "Usage $operation")
                }
                set("commands.usage.give", "Usage give {types}")
            })
            val commands = fixture.command(messages = messages)

            commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("help"))
            assertEquals(listOf(help), fixture.installer.chatMessages.plainText())

            fixture.installer.permissions.addAll(listOf("fornaxcitadel.admin", "fornaxcitadel.info"))
            commands.onCommand(fixture.installer.player, TestCommand, "citadel", emptyArray())
            for (operation in listOf("info", "place", "remove", "dismantle", "save")) {
                commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf(operation, "extra", "extra"))
            }
            commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("give"))

            assertEquals(listOf(
                help, help,
                "Usage info", "Usage place", "Usage remove", "Usage dismantle", "Usage save",
                "Usage give reinforced|maturing|invulnerable"
            ), fixture.installer.chatMessages.plainText())
            assertTrue(fixture.installer.actionBarMessages.isEmpty())
        }
    }

    @Test
    fun `removing inspection permission changes completion and keeps the full help text`() {
        PaperTestFixture().use { f ->
            val command = f.command()
            val sender = f.installer.player
            f.installer.permissions.clear()
            f.installer.permissions.addAll(listOf("fornaxcitadel.help", "fornaxcitadel.info"))
            command.onCommand(sender, TestCommand, "citadel", emptyArray())
            val help = PaperMessages.defaults().plainText("commands.help")
            assertEquals(listOf(help), f.installer.chatMessages.plainText())
            assertEquals(listOf("info", "acid", "help"), command.onTabComplete(sender, TestCommand, "citadel", arrayOf("")))
            assertEquals(listOf("info"), command.onTabComplete(sender, TestCommand, "citadel", arrayOf("acid", "")))

            f.installer.permissions.remove("fornaxcitadel.info")
            assertEquals(listOf("help"), command.onTabComplete(sender, TestCommand, "citadel", arrayOf("")))
            command.onCommand(sender, TestCommand, "citadel", arrayOf("help"))
            assertEquals(listOf(help, help), f.installer.chatMessages.plainText())
        }
    }

    @Test
    fun `revoking help blocks both labels and removes hints without blocking info`() {
        PaperTestFixture().use { f ->
            val player = f.installer
            player.permissions.remove("fornaxcitadel.help")
            player.permissions.add("fornaxcitadel.info")
            player.target = f.block()
            val messages = PaperMessages.read(YamlConfiguration().apply {
                set("commands.unknown-command-without-help", "Unknown operation")
            })
            val command = f.command(messages = messages)
            for (label in listOf("citadel", "fcitadel")) {
                assertTrue(command.onTabComplete(player.player, TestCommand, label, arrayOf("he")).isEmpty())
                command.onCommand(player.player, TestCommand, label, emptyArray())
                command.onCommand(player.player, TestCommand, label, arrayOf("help"))
                command.onCommand(player.player, TestCommand, label, arrayOf("unknown"))
                command.onCommand(player.player, TestCommand, label, arrayOf("info"))
                assertEquals(listOf(
                    messages.plainText("commands.no-permission"), messages.plainText("commands.no-permission"),
                    "Unknown operation", messages.plainText("commands.info-not-reinforced")
                ), player.chatMessages.plainText())
                player.chatMessages.clear()
            }
        }
    }

    @Test
    fun `operators and administrators can open help without the help node`() {
        PaperTestFixture().use { f ->
            val operator = f.installer
            operator.permissions.clear()
            operator.isOp = true
            val admin = f.stranger
            admin.permissions.clear()
            admin.permissions.add("fornaxcitadel.admin")
            val command = f.command()
            val messages = PaperMessages.defaults()

            for (player in listOf(operator, admin)) {
                assertEquals(listOf("help"), command.onTabComplete(player.player, TestCommand, "citadel", arrayOf("he")))
                command.onCommand(player.player, TestCommand, "citadel", arrayOf("help"))
                assertEquals(listOf(messages.plainText("commands.help")), player.chatMessages.plainText())
                command.onCommand(player.player, TestCommand, "citadel", arrayOf("unknown"))
                assertEquals(messages.plainText("commands.unknown-command"), player.chatMessages.plainText().last())
            }
        }
    }

    @Test
    fun `custom info and give messages substitute values and retain numeric formatting`() {
        PaperTestFixture().use { fixture ->
            fixture.installer.permissions.addAll(listOf("fornaxcitadel.admin", "fornaxcitadel.info"))
            fixture.installer.target = fixture.block()
            fixture.place()
            val messages = PaperMessages.read(YamlConfiguration().apply {
                set("commands.info", "HP={health}\nKind={type} ({type_key}, level {type_lvl})")
                set("commands.give.success", "Recipient={player};given={given};requested={amount};item={reinforced_item}")
            })
            val itemKey = assertNotNull(fixture.citadelTypes.itemKey(PaperCitadelTypes.REINFORCED))
            val materials = TestMaterialRegistry(TestMaterialAdapter(itemKey))
            val commands = fixture.command(materials = materials, messages = messages)

            commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("info"))
            commands.onCommand(fixture.installer.player, TestCommand, "citadel",
                arrayOf("give", "reinforced", "stranger", "3"))

            assertEquals(listOf(
                "HP=100.0 / 100.0\nKind=reinforced (fornaxcitadel:reinforced, level 2)",
                "Recipient=stranger;given=3;requested=3;item=${itemKey.asString()}"
            ), fixture.installer.chatMessages.plainText())
            assertEquals(3, fixture.stranger.addedItems.single().amount)
            assertTrue(fixture.installer.actionBarMessages.isEmpty())
        }
    }

    @Test
    fun `unknown type arguments stay literal in both configured text formats`() {
        for ((format, template) in listOf(
            "MINIMESSAGE" to "<yellow>Unknown {type}</yellow>",
            "LEGACY" to "&eUnknown {type}"
        )) {
            PaperTestFixture().use { fixture ->
                fixture.installer.permissions.add("fornaxcitadel.admin")
                fixture.installer.target = fixture.block()
                val messages = PaperMessages.read(YamlConfiguration().apply {
                    set("format", format)
                    set("commands.unknown-type", template)
                })
                val commands = fixture.command(messages = messages)
                val argument = "<red>unregistered</red>&a"

                commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("place", argument))

                assertEquals(listOf("Unknown $argument"), fixture.installer.chatMessages.plainText(), format)
                assertTrue(fixture.installer.actionBarMessages.isEmpty())
                assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
            }
        }
    }

    @Test
    fun `reload validates permission and arguments before reading files and explains a failure`() {
        PaperTestFixture().use { fixture ->
            val messages = PaperMessages.read(YamlConfiguration().apply {
                set("commands.no-permission", "Denied")
                set("commands.usage.reload", "Usage: reload")
                set("commands.reload-failed", "Rejected: {reason}")
            })
            var attempts = 0
            val commands = fixture.command(messages = messages, reload = {
                attempts++
                error("invalid refund chance")
            })
            val sender = fixture.installer.player
            assertTrue(commands.onTabComplete(sender, TestCommand, "citadel", arrayOf("rel")).isEmpty())
            commands.onCommand(sender, TestCommand, "citadel", arrayOf("reload"))
            fixture.installer.permissions.add("fornaxcitadel.admin")
            assertEquals(listOf("reload"), commands.onTabComplete(sender, TestCommand, "citadel", arrayOf("rel")))
            commands.onCommand(sender, TestCommand, "citadel", arrayOf("reload", "extra"))
            assertEquals(0, attempts)
            commands.onCommand(sender, TestCommand, "citadel", arrayOf("reload"))
            assertEquals(1, attempts)
            assertEquals(listOf("Denied", "Usage: reload", "Rejected: invalid refund chance"),
                fixture.installer.chatMessages.plainText())
        }
    }

    @Test
    fun `console receives configured command messages through chat`() {
        PaperTestFixture().use { fixture ->
            val received = mutableListOf<Any?>()
            val console = paperProxy<CommandSender>("console") { method, args ->
                when (method.name) {
                    "hasPermission" -> true
                    "sendMessage" -> { received.add(args.lastOrNull()); null }
                    else -> unsupported(method)
                }
            }
            val messages = PaperMessages.read(YamlConfiguration().apply {
                set("commands.saved", "Saved from console")
                set("commands.reloaded", "Reloaded from console")
                set("commands.player-only", "Player required")
            })
            var saves = 0
            var reloads = 0
            val commands = fixture.command(messages = messages, reload = { reloads++ }) { saves++ }

            commands.onCommand(console, TestCommand, "citadel", arrayOf("save"))
            commands.onCommand(console, TestCommand, "citadel", arrayOf("reload"))
            commands.onCommand(console, TestCommand, "citadel", arrayOf("info"))
            commands.onCommand(console, TestCommand, "citadel", arrayOf("dismantle"))

            assertEquals(1, saves)
            assertEquals(1, reloads)
            assertEquals(listOf("Saved from console", "Reloaded from console", "Player required", "Player required"),
                received.plainText())
        }
    }

    private fun List<Any?>.plainText(): List<String> = filterIsInstance<Component>()
        .map(PlainTextComponentSerializer.plainText()::serialize)

    private object TestCommand : Command("citadel") {
        override fun execute(sender: CommandSender, commandLabel: String, args: Array<out String>): Boolean =
            error("Only the registered command executor is exercised")
    }
}
