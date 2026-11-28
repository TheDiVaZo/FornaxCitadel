package ru.fornax.fornaxcitadel.paper

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result as Vote
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import kotlin.test.Test
import kotlin.test.assertEquals
import ru.fornax.fornaxcitadel.modules.upgrade.UpgradeAction
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import org.bukkit.GameMode
import ru.fornax.fornaxcitadel.core.systems.dispatcher.CitadelAction
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource
import kotlin.test.assertTrue

class PaperActionValidationTest {
    @Test
    fun `player restrictions deny authorization and unavailable targets fail execution`() {
        for (reason in listOf("offline", "spectator", "unloaded world", "unloaded chunk", "unavailable data")) {
            PaperTestFixture().use { f ->
                f.place()
                f.actions.rule(CitadelAction::class.java) { _, _ -> Vote.GRANT }
                when (reason) {
                    "offline" -> f.installer.online = false
                    "spectator" -> f.installer.gameMode = GameMode.SPECTATOR
                    "unloaded world" -> f.worldAvailable = false
                    "unloaded chunk" -> f.worldChunkLoaded = false
                    "unavailable data" -> f.manager.unloadChunk(f.worldId, 0, 0).join()
                }
                val expected = if (reason == "offline" || reason == "spectator") DispatchResult.Failed.DENY
                    else DispatchResult.Failed.EXECUTOR_FAILED
                assertEquals(expected, f.actions.runAction(f.installer.player, DismantleAction(f.position)), reason)
                assertTrue(f.droppedItems.isEmpty(), reason)
            }
        }
    }

    @Test
    fun `upgrade rejects off-thread access before touching the target`() = PaperTestFixture().use { f ->
        f.place()
        f.mainThread = false
        val action = UpgradeAction(f.position, PaperCitadelTypes.REINFORCED)
        val lookups = f.blockLookups
        assertEquals(DispatchResult.Failed.ABSTAIN, f.actions.runAction(f.installer.player, action))
        f.actions.rule(UpgradeAction::class.java) { _, _ -> Vote.GRANT }
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, f.actions.runAction(f.installer.player, action))
        assertEquals(lookups, f.blockLookups)
    }

    @Test
    fun `dismantling cannot run on a non-player dispatcher`() = PaperTestFixture().use { f ->
        f.place()
        assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, f.actions.runAction(SystemSource, DismantleAction(f.position)))
    }
}
