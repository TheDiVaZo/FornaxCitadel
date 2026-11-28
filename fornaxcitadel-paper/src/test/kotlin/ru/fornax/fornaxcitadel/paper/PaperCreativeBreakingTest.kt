package ru.fornax.fornaxcitadel.paper

import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.event.block.BlockBreakEvent
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinition
import ru.fornax.fornaxcitadel.core.facade.CitadelHandle
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result as Vote
import ru.fornax.fornaxcitadel.core.systems.dispatcher.NamedSource
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.modules.health.HealthDefinition
import ru.fornax.fornaxcitadel.modules.health.HealthInitializer
import ru.fornax.fornaxcitadel.paper.modules.breaking.damage.PlayerDamageModifier
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaperCreativeBreakingTest {
    @Test
    fun `creative removes every reinforcement and breaks the block in one hit without admin or damage modifiers`() {
        val protectedHealth = Key("test", "protected_health")
        for (type in listOf(PaperCitadelTypes.REINFORCED, PaperCitadelTypes.MATURING,
            PaperCitadelTypes.INVULNERABLE, protectedHealth)) {
            PaperTestFixture().use { fixture ->
                fixture.coreGameplay.health.registerDefinition(protectedHealth, HealthDefinition(100.0, invulnerable = true))
                fixture.coreGameplay.registerDefinition(CitadelDefinition(protectedHealth, listOf(HealthInitializer(fixture.coreGameplay.healthFacade))))
                fixture.installer.permissions.add("fornaxcitadel.admin")
                fixture.place(type)
                val target = assertNotNull(fixture.target())
                assertEquals(type != PaperCitadelTypes.INVULNERABLE, target.getComponent(Health::class.java) != null)
                fixture.manager.saveAll().join()
                fixture.stranger.gameMode = GameMode.CREATIVE
                assertFalse("fornaxcitadel.admin" in fixture.stranger.permissions)
                fixture.playerDamage.register(PlayerDamageModifier { _, _, _ ->
                    error("Creative destruction must not calculate damage")
                })
                val completed = mutableListOf<DamageAction>()
                fixture.onExecuted(DamageAction::class.java) { _, action ->
                    assertFalse(target.isCurrent)
                    completed.add(action)
                }

                val first = fixture.breakAsCreative()

                assertTrue(first.isCancelled, type.asString())
                assertNull(fixture.target(), type.asString())
                assertFalse(target.isCurrent)
                assertEquals(fixture.position, completed.single().position)
                assertEquals(DamageAction.Mode.DESTROY, completed.single().mode)
                assertEquals(Material.AIR, fixture.block().type)
                assertEquals(1, fixture.vanillaBlockChanges)
                assertEquals(fixture.stranger.player to fixture.block(), fixture.playerBreaks.single())
                val next = fixture.breakAsCreative()
                assertFalse(next.isCancelled)
                assertEquals(1, completed.size)

                fixture.manager.unloadChunk(fixture.worldId, 0, 0).join()
                fixture.manager.loadChunk(fixture.worldId, 0, 0).join()
                assertNull(fixture.target(), "Removed reinforcement must not return after reload: $type")
            }
        }
    }

    @Test
    fun `creative destruction requires damage permission or admin`() {
        for (permission in listOf("fornaxcitadel.damage", "fornaxcitadel.admin")) {
            PaperTestFixture().use { fixture ->
                fixture.prepareInvulnerable()
                fixture.stranger.permissions.remove("fornaxcitadel.damage")
                assertTrue(fixture.breakAsCreative().isCancelled)
                assertNotNull(fixture.target())
                fixture.stranger.permissions.add(permission)
                assertTrue(fixture.breakAsCreative().isCancelled)
                assertNull(fixture.target())
                assertEquals(Material.AIR, fixture.block().type)
                assertEquals(1, fixture.playerBreaks.size)
                assertEquals(1, fixture.vanillaBlockChanges)
            }
        }
    }

    @Test
    fun `disabled creative option uses ordinary modifiers and keeps invulnerable reinforcement protected`() {
        for (type in listOf(PaperCitadelTypes.REINFORCED, PaperCitadelTypes.INVULNERABLE)) {
            PaperTestFixture(creativeModeEnabled = false).use { fixture ->
                fixture.installer.permissions.add("fornaxcitadel.admin")
                fixture.place(type)
                fixture.stranger.gameMode = GameMode.CREATIVE
                var modifierCalls = 0
                fixture.playerDamage.register(PlayerDamageModifier { _, _, _ -> modifierCalls++; 3.0 })

                assertTrue(fixture.breakAsCreative().isCancelled)

                assertEquals(1, modifierCalls)
                assertNotNull(fixture.target())
                if (type == PaperCitadelTypes.REINFORCED) assertEquals(97.0, fixture.health())
                assertFalse(fixture.actions.runAction(fixture.stranger.player, fixture.destroyAction()).isSuccess)
                assertNotNull(fixture.target())
                assertEquals(0, fixture.vanillaBlockChanges)
                if (type == PaperCitadelTypes.REINFORCED) {
                    assertTrue(assertNotNull(fixture.target()).editComponent(Health::class.java) { it.health = 1.0 })
                    assertTrue(fixture.breakAsCreative().isCancelled)
                    assertNull(fixture.target())
                    assertEquals(Material.AIR, fixture.block().type)
                    assertEquals(1, fixture.playerBreaks.size)
                    assertEquals(2, modifierCalls)
                }
            }
        }
    }

    @Test
    fun `damage and base action validators can reject creative destruction while the block is already protected`() {
        assertExternalRejection(DamageAction::class.java)
        assertExternalRejection(Action::class.java)
    }

    @Test
    fun `cancelled breaks and unavailable world or core chunks do not remove creative targets`() {
        PaperTestFixture().use { fixture ->
            fixture.prepareInvulnerable()
            var actionCalls = 0
            fixture.actions.rule(DamageAction::class.java) { _, _ ->
                actionCalls++
                Vote.GRANT
            }
            val cancelled = BlockBreakEvent(fixture.block(), fixture.stranger.player).apply { isCancelled = true }

            dispatch(fixture.breakingListener, cancelled, fixture.plugin)

            assertTrue(cancelled.isCancelled)
            assertEquals(0, actionCalls)
            assertNotNull(fixture.target())
            fixture.worldChunkLoaded = false
            assertTrue(fixture.breakAsCreative().isCancelled)
            assertNotNull(fixture.target())
            fixture.worldChunkLoaded = true
            fixture.manager.unloadChunk(fixture.worldId, 0, 0).join()
            assertTrue(fixture.breakAsCreative().isCancelled)
            assertEquals(0, actionCalls)
            fixture.manager.loadChunk(fixture.worldId, 0, 0).join()
            assertNotNull(fixture.target())
            assertEquals(0, fixture.vanillaBlockChanges)
        }
    }

    @Test
    fun `creative destruction checks live mode presence and damage permission`() {
        val revoke = listOf<Pair<String, (PaperTestFixture) -> Unit>>(
            "survival" to { it.stranger.gameMode = GameMode.SURVIVAL },
            "adventure" to { it.stranger.gameMode = GameMode.ADVENTURE },
            "spectator" to { it.stranger.gameMode = GameMode.SPECTATOR },
            "offline" to { it.stranger.online = false },
            "permission revoked" to { it.stranger.permissions.remove("fornaxcitadel.damage") }
        )
        for ((reason, change) in revoke) {
            PaperTestFixture().use { fixture ->
                fixture.prepareInvulnerable()
                val intent = fixture.destroyAction()
                change(fixture)
                assertFalse(fixture.actions.runAction(fixture.stranger.player, intent).isSuccess)

                assertNotNull(fixture.target(), reason)
                fixture.players[fixture.stranger.id] = fixture.stranger
                fixture.stranger.online = true
                fixture.stranger.gameMode = GameMode.CREATIVE
                fixture.stranger.permissions.add("fornaxcitadel.damage")
                assertTrue(fixture.actions.runAction(fixture.stranger.player, intent).isSuccess)
                assertNull(fixture.target(), reason)
                assertEquals(0, fixture.vanillaBlockChanges)
            }
        }
    }

    @Test
    fun `destruction validates the supplied player even after the same UUID reconnects`() = PaperTestFixture().use { fixture ->
        fixture.prepareInvulnerable()
        val intent = fixture.destroyAction()
        val original = fixture.stranger.player
        fixture.stranger.online = false
        val replacement = fixture.player(fixture.stranger.id, "reconnected").apply { gameMode = GameMode.CREATIVE }

        assertFalse(fixture.actions.runAction(original, intent).isSuccess)
        assertNotNull(fixture.target())
        assertTrue(fixture.actions.runAction(replacement.player, intent).isSuccess)
        assertNull(fixture.target())
    }

    @Test
    fun `direct destruction without a creative actor is denied even without platform validation`() {
        PaperTestFixture().use { fixture ->
            fixture.prepareInvulnerable()
            for (mode in listOf(GameMode.SURVIVAL, GameMode.ADVENTURE, GameMode.SPECTATOR)) {
                fixture.stranger.gameMode = mode
                assertFalse(fixture.actions.runAction(fixture.stranger.player, fixture.destroyAction()).isSuccess, mode.name)
            }
            assertFalse(fixture.actions.runAction(SystemSource, DamageAction(fixture.position, Double.MAX_VALUE, DamageAction.Mode.DESTROY)).isSuccess)
            fixture.stranger.gameMode = GameMode.CREATIVE
            assertFalse(fixture.actions.runAction(NamedSource(Key("test", "untyped")), DamageAction(fixture.position, 0.0, DamageAction.Mode.DESTROY)).isSuccess)
            assertFalse(fixture.actions.runAction(fixture.stranger.player, DamageAction(fixture.position, Double.MAX_VALUE)).isSuccess)
            assertNotNull(fixture.target())
            assertTrue(fixture.actions.runAction(fixture.stranger.player, fixture.destroyAction()).isSuccess)
            assertNull(fixture.target())
        }
    }

    private fun <T : Action> assertExternalRejection(acceptedClass: Class<T>) {
        PaperTestFixture().use { fixture ->
            fixture.prepareInvulnerable()
            val event = BlockBreakEvent(fixture.block(), fixture.stranger.player)
            var validationCalls = 0
            fixture.actions.rule(acceptedClass) { _, action ->
                validationCalls++
                assertTrue(event.isCancelled)
                assertEquals(DamageAction.Mode.DESTROY, (action as DamageAction).mode)
                Vote.DENY
            }

            dispatch(fixture.breakingListener, event, fixture.plugin)

            assertEquals(1, validationCalls, acceptedClass.simpleName)
            assertTrue(event.isCancelled)
            assertNotNull(fixture.target())
            assertEquals(0, fixture.vanillaBlockChanges)
        }
    }

    private fun PaperTestFixture.prepareInvulnerable() {
        installer.permissions.add("fornaxcitadel.admin")
        place(PaperCitadelTypes.INVULNERABLE)
        stranger.gameMode = GameMode.CREATIVE
    }

    private fun PaperTestFixture.breakAsCreative(): BlockBreakEvent =
        BlockBreakEvent(block(), stranger.player).also { dispatch(breakingListener, it, plugin) }

    private fun PaperTestFixture.destroyAction() =
        DamageAction(position, Double.MAX_VALUE, DamageAction.Mode.DESTROY)

    private fun PaperTestFixture.target(): CitadelHandle? =
        manager.findCitadel(worldId, position.x, position.y, position.z)
}
