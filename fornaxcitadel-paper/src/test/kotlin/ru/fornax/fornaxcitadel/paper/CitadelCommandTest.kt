package ru.fornax.fornaxcitadel.paper

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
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
        commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("remove"))
        assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
        assertEquals(0, fixture.vanillaBlockChanges)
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
            set("commands.dismantle.success", "Dismantled")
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
            set("commands.dismantle.success", "Dismantled")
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
            assertEquals(listOf("No permission", "Dismantled"), fixture.stranger.chatMessages.plainText())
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
            val messages = PaperMessages.read(YamlConfiguration().apply {
                set("commands.help.start", "Use {item} in your main hand")
                set("commands.help.info", "Inspect help")
                set("commands.help.acid", "Acid help")
                set("commands.help.acid-activate", "Activate acid")
                set("commands.help.dismantle", "Dismantle help")
                set("commands.help.give", "Give help")
                set("commands.help.admin", "Admin help")
                set("commands.help.types", "Available: {types}")
                for (operation in listOf("info", "place", "remove", "dismantle", "save")) {
                    set("commands.usage.$operation", "Usage $operation")
                }
                set("commands.usage.give", "Usage give {types}")
            })
            val commands = fixture.command(messages = messages)

            commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("help"))
            val starter = "Use minecraft:iron_ingot in your main hand"
            assertEquals(listOf(starter, "Activate acid", "Dismantle help"), fixture.installer.chatMessages.plainText())

            fixture.installer.permissions.addAll(listOf("fornaxcitadel.admin", "fornaxcitadel.info"))
            commands.onCommand(fixture.installer.player, TestCommand, "citadel", emptyArray())
            for (operation in listOf("info", "place", "remove", "dismantle", "save")) {
                commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf(operation, "extra", "extra"))
            }
            commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("give"))

            assertEquals(listOf(
                starter, "Activate acid", "Dismantle help", starter, "Inspect help", "Acid help", "Dismantle help", "Give help", "Admin help",
                "Available: reinforced, maturing, invulnerable",
                "Usage info", "Usage place", "Usage remove", "Usage dismantle", "Usage save",
                "Usage give reinforced|maturing|invulnerable"
            ), fixture.installer.chatMessages.plainText())
            assertTrue(fixture.installer.actionBarMessages.isEmpty())
        }
    }

    @Test
    fun `help and completion respect separate activation and inspection permissions`() {
        PaperTestFixture().use { f ->
            val command = f.command()
            val sender = f.installer.player
            f.installer.permissions.clear()
            f.installer.permissions.add("fornaxcitadel.info")
            command.onCommand(sender, TestCommand, "citadel", emptyArray())
            val messages = PaperMessages.defaults()
            assertEquals(listOf(messages.plainText("commands.help.info"), messages.plainText("commands.help.acid-info")),
                f.installer.chatMessages.plainText())
            assertEquals(listOf("info", "acid", "help"), command.onTabComplete(sender, TestCommand, "citadel", arrayOf("")))
            assertEquals(listOf("info"), command.onTabComplete(sender, TestCommand, "citadel", arrayOf("acid", "")))

            f.installer.permissions.clear()
            assertEquals(listOf("help"), command.onTabComplete(sender, TestCommand, "citadel", arrayOf("")))
            command.onCommand(sender, TestCommand, "citadel", arrayOf("help"))
            assertEquals(messages.plainText("commands.no-permission"), f.installer.chatMessages.plainText().last())
        }
    }

    @Test
    fun `starter example follows available item providers and skips restricted types`() {
        PaperTestFixture().use { f ->
            val custom = Key("server", "ward")
            f.citadelTypes.register(CitadelDefinition(Key("server", "basic"), emptyList(), itemKey = custom))
            val provider = TestMaterialAdapter(custom)
            val restricted = TestMaterialAdapter(Key("minecraft", "nether_star"))
            f.installer.permissions.clear()
            f.installer.permissions.add("fornaxcitadel.place")
            val messages = PaperMessages.read(YamlConfiguration().apply { set("commands.help.start", "Start with {item}") })
            val command = f.command(materials = TestMaterialRegistry(restricted, provider), messages = messages)
            command.onCommand(f.installer.player, TestCommand, "citadel", arrayOf("help"))
            assertEquals(listOf("Start with server:ward"), f.installer.chatMessages.plainText())

            f.installer.chatMessages.clear()
            f.command(materials = TestMaterialRegistry(restricted), messages = messages)
                .onCommand(f.installer.player, TestCommand, "citadel", arrayOf("help"))
            assertEquals(listOf(messages.plainText("commands.no-permission")), f.installer.chatMessages.plainText())
        }
    }

    @Test
    fun `custom info and give messages substitute values and retain numeric formatting`() {
        PaperTestFixture().use { fixture ->
            fixture.installer.permissions.addAll(listOf("fornaxcitadel.admin", "fornaxcitadel.info"))
            fixture.installer.target = fixture.block()
            fixture.place()
            val messages = PaperMessages.read(YamlConfiguration().apply {
                set("commands.info.type", "Kind={type}")
                set("commands.info.health", "HP={health};max={maximum}")
                set("commands.give.success", "Recipient={player};given={given};requested={amount}")
            })
            val itemKey = assertNotNull(fixture.citadelTypes.itemKey(PaperCitadelTypes.REINFORCED))
            val materials = TestMaterialRegistry(TestMaterialAdapter(itemKey))
            val commands = fixture.command(materials = materials, messages = messages)

            commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("info"))
            commands.onCommand(fixture.installer.player, TestCommand, "citadel",
                arrayOf("give", "reinforced", "stranger", "3"))

            assertEquals(listOf(
                "Kind=reinforced", "HP=100.0;max=100.0", "Recipient=stranger;given=3;requested=3"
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
                set("commands.player-only", "Player required")
            })
            var saves = 0
            val commands = fixture.command(messages = messages) { saves++ }

            commands.onCommand(console, TestCommand, "citadel", arrayOf("save"))
            commands.onCommand(console, TestCommand, "citadel", arrayOf("info"))
            commands.onCommand(console, TestCommand, "citadel", arrayOf("dismantle"))

            assertEquals(1, saves)
            assertEquals(listOf("Saved from console", "Player required", "Player required"), received.plainText())
        }
    }

    private fun List<Any?>.plainText(): List<String> = filterIsInstance<Component>()
        .map(PlainTextComponentSerializer.plainText()::serialize)

    private object TestCommand : Command("citadel") {
        override fun execute(sender: CommandSender, commandLabel: String, args: Array<out String>): Boolean =
            error("Only the registered command executor is exercised")
    }
}
