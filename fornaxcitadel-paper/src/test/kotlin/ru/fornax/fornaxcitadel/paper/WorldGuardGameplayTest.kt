package ru.fornax.fornaxcitadel.paper

import com.sk89q.worldedit.math.BlockVector3
import com.sk89q.worldguard.domains.Association
import com.sk89q.worldguard.protection.RegionResultSet
import com.sk89q.worldguard.protection.association.Associables
import com.sk89q.worldguard.protection.flags.StateFlag
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.bukkit.Material
import org.bukkit.block.BlockFace
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.config.PaperMessages
import ru.fornax.fornaxcitadel.paper.integration.worldguard.WorldGuardActionValidator
import ru.fornax.fornaxcitadel.paper.integration.worldguard.WorldGuardIntegration
import ru.fornax.fornaxcitadel.paper.integration.worldguard.validateWorldGuardRegions
import ru.fornax.fornaxcitadel.paper.modules.placement.BlockListType
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementSettings
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WorldGuardGameplayTest {
    private val reinforce = StateFlag("citadel-reinforce", true)
    private val claim = ProtectedCuboidRegion("claim", BlockVector3.at(0, 0, 0), BlockVector3.at(15, 64, 15))
    private val membership = mutableMapOf<UUID, Association>()
    private fun fixture(
        messages: PaperMessages = PaperMessages.defaults(),
        placement: PlacementSettings = PlacementSettings(),
        withWorldGuard: Boolean = true
    ) = PaperTestFixture(messages = messages, placementSettings = placement).also { f ->
        if (withWorldGuard) {
            val validator = WorldGuardActionValidator(f.citadels) { actor, pos, placing ->
                val regions = if (claim.contains(pos.x, pos.y, pos.z)) setOf(claim) else emptySet()
                val subject = Associables.constant(membership[actor.uniqueId] ?: Association.NON_MEMBER)
                validateWorldGuardRegions(placing, subject, RegionResultSet(regions, null), null, reinforce)
            }
            WorldGuardIntegration.register(f.actions, messages, validator, f.citadels)
        }
    }

    @Test
    fun `placement requires both claim membership and an allowed flag and retains Citadel permissions`() {
        fixture().use { f ->
            f.material(Material.STONE)
            val place = PlaceAction(f.position, PaperCitadelTypes.REINFORCED)
            fun attempt() = f.actions.runAction(f.installer.player, place)

            assertEquals(DispatchResult.Failed.DENY, attempt())
            claim.setFlag(reinforce, StateFlag.State.ALLOW)
            assertEquals(DispatchResult.Failed.DENY, attempt())
            membership[f.installer.id] = Association.OWNER
            claim.setFlag(reinforce, StateFlag.State.DENY)
            assertEquals(DispatchResult.Failed.DENY, attempt())
            assertNull(f.citadels.findProtecting(f.position))

            claim.setFlag(reinforce, null)
            f.installer.permissions.remove("fornaxcitadel.place")
            assertEquals(DispatchResult.Failed.DENY, attempt())
            f.installer.permissions.add("fornaxcitadel.place")
            assertEquals(DispatchResult.Ok, attempt())
            assertNotNull(f.citadels.findProtecting(f.position))
        }
    }

    @Test
    fun `removed member loses management and remaining member manages even when reinforcement is denied`() {
        fixture().use { f ->
            f.material(Material.STONE)
            membership[f.installer.id] = Association.MEMBER
            membership[f.stranger.id] = Association.MEMBER
            val originalOwner = f.installer.player
            val member = f.stranger.player
            val place = PlaceAction(f.position, PaperCitadelTypes.REINFORCED)
            val repair = RepairAction(f.position)
            val upgrade = UpgradeAction(f.position, PaperCitadelTypes.MATURING)
            val dismantle = DismantleAction(f.position)
            assertEquals(DispatchResult.Ok, f.actions.runAction(originalOwner, place))

            membership.remove(f.installer.id)
            f.installer.permissions.add("fornaxcitadel.admin")
            claim.setFlag(reinforce, StateFlag.State.DENY)
            for (action in listOf(repair, upgrade, dismantle)) {
                assertEquals(DispatchResult.Failed.DENY, f.actions.runAction(originalOwner, action), action.key.toString())
            }
            assertEquals(DispatchResult.Ok, f.actions.runAction(originalOwner, DamageAction(f.position, 10.0)))
            assertEquals(90.0, f.health())

            f.stranger.held = f.reinforcementStack()
            f.stranger.permissions.remove("fornaxcitadel.repair")
            assertEquals(DispatchResult.Failed.DENY, f.actions.runAction(member, repair))
            f.stranger.permissions.add("fornaxcitadel.repair")
            assertEquals(DispatchResult.Ok, f.actions.runAction(member, repair))
            assertEquals(100.0, f.health())
            f.stranger.held = f.reinforcementStack(PaperCitadelTypes.MATURING)
            assertEquals(DispatchResult.Ok, f.actions.runAction(member, upgrade))
            assertEquals(DispatchResult.Ok, f.actions.runAction(member, dismantle))
            assertNull(f.citadels.findProtecting(f.position))
        }
    }

    @Test
    fun `placing and dismantling the upper half of a door follows the claim on the lower half`() {
        fixture(placement = PlacementSettings(BlockListType.BLACKLIST, emptySet())).use { f ->
            val (lower, upper) = f.door()
            val place = PlaceAction(upper.testPosition(), PaperCitadelTypes.REINFORCED)
            val dismantle = DismantleAction(upper.testPosition())

            assertEquals(DispatchResult.Failed.DENY, f.actions.runAction(f.installer.player, place))
            membership[f.installer.id] = Association.MEMBER
            assertEquals(DispatchResult.Ok, f.actions.runAction(f.installer.player, place))
            assertEquals(lower.testPosition(), f.citadels.findProtecting(upper.testPosition())?.position)
            membership.remove(f.installer.id)
            assertEquals(DispatchResult.Failed.DENY, f.actions.runAction(f.installer.player, dismantle))
            membership[f.stranger.id] = Association.MEMBER
            assertEquals(DispatchResult.Ok, f.actions.runAction(f.stranger.player, dismantle))
            assertNull(f.citadels.findProtecting(lower.testPosition()))
        }
    }

    @Test
    fun `outside claims and without WorldGuard only the installer manages by default`() {
        for (withWorldGuard in listOf(false, true)) {
            fixture(withWorldGuard = withWorldGuard).use { f ->
                val outside = f.position.copy(y = 65)
                f.material(Material.STONE, outside)
                val place = PlaceAction(outside, PaperCitadelTypes.REINFORCED)
                val dismantle = DismantleAction(outside)
                assertEquals(DispatchResult.Ok, f.actions.runAction(f.installer.player, place))
                assertEquals(DispatchResult.Failed.ABSTAIN, f.actions.runAction(f.stranger.player, dismantle))
                assertEquals(DispatchResult.Ok, f.actions.runAction(f.installer.player, dismantle))
            }
        }
    }

    @Test
    fun `a placement denied by the region sends the configured message once`() {
        val messages = PaperMessages.read(YamlConfiguration().apply {
            set("placement.denied.text", "Region denied {type} ({type_lvl})")
            set("placement.denied.channel", "CHAT")
        })
        fixture(messages).use { f ->
            f.material(Material.STONE)
            f.installer.held = f.reinforcementStack()
            val event = PlayerInteractEvent(f.installer.player, Action.RIGHT_CLICK_BLOCK, f.installer.held,
                f.block(), BlockFace.UP, EquipmentSlot.HAND)
            dispatch(f.placementListener, event, f.plugin)

            assertNull(f.citadels.findProtecting(f.position))
            assertEquals(2, f.installer.held.amount)
            assertEquals("Region denied fornaxcitadel:reinforced (2)",
                PlainTextComponentSerializer.plainText().serialize(f.installer.chatMessages.single() as Component))
            assertEquals(1, f.installer.messages.size)
        }
    }
}
