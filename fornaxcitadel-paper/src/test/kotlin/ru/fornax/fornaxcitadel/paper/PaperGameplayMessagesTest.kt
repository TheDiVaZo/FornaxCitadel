package ru.fornax.fornaxcitadel.paper

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.event.Event
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.config.ConfigLang
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageModifier
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaperGameplayMessagesTest {
    @Test
    fun `placement and damage rules report an isolated denial once`() {
        val language = ConfigLang.read(YamlConfiguration().apply {
            set("placement.denied.text", "Cannot place {type_key}")
            set("breaking.denied.text", "Cannot destroy")
        })
        PaperTestFixture(placementSettings = PlacementSettings(blocks = emptySet()), language = language).use { f ->
            val player = f.installer
            val type = PaperCitadelTypes.REINFORCED
            val placement = PlaceAction(f.position, type)
            assertEquals(DispatchResult.Failed.DENY, f.actions.runAction(player.player, placement))
            assertDelivery(player, "ACTION_BAR", "Cannot place ${type.asString()}")

            f.place()
            val destroy = DamageAction(f.position, 0.0, DamageAction.Mode.DESTROY)
            assertEquals(DispatchResult.Failed.DENY, f.actions.runAction(player.player, destroy))
            assertDelivery(player, "ACTION_BAR", "Cannot destroy")
        }
    }

    @Test
    fun `overlapping placement and permission denials send one message on its configured channel`() {
        val language = ConfigLang.read(YamlConfiguration().apply {
            set("placement.denied.text", "Cannot place")
            set("placement.denied.channel", "ACTION_BAR")
            set("commands.no-permission", "Missing permission")
        })
        PaperTestFixture(placementSettings = PlacementSettings(blocks = emptySet()), language = language).use { f ->
            val player = f.installer
            player.permissions.remove("fornaxcitadel.place")
            val action = PlaceAction(f.position, PaperCitadelTypes.REINFORCED)
            assertEquals(DispatchResult.Failed.DENY, f.actions.runAction(player.player, action))
            if (player.chatMessages.isEmpty()) assertDelivery(player, "ACTION_BAR", "Cannot place")
            else assertDelivery(player, "CHAT", "Missing permission")
        }
    }

    @Test
    fun `action feedback reflects committed health after damage and repair`() {
        val language = ConfigLang.read(YamlConfiguration().apply {
            set("placement.success.text", "{type} {type_health}")
            set("breaking.damaged.text", "{type_key} {type_health}")
            set("breaking.removed.text", "{type_key} {type_health}")
            set("repair.success.text", "{type} {type_health}")
            set("repair.denied.text", "{type} {old_type} {type_health}")
        })
        PaperTestFixture(language = language).use { f ->
            val type = PaperCitadelTypes.REINFORCED
            val name = type.asString()
            f.installer.permissions.add("fornaxcitadel.admin")
            f.installer.held = f.reinforcementStack()
            assertTrue(f.actions.runAction(f.installer.player, PlaceAction(f.position, type)).isSuccess)
            assertDelivery(f.installer, "ACTION_BAR", "$name 100")
            assertFalse(f.actions.runAction(f.installer.player, RepairAction(f.position)).isSuccess)
            assertDelivery(f.installer, "ACTION_BAR", "$name $name 100")

            f.coreGameplay.health.registerModifier { _, _, amount -> amount * 2 }
            val hit = DamageAction(f.position, 6.25)
            assertTrue(f.actions.runAction(f.stranger.player, hit).isSuccess)
            assertDelivery(f.stranger, "ACTION_BAR", "$name 87.5")
            assertTrue(f.actions.runAction(f.stranger.player, hit).isSuccess)
            assertDelivery(f.stranger, "ACTION_BAR", "$name 75")
            assertTrue(f.actions.runAction(f.installer.player, RepairAction(f.position)).isSuccess)
            assertDelivery(f.installer, "ACTION_BAR", "$name 100")

            assertTrue(f.actions.runAction(f.installer.player, RemoveAction(f.position)).isSuccess)
            assertDelivery(f.installer, "ACTION_BAR", "$name 100")
            f.place()
            assertTrue(f.actions.runAction(f.stranger.player, DamageAction(f.position, 100.0)).isSuccess)
            assertDelivery(f.stranger, "ACTION_BAR", "$name 0")
        }
    }

    @Test
    fun `upgrade feedback uses the original and destination types through rejection and commit`() {
        val language = ConfigLang.read(YamlConfiguration().apply {
            set("upgrade.denied.text", "{old_type_name} → {type_name}")
            set("upgrade.success.text", "{old_type} {old_type_lvl} {type} {type_lvl} {type_health}")
        })
        PaperTestFixture(language = language).use { f ->
            f.place()
            val source = PaperCitadelTypes.REINFORCED
            val destination = PaperCitadelTypes.MATURING
            val action = UpgradeAction(f.position, destination)
            assertFalse(f.actions.runAction(f.installer.player, action).isSuccess)
            assertDelivery(f.installer, "ACTION_BAR", "Железное укрепление → Созревающее укрепление")
            f.installer.held = f.reinforcementStack(destination)
            assertTrue(f.actions.runAction(f.installer.player, action).isSuccess)
            assertDelivery(f.installer, "ACTION_BAR", "${source.asString()} 2 ${destination.asString()} 4 40")
        }
    }

    @Test
    fun `placement routing preserves consumption and rejected interaction behavior`() {
        for (channel in CHANNELS) {
            val language = language(
                "placement.success" to channel,
                "placement.denied" to channel,
                "placement.invalid-block" to channel
            )
            PaperTestFixture(language = language).use { fixture ->
                fixture.installer.held = fixture.reinforcementStack()
                fixture.installer.failIfActionBarDisabled(channel)
                val placed = fixture.interact()

                dispatch(fixture.placementListener, placed, fixture.plugin)

                assertNotNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
                assertEquals(1, fixture.installer.held.amount)
                assertEquals(Event.Result.DENY, placed.useInteractedBlock())
                assertEquals(Event.Result.DENY, placed.useItemInHand())
                assertDelivery(fixture.installer, channel, "placement.success")

                dispatch(fixture.placementListener, fixture.interact(), fixture.plugin)

                assertEquals(1, fixture.installer.held.amount)
                assertEquals(100.0, fixture.health())
                assertDelivery(fixture.installer, "NONE", "")

                dispatch(fixture.placementListener, fixture.interact(fixture.block(x = Int.MAX_VALUE)), fixture.plugin)

                assertEquals(1, fixture.installer.held.amount)
                assertDelivery(fixture.installer, channel, "placement.invalid-block")
            }
        }
    }

    @Test
    fun `failed success message delivery still publishes and consumes the placement item once`() {
        PaperTestFixture().use { fixture ->
            fixture.installer.actionBarFailure = IllegalStateException("Delivery failed")
            fixture.installer.held = fixture.reinforcementStack()
            var events = 0
            fixture.onExecuted(PlaceAction::class.java) { _, _ -> events++ }

            dispatch(fixture.placementListener, fixture.interact(), fixture.plugin)

            assertNotNull(fixture.citadels.findExact(fixture.position))
            assertEquals(1, fixture.installer.held.amount)
            assertEquals(1, events)
        }
    }

    @Test
    fun `damage and removal routing preserve health and break the block after removal`() {
        for (channel in CHANNELS) {
            val language = language("breaking.damaged" to channel, "breaking.removed" to channel)
            PaperTestFixture(language = language).use { fixture ->
                fixture.place()
                fixture.playerDamage.register(PlayerDamageModifier { _, _, _ -> 50.0 })
                fixture.stranger.failIfActionBarDisabled(channel)

                val hit = fixture.breakBlock()

                assertTrue(hit.isCancelled)
                assertEquals(50.0, fixture.health())
                assertDelivery(fixture.stranger, channel, "breaking.damaged")

                val lethal = fixture.breakBlock()

                assertTrue(lethal.isCancelled)
                assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
                assertEquals(1, fixture.vanillaBlockChanges)
                assertEquals(fixture.stranger.player to fixture.block(), fixture.playerBreaks.single())
                assertDelivery(fixture.stranger, channel, "breaking.removed")
                assertFalse(fixture.breakBlock().isCancelled)
                assertDelivery(fixture.stranger, "NONE", "")
            }
        }
    }

    @Test
    fun `unavailable data and permission rejection remain protected in every channel`() {
        for (channel in CHANNELS) {
            val language = language("breaking.chunk-unavailable" to channel, "breaking.denied" to channel)
            PaperTestFixture(load = false, language = language).use { fixture ->
                fixture.stranger.failIfActionBarDisabled(channel)
                val mining = BlockDamageEvent(fixture.stranger.player, fixture.block(), BlockFace.UP,
                    fixture.stranger.held, false)

                dispatch(fixture.breakingListener, mining, fixture.plugin)

                assertTrue(mining.isCancelled)
                assertDelivery(fixture.stranger, channel, "breaking.chunk-unavailable")
                assertTrue(fixture.breakBlock().isCancelled)
                assertDelivery(fixture.stranger, channel, "breaking.chunk-unavailable")

                fixture.manager.loadChunk(fixture.worldId, 0, 0).join()
                fixture.place()
                fixture.stranger.permissions.remove("fornaxcitadel.damage")

                assertTrue(fixture.breakBlock().isCancelled)
                assertEquals(100.0, fixture.health())
                assertEquals(0, fixture.vanillaBlockChanges)
                val feedback = PlainTextComponentSerializer.plainText().serialize(fixture.messages.render("commands.no-permission"))
                assertDelivery(fixture.stranger, "CHAT", feedback)
            }
        }
    }

    @Test
    fun `internal failures use their configured channel without consuming items or damaging blocks`() {
        for (channel in CHANNELS) {
            val language = language("placement.error" to channel, "breaking.error" to channel)
            PaperTestFixture(language = language).use { fixture ->
                fixture.place()
                fixture.installer.held = fixture.reinforcementStack()
                fixture.installer.failIfActionBarDisabled(channel)
                fixture.stranger.failIfActionBarDisabled(channel)
                fixture.actions.rule(PlaceAction::class.java) { _, _ ->
                    throw IllegalStateException("Placement validation failed")
                }

                dispatch(fixture.placementListener, fixture.interact(fixture.block(x = 3)), fixture.plugin)

                assertNull(fixture.manager.findCitadel(fixture.worldId, 3, 64, 2))
                assertEquals(2, fixture.installer.held.amount)
                assertDelivery(fixture.installer, channel, "placement.error")

                fixture.playerDamage.register(PlayerDamageModifier { _, _, _ -> Double.NaN })

                assertTrue(fixture.breakBlock().isCancelled)
                assertEquals(100.0, fixture.health())
                assertEquals(0, fixture.vanillaBlockChanges)
                assertDelivery(fixture.stranger, channel, "breaking.error")
            }
        }
    }

    @Test
    fun `each outcome selects its own channel independently`() {
        val language = language(
            "placement.success" to "CHAT",
            "placement.denied" to "NONE",
            "breaking.damaged" to "ACTION_BAR",
            "breaking.removed" to "CHAT"
        )
        PaperTestFixture(language = language).use { fixture ->
            fixture.installer.held = fixture.reinforcementStack()
            fixture.playerDamage.register(PlayerDamageModifier { _, _, _ -> 50.0 })

            dispatch(fixture.placementListener, fixture.interact(), fixture.plugin)
            assertDelivery(fixture.installer, "CHAT", "placement.success")
            dispatch(fixture.placementListener, fixture.interact(), fixture.plugin)
            assertDelivery(fixture.installer, "NONE", "placement.denied")
            fixture.breakBlock()
            assertDelivery(fixture.stranger, "ACTION_BAR", "breaking.damaged")
            fixture.breakBlock()
            assertDelivery(fixture.stranger, "CHAT", "breaking.removed")
        }
    }

    private fun language(vararg channels: Pair<String, String>): ConfigLang =
        ConfigLang.read(YamlConfiguration().apply {
            for ((key, channel) in channels) {
                set("$key.text", key)
                set("$key.channel", channel)
            }
        })

    private fun PaperTestFixture.interact(block: Block = block()) = PlayerInteractEvent(
        installer.player, Action.RIGHT_CLICK_BLOCK, installer.held, block, BlockFace.UP, EquipmentSlot.HAND
    )

    private fun PaperTestFixture.breakBlock(): BlockBreakEvent =
        BlockBreakEvent(block(), stranger.player).also { dispatch(breakingListener, it, plugin) }

    private fun TestPlayer.failIfActionBarDisabled(channel: String) {
        if (channel == "NONE") actionBarFailure = IllegalStateException("Disabled messages must not be sent")
    }

    private fun assertDelivery(player: TestPlayer, channel: String, text: String) {
        fun List<Any?>.plain() = map { PlainTextComponentSerializer.plainText().serialize(it as Component) }
        val expected = if (channel == "NONE") emptyList() else listOf(text)
        assertEquals(if (channel == "CHAT") expected else emptyList(), player.chatMessages.plain())
        assertEquals(if (channel == "ACTION_BAR") expected else emptyList(), player.actionBarMessages.plain())
        assertEquals(expected, player.messages.plain())
        player.chatMessages.clear()
        player.actionBarMessages.clear()
        player.messages.clear()
    }

    private companion object {
        val CHANNELS = listOf("CHAT", "ACTION_BAR", "NONE")
    }
}
