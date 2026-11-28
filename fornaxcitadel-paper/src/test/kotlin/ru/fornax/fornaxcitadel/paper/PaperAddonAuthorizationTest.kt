package ru.fornax.fornaxcitadel.paper

import org.bukkit.entity.Player
import org.bukkit.Material
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PaperAddonAuthorizationTest {
    @Test
    fun `region membership grants foreign dismantle while other protection can still veto`() {
        PaperTestFixture().use { f ->
            val owner = f.installer.player
            val guest = f.stranger.player
            val place = PlaceAction(f.position, PaperCitadelTypes.REINFORCED)
            val dismantle = DismantleAction(f.position)
            fun run(player: Player, action: CitadelAction) = f.actions.execute(Player::class.java, player, action)
            f.material(Material.STONE)

            assertEquals(DispatchResult.Ok, run(owner, place))
            assertEquals(DispatchResult.Failed.ABSTAIN, run(guest, dismantle))

            var inRegion = false
            f.actions.registerHandler(Player::class.java, Key("test", "region"), CitadelAction::class.java) { actor, _ ->
                when {
                    !inRegion -> Result.ABSTAIN
                    actor.uniqueId == guest.uniqueId -> Result.GRANT
                    else -> Result.DENY
                }
            }
            assertEquals(DispatchResult.Failed.ABSTAIN, run(guest, dismantle))
            inRegion = true
            assertEquals(DispatchResult.Failed.DENY, run(owner, dismantle))
            val lock = Key("test", "chest_lock")
            f.actions.registerHandler(Player::class.java, lock, DismantleAction::class.java) { _, _ -> Result.DENY }
            assertEquals(DispatchResult.Failed.DENY, run(guest, dismantle))
            assertNotNull(f.citadels.findProtecting(f.position))
            f.actions.unregisterHandler(Player::class.java, lock)

            f.stranger.permissions.remove("fornaxcitadel.dismantle")
            assertEquals(DispatchResult.Failed.DENY, run(guest, dismantle))
            f.stranger.permissions.add("fornaxcitadel.dismantle")
            assertEquals(DispatchResult.Ok, run(guest, dismantle))
            assertNull(f.citadels.findProtecting(f.position))
            assertEquals(DispatchResult.Failed.DENY, run(owner, place))
        }
    }

    @Test
    fun `a biome restriction controls its own admin exception`() {
        PaperTestFixture().use { f ->
            val admin = f.installer.player
            f.installer.permissions.clear()
            f.installer.permissions.add("fornaxcitadel.admin")
            f.material(Material.STONE)
            val place = PlaceAction(f.position, PaperCitadelTypes.REINFORCED)
            var bypass = false
            f.actions.registerHandler(Player::class.java, Key("test", "biome"), PlaceAction::class.java) { actor, _ ->
                if (bypass && actor.hasPermission("fornaxcitadel.admin")) Result.ABSTAIN else Result.DENY
            }

            assertEquals(DispatchResult.Failed.DENY, f.actions.execute(Player::class.java, admin, place))
            assertNull(f.citadels.findProtecting(f.position))
            bypass = true
            assertEquals(DispatchResult.Ok, f.actions.execute(Player::class.java, admin, place))
        }
    }
}
