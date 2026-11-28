package ru.fornax.fornaxcitadel.paper

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result as Vote
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import kotlin.test.Test
import kotlin.test.assertEquals
import org.bukkit.entity.Player
import kotlin.test.assertSame

class PlayerSourceTest {
    @Test
    fun `player dispatch and completion event retain the acting live player`() = PaperTestFixture().use { f ->
        val seen = mutableListOf<Any>()
        f.actions.rule(PlaceAction::class.java) { source, _ ->
            seen.add(source)
            Vote.ABSTAIN
        }
        f.onExecuted(PlaceAction::class.java) { source, _ -> seen.add(source) }
        assertEquals(DispatchResult.Ok, f.actions.execute(Player::class.java, f.installer.player,
            PlaceAction(f.position, PaperCitadelTypes.REINFORCED)))
        assertEquals(2, seen.size)
        seen.forEach { assertSame(f.installer.player, it) }
    }

    @Test
    fun `a replacement login cannot authorize a request for an offline player`() = PaperTestFixture().use { f ->
        f.place()
        f.installer.online = false
        val replacement = f.player(f.installer.id, "reconnected")
        val action = DismantleAction(f.position)
        assertEquals(DispatchResult.Failed.DENY, f.actions.runAction(f.installer.player, action))
        assertEquals(DispatchResult.Ok, f.actions.runAction(replacement.player, action))
    }
}
