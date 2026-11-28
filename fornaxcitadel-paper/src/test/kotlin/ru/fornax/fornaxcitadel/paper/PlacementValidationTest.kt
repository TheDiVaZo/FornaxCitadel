package ru.fornax.fornaxcitadel.paper

import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result as Vote
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import org.bukkit.Material
import org.bukkit.block.BlockFace
import org.bukkit.command.Command
import org.bukkit.command.CommandSender
import org.bukkit.event.Event
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.paper.modules.permission.PaperPermissionValidator
import ru.fornax.fornaxcitadel.paper.modules.placement.BlockListType
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementBlockListValidator
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.isReinforceable
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlacementValidationTest {
    @Test
    fun `physical predicate rejects piston parts liquids air and items but accepts other solid blocks`() {
        for (material in listOf(Material.PISTON, Material.STICKY_PISTON, Material.PISTON_HEAD, Material.MOVING_PISTON,
            Material.AIR, Material.CAVE_AIR, Material.VOID_AIR, Material.WATER, Material.LAVA,
            Material.AMETHYST_SHARD, Material.DIAMOND)) {
            assertFalse(material.isReinforceable(), material.name)
        }
        for (material in listOf(Material.STONE, Material.SAND, Material.CHEST, Material.BEDROCK,
            Material.OAK_PLANKS, Material.STONE_SLAB)) {
            assertTrue(material.isReinforceable(), material.name)
        }
    }

    @Test
    fun `whitelist blacklist and empty lists use exact membership with unresolved materials treated as unlisted`() {
        val fixture = PaperTestFixture()
        val stone = fixture.block()
        val sand = fixture.block(3, 64, 2)
        fixture.material(Material.SAND, CitadelPosition(fixture.worldId, 3, 64, 2))
        val white = PlacementBlockListValidator(fixture.server, fixture.materials, BlockListType.WHITELIST, setOf(STONE))
        val black = PlacementBlockListValidator(fixture.server, fixture.materials, BlockListType.BLACKLIST, setOf(STONE))

        assertTrue(white.isAllowed(stone))
        assertFalse(white.isAllowed(sand))
        assertFalse(black.isAllowed(stone))
        assertTrue(black.isAllowed(sand))
        assertFalse(PlacementBlockListValidator(fixture.server, fixture.materials,
            BlockListType.WHITELIST, emptySet()).isAllowed(stone))
        assertTrue(PlacementBlockListValidator(fixture.server, fixture.materials,
            BlockListType.BLACKLIST, emptySet()).isAllowed(stone))

        val unresolved = TestMaterialRegistry()
        assertFalse(PlacementBlockListValidator(fixture.server, unresolved,
            BlockListType.WHITELIST, setOf(STONE)).isAllowed(stone))
        assertTrue(PlacementBlockListValidator(fixture.server, unresolved,
            BlockListType.BLACKLIST, setOf(STONE)).isAllowed(stone))
    }

    @Test
    fun `custom block providers may register after initialization and never inherit vanilla carrier membership`() {
        val customKey = Key("thirdparty", "reinforceable_stone")
        val fixture = PaperTestFixture(placementSettings = PlacementSettings(blocks = setOf(customKey)))
        val action = fixture.placeAction()
        assertFalse(fixture.actions.runAction(fixture.installer.player, action).isSuccess)
        assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
        val custom = TestMaterialAdapter(customKey, taggedBlock = fixture.block())

        assertTrue(fixture.materials.register("thirdparty", TestMaterialRegistry(custom)))

        assertTrue(PlacementBlockListValidator(fixture.server, fixture.materials,
            BlockListType.WHITELIST, setOf(customKey)).isAllowed(fixture.block()))
        assertFalse(PlacementBlockListValidator(fixture.server, fixture.materials,
            BlockListType.WHITELIST, setOf(STONE)).isAllowed(fixture.block()))
        assertTrue(PlacementBlockListValidator(fixture.server, fixture.materials,
            BlockListType.BLACKLIST, setOf(STONE)).isAllowed(fixture.block()))
        assertFalse(PlacementBlockListValidator(fixture.server, fixture.materials,
            BlockListType.BLACKLIST, setOf(customKey)).isAllowed(fixture.block()))
        assertTrue(fixture.actions.runAction(fixture.installer.player, action).isSuccess)
        assertNotNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
    }

    @Test
    fun `physical and configured placement restrictions protect direct command and item paths`() {
        val cases = listOf(
            Material.PISTON to PlacementSettings(BlockListType.BLACKLIST, emptySet()),
            Material.SAND to PlacementSettings(blocks = setOf(STONE))
        )
        for ((rejectedMaterial, settings) in cases) {
            val fixture = PaperTestFixture(placementSettings = settings)
            fixture.material(rejectedMaterial)
            val action = fixture.placeAction()
            assertEquals(Vote.GRANT, PaperPermissionValidator(fixture.coreGameplay.healthFacade).handle(fixture.installer.player, action))
            val expected = if (rejectedMaterial == Material.PISTON) DispatchResult.Failed.EXECUTOR_FAILED else DispatchResult.Failed.DENY
            assertEquals(expected, fixture.actions.runAction(fixture.installer.player, action))

            assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))

            fixture.installer.permissions.add("fornaxcitadel.admin")
            fixture.installer.target = fixture.block()
            val commands = fixture.command()
            commands.onCommand(fixture.installer.player, TestCommand, "citadel", arrayOf("place", "reinforced"))
            assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))

            fixture.installer.held = fixture.reinforcementStack(amount = 2)
            val interaction = PlayerInteractEvent(fixture.installer.player, Action.RIGHT_CLICK_BLOCK,
                fixture.installer.held, fixture.block(), BlockFace.UP, EquipmentSlot.HAND)
            dispatch(fixture.placementListener, interaction, fixture.plugin)
            assertEquals(Event.Result.DENY, interaction.useItemInHand())
            assertEquals(2, fixture.installer.held.amount)
            assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))

            fixture.material(Material.STONE)
            assertTrue(fixture.actions.runAction(fixture.installer.player, action).isSuccess)
            assertEquals(0, fixture.vanillaBlockChanges)
        }
    }

    @Test
    fun `missing blocks provide no policy vote and fail placement without loading chunks`() {
        val fixture = PaperTestFixture()
        val validator = PlacementBlockListValidator(fixture.server, fixture.materials, BlockListType.WHITELIST, setOf(STONE))
        fun checkUnavailable(position: CitadelPosition = fixture.position) {
            val action = fixture.placeAction(position)
            assertEquals(Vote.ABSTAIN, validator.handle(fixture.installer.player, action))
            assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, fixture.actions.runAction(fixture.installer.player, action))
        }
        fixture.worldAvailable = false
        checkUnavailable()
        fixture.worldAvailable = true
        fixture.worldChunkLoaded = false
        checkUnavailable()
        fixture.worldChunkLoaded = true
        for (position in listOf(
            CitadelPosition(UUID(9L, 9L), 1, 64, 2),
            CitadelPosition(fixture.worldId, 16, 64, 2),
            CitadelPosition(fixture.worldId, 1, -65, 2),
            CitadelPosition(fixture.worldId, 1, 320, 2),
            CitadelPosition(fixture.worldId, Int.MAX_VALUE, 64, 2)
        )) {
            checkUnavailable(position)
        }
        assertEquals(0, fixture.blockLookups)
    }

    @Test
    fun `explicitly listed sand and chests can be reinforced without the old durable block restriction`() {
        for (material in listOf(Material.SAND, Material.CHEST)) {
            val fixture = PaperTestFixture(placementSettings = PlacementSettings(blocks = setOf(Key("minecraft", material.name.lowercase()))))
            fixture.material(material)

            assertTrue(fixture.actions.runAction(fixture.installer.player, fixture.placeAction()).isSuccess)

            assertNotNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
            assertEquals(0, fixture.vanillaBlockChanges)
        }
    }

    private fun PaperTestFixture.placeAction(at: CitadelPosition = position): PlaceAction =
        PlaceAction(at, PaperCitadelTypes.REINFORCED)

    private object TestCommand : Command("citadel") {
        override fun execute(sender: CommandSender, commandLabel: String, args: Array<out String>): Boolean =
            error("Only the registered command executor is exercised")
    }

    private companion object {
        val STONE = Key("minecraft", "stone")
    }
}
