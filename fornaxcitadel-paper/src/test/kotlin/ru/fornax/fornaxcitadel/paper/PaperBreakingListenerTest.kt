package ru.fornax.fornaxcitadel.paper

import org.bukkit.Material
import org.bukkit.block.BlockFace
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDamageEvent
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result as Vote
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.health.Maturing
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import ru.fornax.fornaxcitadel.paper.modules.placeholder.PlaceholderContext
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageModifier
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaperBreakingListenerTest {
    @Test
    fun `player hits consume available health and previous damage survives a chunk reload`() {
        PaperTestFixture().use { fixture ->
            fixture.place(PaperCitadelTypes.MATURING)
            val target = assertNotNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
            // Half of the ten-minute maturation gives the block 20 of its 40 HP.
            val startedAt = System.currentTimeMillis() - 300_000L
            assertTrue(target.editComponent(Maturing::class.java) { it.startedAtMillis = startedAt })
            var modifierCalls = 0
            fixture.playerDamage.register(PlayerDamageModifier { _, _, current -> modifierCalls++; current * 8.0 })
            val sourceDamage = mutableListOf<Double>()
            fixture.actions.rule(DamageAction::class.java) { _, action ->
                sourceDamage.add(action.damage)
                Vote.ABSTAIN
            }

            dispatch(fixture.breakingListener, BlockBreakEvent(fixture.block(), fixture.stranger.player), fixture.plugin)

            assertEquals(32.0, fixture.health())
            assertEquals(40.0, fixture.coreGameplay.health.maxHealth(target))
            assertEquals(listOf(8.0), sourceDamage)
            assertEquals(1, modifierCalls)
            fixture.manager.unloadChunk(fixture.worldId, 0, 0).join()
            fixture.manager.loadChunk(fixture.worldId, 0, 0).join()
            val restored = assertNotNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
            val maturing = assertNotNull(restored.getComponent(Maturing::class.java))
            assertEquals(startedAt, maturing.startedAtMillis)
            assertEquals(32.0, fixture.health())

            dispatch(fixture.breakingListener, BlockBreakEvent(fixture.block(), fixture.stranger.player), fixture.plugin)
            assertEquals(24.0, fixture.health())
            dispatch(fixture.breakingListener, BlockBreakEvent(fixture.block(), fixture.stranger.player), fixture.plugin)
            assertNull(fixture.citadels.findProtecting(fixture.position))
            assertEquals(Material.AIR, fixture.block().type)
            assertEquals(listOf(8.0, 8.0, 8.0), sourceDamage)
            assertEquals(3, modifierCalls)
        }
    }

    @Test
    fun `explicit removal of damage protected reinforcement preserves the physical block`() {
        val fixture = PaperTestFixture()
        fixture.actions.rule(DamageAction::class.java) { _, _ ->
            Vote.DENY
        }
        fixture.place()
        val damage = BlockDamageEvent(fixture.installer.player, fixture.block(), BlockFace.UP, fixture.installer.held, false)

        dispatch(fixture.breakingListener, damage, fixture.plugin)

        assertFalse(damage.instaBreak)
        assertEquals(100.0, fixture.health())
        val breaking = BlockBreakEvent(fixture.block(), fixture.installer.player)
        dispatch(fixture.breakingListener, breaking, fixture.plugin)

        assertTrue(breaking.isCancelled)
        assertEquals(100.0, fixture.health())
        fixture.actions.rule(DamageAction::class.java) { _, _ ->
            Vote.DENY
        }
        val removal = RemoveAction(fixture.position)
        assertFalse(fixture.actions.runAction(fixture.installer.player, removal).isSuccess)
        fixture.installer.permissions.add("fornaxcitadel.admin")
        assertTrue(fixture.actions.runAction(fixture.installer.player, removal).isSuccess)
        assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
        assertEquals(0, fixture.vanillaBlockChanges)
        val nextAttempt = BlockBreakEvent(fixture.block(), fixture.installer.player)
        dispatch(fixture.breakingListener, nextAttempt, fixture.plugin)
        assertFalse(nextAttempt.isCancelled)
    }

    @Test
    fun `installer damages reinforcement without skipping mining delay`() {
        val fixture = PaperTestFixture()
        fixture.place()
        val damage = BlockDamageEvent(fixture.installer.player, fixture.block(), BlockFace.UP, fixture.installer.held, false)

        dispatch(fixture.breakingListener, damage, fixture.plugin)

        assertFalse(damage.instaBreak)
        assertEquals(100.0, fixture.health())
        val breaking = BlockBreakEvent(fixture.block(), fixture.installer.player)
        dispatch(fixture.breakingListener, breaking, fixture.plugin)

        assertTrue(breaking.isCancelled)
        assertEquals(99.0, fixture.health())
        assertEquals(0, fixture.vanillaBlockChanges)
    }

    @Test
    fun `outsider damages health per completed break and lethal hit breaks the block once after removal`() {
        val fixture = PaperTestFixture()
        var modifierCalls = 0
        fixture.playerDamage.register(PlayerDamageModifier { _, _, _ -> modifierCalls++; 25.0 })
        fixture.place()
        val damage = BlockDamageEvent(fixture.stranger.player, fixture.block(), BlockFace.UP, fixture.stranger.held, false)
        dispatch(fixture.breakingListener, damage, fixture.plugin)
        assertFalse(damage.instaBreak)

        repeat(3) { attempt ->
            val breaking = BlockBreakEvent(fixture.block(), fixture.stranger.player)
            dispatch(fixture.breakingListener, breaking, fixture.plugin)
            assertTrue(breaking.isCancelled)
            assertEquals(100.0 - (attempt + 1) * 25.0, fixture.health())
        }
        assertTrue(fixture.playerBreaks.isEmpty())
        assertEquals(Material.STONE, fixture.block().type)
        val lethal = BlockBreakEvent(fixture.block(), fixture.stranger.player)
        var nestedEvents = 0
        fixture.beforeBreakEvent = {
            assertTrue(lethal.isCancelled)
            assertNull(fixture.citadels.findProtecting(fixture.position))
        }
        fixture.afterBreakEvent = {
            nestedEvents++
            assertFalse(it.isCancelled)
        }
        dispatch(fixture.breakingListener, lethal, fixture.plugin)
        assertTrue(lethal.isCancelled)
        assertNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
        assertEquals(Material.AIR, fixture.block().type)
        assertEquals(1, fixture.vanillaBlockChanges)
        assertEquals(fixture.stranger.player to fixture.block(), fixture.playerBreaks.single())
        assertEquals(1, nestedEvents)
        assertEquals(4, modifierCalls)
        assertTrue(fixture.droppedItems.isEmpty())
    }

    @Test
    fun `cancelled failed and throwing physical breaks keep reinforcement removed and allow later hits`() {
        for (failure in listOf("cancel before", "cancel after", "false", "throw")) {
            PaperTestFixture().use { fixture ->
                fixture.place()
                fixture.playerDamage.register(PlayerDamageModifier { _, _, _ -> 100.0 })
                val removed = PlaceholderContext(type = fixture.typeSnapshot().copy(health = 0.0, maturationHealth = 0.0))
                val performBreak = fixture.stranger.breakBlockHandler
                var attempts = 0
                fixture.stranger.breakBlockHandler = { block ->
                    attempts++
                    when (failure) {
                        "false" -> false
                        "throw" -> error("Physical break failed")
                        else -> performBreak(block)
                    }
                }
                if (failure == "cancel before") fixture.beforeBreakEvent = { it.isCancelled = true }
                if (failure == "cancel after") fixture.afterBreakEvent = { it.isCancelled = true }

                val lethal = BlockBreakEvent(fixture.block(), fixture.stranger.player)
                dispatch(fixture.breakingListener, lethal, fixture.plugin)

                assertTrue(lethal.isCancelled, failure)
                assertNull(fixture.citadels.findProtecting(fixture.position), failure)
                assertEquals(Material.STONE, fixture.block().type, failure)
                assertEquals(0, fixture.vanillaBlockChanges, failure)
                assertEquals(1, attempts, failure)
                assertEquals<Any?>(fixture.messages.render("breaking.removed", removed), fixture.stranger.messages.single(), failure)
                fixture.beforeBreakEvent = {}
                fixture.afterBreakEvent = {}
                fixture.stranger.breakBlockHandler = performBreak
                fixture.place()

                val retry = BlockBreakEvent(fixture.block(), fixture.stranger.player)
                dispatch(fixture.breakingListener, retry, fixture.plugin)

                assertTrue(retry.isCancelled, failure)
                assertNull(fixture.citadels.findProtecting(fixture.position), failure)
                assertEquals(Material.AIR, fixture.block().type, failure)
                assertEquals(1, fixture.vanillaBlockChanges, failure)
            }
        }
    }

    @Test
    fun `block already removed by an action handler is not broken again`() {
        PaperTestFixture().use { fixture ->
            fixture.place()
            fixture.playerDamage.register(PlayerDamageModifier { _, _, _ -> 100.0 })
            fixture.onExecuted(DamageAction::class.java) { _, _ ->
                fixture.material(Material.AIR)
            }

            val lethal = BlockBreakEvent(fixture.block(), fixture.stranger.player)
            dispatch(fixture.breakingListener, lethal, fixture.plugin)

            assertTrue(lethal.isCancelled)
            assertNull(fixture.citadels.findProtecting(fixture.position))
            assertEquals(Material.AIR, fixture.block().type)
            assertTrue(fixture.playerBreaks.isEmpty())
        }
    }

    @Test
    fun `cancelled Bukkit break never reaches the core action`() {
        val fixture = PaperTestFixture()
        fixture.place()
        val event = BlockBreakEvent(fixture.block(), fixture.stranger.player)
        event.isCancelled = true

        dispatch(fixture.breakingListener, event, fixture.plugin)

        assertEquals(100.0, fixture.health())
    }

    @Test
    fun `damage action validators observe vanilla destruction already cancelled`() {
        val fixture = PaperTestFixture()
        fixture.place()
        val event = BlockBreakEvent(fixture.block(), fixture.stranger.player)
        var cancelledDuringValidation: Boolean? = null
        fixture.actions.rule(DamageAction::class.java) { _, _ ->
            cancelledDuringValidation = event.isCancelled
            Vote.GRANT
        }

        dispatch(fixture.breakingListener, event, fixture.plugin)

        assertEquals(true, cancelledDuringValidation)
        assertTrue(event.isCancelled)
        assertEquals(99.0, fixture.health())
    }

    @Test
    fun `mining and breaking stay cancelled when even error reporting fails`() {
        val fixture = PaperTestFixture(load = false)
        val failure = IllegalStateException("Action bar delivery failed")
        fixture.stranger.actionBarFailure = failure
        val damage = BlockDamageEvent(fixture.stranger.player, fixture.block(), BlockFace.UP, fixture.stranger.held, false)
        val breaking = BlockBreakEvent(fixture.block(), fixture.stranger.player)

        assertSame(failure, assertFailsWith<IllegalStateException> { fixture.breakingListener.onDamage(damage) })
        assertTrue(damage.isCancelled)
        assertSame(failure, assertFailsWith<IllegalStateException> { fixture.breakingListener.onBreak(breaking) })
        assertTrue(breaking.isCancelled)
        assertEquals(0, fixture.vanillaBlockChanges)
    }

    @Test
    fun `installer cannot bypass damage permission rejection`() {
        val fixture = PaperTestFixture()
        fixture.place()
        fixture.installer.permissions.remove("fornaxcitadel.damage")

        val event = BlockBreakEvent(fixture.block(), fixture.installer.player)
        dispatch(fixture.breakingListener, event, fixture.plugin)

        assertTrue(event.isCancelled)
        assertEquals(100.0, fixture.health())
        assertFalse(fixture.actions.runAction(fixture.installer.player, DamageAction(fixture.position, 100.0)).isSuccess)
        assertEquals(100.0, fixture.health())
    }

    @Test
    fun `unloaded core data fails closed while an ordinary loaded block remains breakable`() {
        val fixture = PaperTestFixture(load = false)
        val unavailable = BlockBreakEvent(fixture.block(), fixture.stranger.player)
        dispatch(fixture.breakingListener, unavailable, fixture.plugin)
        assertTrue(unavailable.isCancelled)

        fixture.manager.loadChunk(fixture.worldId, 0, 0).join()
        val ordinary = BlockBreakEvent(fixture.block(), fixture.stranger.player)
        dispatch(fixture.breakingListener, ordinary, fixture.plugin)
        assertFalse(ordinary.isCancelled)
        assertEquals(0, fixture.vanillaBlockChanges)
    }

    @Test
    fun `invulnerable type rejects both Bukkit breaking and direct damage`() {
        val fixture = PaperTestFixture()
        fixture.installer.permissions.add("fornaxcitadel.admin")
        fixture.place(PaperCitadelTypes.INVULNERABLE)
        val event = BlockBreakEvent(fixture.block(), fixture.stranger.player)
        dispatch(fixture.breakingListener, event, fixture.plugin)
        assertTrue(event.isCancelled)
        assertNotNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
        assertFalse(fixture.actions.runAction(fixture.stranger.player, DamageAction(fixture.position, 100.0)).isSuccess)
        assertNotNull(fixture.manager.findCitadel(fixture.worldId, 1, 64, 2))
    }

    @Test
    fun `damage is recalculated for each player hit but not previews ordinary blocks or cancelled events`() {
        val fixture = PaperTestFixture()
        fixture.place()
        val actors = mutableListOf<java.util.UUID>()
        var installerDamage = 2.0
        fixture.playerDamage.register(PlayerDamageModifier { player, citadel, currentDamage ->
            assertEquals(1.0, currentDamage)
            assertEquals(fixture.position, citadel.position)
            actors.add(player.uniqueId)
            if (player.uniqueId == fixture.installer.id) installerDamage else 3.0
        })
        val preview = BlockDamageEvent(fixture.installer.player, fixture.block(), BlockFace.UP, fixture.installer.held, false)
        val cancelled = BlockBreakEvent(fixture.block(), fixture.stranger.player).apply { isCancelled = true }
        val ordinary = BlockBreakEvent(fixture.block(3, 64, 2), fixture.stranger.player)

        dispatch(fixture.breakingListener, preview, fixture.plugin)
        dispatch(fixture.breakingListener, cancelled, fixture.plugin)
        dispatch(fixture.breakingListener, ordinary, fixture.plugin)

        assertTrue(actors.isEmpty())
        assertFalse(ordinary.isCancelled)
        assertEquals(100.0, fixture.health())
        dispatch(fixture.breakingListener, BlockBreakEvent(fixture.block(), fixture.installer.player), fixture.plugin)
        assertEquals(98.0, fixture.health())
        dispatch(fixture.breakingListener, BlockBreakEvent(fixture.block(), fixture.stranger.player), fixture.plugin)
        assertEquals(95.0, fixture.health())
        installerDamage = 4.0
        dispatch(fixture.breakingListener, BlockBreakEvent(fixture.block(), fixture.installer.player), fixture.plugin)

        assertEquals(91.0, fixture.health())
        assertEquals(listOf(fixture.installer.id, fixture.stranger.id, fixture.installer.id), actors)
        assertEquals(0, fixture.vanillaBlockChanges)
    }

    @Test
    fun `invalid modifier damage preserves the physical block and reinforcement health`() {
        val fixture = PaperTestFixture()
        fixture.place()
        fixture.playerDamage.register(PlayerDamageModifier { _, _, _ -> Double.NaN })
        val event = BlockBreakEvent(fixture.block(), fixture.installer.player)

        dispatch(fixture.breakingListener, event, fixture.plugin)

        assertTrue(event.isCancelled)
        assertEquals(100.0, fixture.health())
        assertEquals(0, fixture.vanillaBlockChanges)
    }
}
