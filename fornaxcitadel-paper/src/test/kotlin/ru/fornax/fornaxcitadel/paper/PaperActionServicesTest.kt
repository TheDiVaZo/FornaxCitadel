package ru.fornax.fornaxcitadel.paper

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result as Vote
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.repair.RepairAction
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import kotlin.test.Test
import kotlin.test.assertEquals
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.paper.action.OwnerActionValidator
import kotlin.test.assertTrue

class PaperActionServicesTest {
    @Test
    fun `owner check grants the block owner and abstains for other players`() = PaperTestFixture().use { f ->
        f.place()
        val handler = OwnerActionValidator(f.server, f.citadels)
        for (action in listOf(RepairAction(f.position), DismantleAction(f.position),
            UpgradeAction(f.position, PaperCitadelTypes.MATURING))) {
            assertEquals(Vote.GRANT, handler.handle(f.installer.player, action))
            assertEquals(Vote.ABSTAIN, handler.handle(f.stranger.player, action))
        }
        checkNotNull(f.citadels.findProtecting(f.position)).removeComponent(CitadelOwner::class.java)
        assertEquals(Vote.ABSTAIN, handler.handle(f.installer.player, DismantleAction(f.position)))
        f.installer.permissions.add("fornaxcitadel.admin")
        assertEquals(Vote.GRANT, handler.handle(f.installer.player, DismantleAction(f.position)))
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, f.actions.runAction(f.installer.player, DismantleAction(f.position)))
    }

    @Test
    fun `disabled service rejects execution while its slot remains registered`() = PaperTestFixture().use { f ->
        f.place()
        f.dismantleService.disable()
        val action = DismantleAction(f.position)
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, f.actions.runAction(f.installer.player, action))
        assertTrue(f.citadels.findProtecting(f.position) != null)
        f.dismantleService.enable()
        assertTrue(f.actions.runAction(f.installer.player, action).isSuccess)
    }
}
