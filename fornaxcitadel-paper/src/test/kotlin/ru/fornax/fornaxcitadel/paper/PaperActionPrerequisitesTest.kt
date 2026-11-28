package ru.fornax.fornaxcitadel.paper

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result as Vote
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import kotlin.test.Test
import kotlin.test.assertEquals
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import kotlin.test.assertTrue

class PaperActionPrerequisitesTest {
    @Test
    fun `authorized executors reject missing targets and unsupported coordinates`() = PaperTestFixture().use { f ->
        f.installer.permissions.add("fornaxcitadel.admin")
        f.actions.rule(CitadelAction::class.java) { _, _ -> Vote.GRANT }
        for (pos in listOf(f.position, f.position.copy(y = -65))) {
            for (action in listOf(RepairAction(pos), UpgradeAction(pos, PaperCitadelTypes.MATURING),
                DismantleAction(pos), DamageAction(pos, 1.0), RemoveAction(pos))) {
                assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, f.actions.runAction(f.installer.player, action), action.key.toString())
            }
        }
    }

    @Test
    fun `upgrade requires a known higher destination even for an administrator`() = PaperTestFixture().use { f ->
        f.place()
        val target = checkNotNull(f.citadels.findProtecting(f.position))
        f.installer.permissions.add("fornaxcitadel.admin")
        f.actions.rule(UpgradeAction::class.java) { _, _ -> Vote.GRANT }
        for (key in listOf(PaperCitadelTypes.REINFORCED, Key("test", "missing"))) {
            assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, f.actions.runAction(f.installer.player, UpgradeAction(f.position, key)))
            assertTrue(target.isCurrent)
        }
    }
}
