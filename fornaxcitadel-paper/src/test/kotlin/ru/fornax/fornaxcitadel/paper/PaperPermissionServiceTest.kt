package ru.fornax.fornaxcitadel.paper

import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result as Vote
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import kotlin.test.Test
import kotlin.test.assertEquals
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.paper.modules.permission.PaperPermissionValidator

class PaperPermissionServiceTest {
    @Test
    fun `each missing player node vetoes while admin satisfies the operation permissions`() = PaperTestFixture().use { f ->
        val checks = PaperPermissionValidator(f.coreGameplay.healthFacade)
        val cases = listOf(
            PlaceAction(f.position, PaperCitadelTypes.REINFORCED) to setOf("place"),
            DismantleAction(f.position) to setOf("dismantle"), DamageAction(f.position, 1.0) to setOf("damage"),
            RepairAction(f.position) to setOf("repair"),
            UpgradeAction(f.position, PaperCitadelTypes.MATURING) to setOf("repair", "place"),
            RemoveAction(f.position) to setOf("admin")
        )
        for ((action, nodes) in cases) {
            for (node in nodes) {
                f.installer.permissions.clear()
                f.installer.permissions.addAll((nodes - node).map { "fornaxcitadel." + it })
                assertEquals(Vote.DENY, checks.handle(f.installer.player, action), action.key.toString())
            }
            f.installer.permissions.clear()
            f.installer.permissions.add("fornaxcitadel.admin")
            kotlin.test.assertNotEquals(Vote.DENY, checks.handle(f.installer.player, action))
        }
    }

    @Test
    fun `territorial grants and vetoes compose with owner and mandatory permission`() {
        for (scenario in 1..6) PaperTestFixture().use { f ->
            val action: CitadelAction = when (scenario) {
                1, 2 -> PlaceAction(f.position, PaperCitadelTypes.REINFORCED)
                else -> DismantleAction(f.position).also { f.place() }
            }
            val player = if (scenario in listOf(3, 4, 6)) f.stranger else f.installer
            if (scenario == 6) player.permissions.remove("fornaxcitadel.dismantle")
            f.actions.rule(CitadelAction::class.java) { _, _ -> when (scenario) {
                2, 5 -> Vote.DENY
                4, 6 -> Vote.GRANT
                else -> Vote.ABSTAIN
            } }
            assertEquals(scenario == 1 || scenario == 4, f.actions.runAction(player.player, action).isSuccess, "scenario " + scenario)
        }
    }
}
