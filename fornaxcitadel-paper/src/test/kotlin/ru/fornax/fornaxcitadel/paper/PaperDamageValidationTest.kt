package ru.fornax.fornaxcitadel.paper

import org.bukkit.GameMode
import org.bukkit.Material
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinition
import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result as Vote
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.health.DamageModifier
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.modules.health.HealthDefinition
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionPosition
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionSource
import ru.fornax.fornaxcitadel.paper.modules.health.PaperDamageValidator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaperDamageValidationTest {
    @Test
    fun `zero player damage uses normal block destruction unless explicitly invulnerable`() {
        for (protected in listOf(false, true)) PaperTestFixture().use { f ->
            val type = Key("fornaxcitadel", if (protected) "invulnerable" else "reinforced")
            f.installer.permissions.add("fornaxcitadel.admin")
            f.place(type)
            assertNotNull(f.manager.findCitadel(f.worldId, 1, 64, 2)).removeComponent(Health::class.java)
            if (!protected) f.coreGameplay.health.unregisterDefinition(type)
            f.playerDamage.register { _, _, _ -> 0.0 }
            assertTrue(f.breakingService.breakBlock(f.stranger.player, f.block()))
            assertEquals(protected, f.citadels.findProtecting(f.position) != null)
            assertEquals(if (protected) Material.STONE else Material.AIR, f.block().type)
            assertEquals(if (protected) 0 else 1, f.playerBreaks.size)
        }
    }

    @Test
    fun `unbounded healthless reinforcement is destroyed by player and explosion damage including zero`() {
        for (kind in listOf("missing", "unknown", "allow")) for (damage in listOf(0.0, 1.0)) {
            for (explosion in listOf(false, true)) PaperTestFixture().use { f ->
                f.place()
                val target = assertNotNull(f.citadels.findProtecting(f.position))
                assertNotNull(f.manager.findCitadel(f.worldId, 1, 64, 2)).removeComponent(Health::class.java)
                when (kind) {
                    "missing" -> assertNotNull(f.manager.findCitadel(f.worldId, 1, 64, 2)).removeComponent(CitadelKind::class.java)
                    "unknown" -> target.editComponent(CitadelKind::class.java) { it.definitionKey = Key("external", "unknown") }
                    "allow" -> f.coreGameplay.health.unregisterDefinition(ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes.REINFORCED)
                }
                val context = if (explosion) ExplosionSource.Block(
                    ExplosionPosition(f.worldId, 1.0, 64.0, 2.0), 0.0f, Material.TNT) else f.stranger.player
                val action = DamageAction(f.position, damage)
                assertTrue(f.actions.runAction(context, action).isSuccess, "$kind $damage $explosion")
                assertFalse(target.isCurrent)
                assertFalse(f.actions.runAction(context, action).isSuccess)
            }
        }
    }

    @Test
    fun `no health does not bypass deny policy permissions or vetoes`() {
        for (reason in listOf("policy", "permission", "veto")) PaperTestFixture().use { f ->
            val type = Key("fornaxcitadel", if (reason == "policy") "invulnerable" else "reinforced")
            f.installer.permissions.add("fornaxcitadel.admin")
            f.place(type)
            assertNotNull(f.manager.findCitadel(f.worldId, 1, 64, 2)).removeComponent(Health::class.java)
            if (reason != "policy") f.coreGameplay.health.unregisterDefinition(type)
            if (reason == "permission") f.stranger.permissions.remove("fornaxcitadel.damage")
            f.actions.rule(DamageAction::class.java) { _, _ ->
                if (reason == "veto") Vote.DENY else Vote.GRANT
            }
            f.manager.saveAll().join()
            val saves = f.backend.saves
            assertFalse(f.actions.runAction(f.stranger.player, DamageAction(f.position, 0.0)).isSuccess, reason)
            val target = assertNotNull(f.citadels.findProtecting(f.position))
            assertNull(target.getComponent(Health::class.java))
            f.manager.saveAll().join()
            assertEquals(saves, f.backend.saves)
        }
    }

    @Test
    fun `unknown types with a live maximum accept first player and explosion damage without saved health`() {
        for (explosion in listOf(false, true)) PaperTestFixture().use { f ->
            val type = Key("external", "lazy_health")
            f.coreGameplay.registerDefinition(CitadelDefinition(type, emptyList()))
            f.place(type)
            val target = assertNotNull(f.citadels.findProtecting(f.position))
            val context = if (explosion) ExplosionSource.Block(
                ExplosionPosition(f.worldId, 1.0, 64.0, 2.0), 4.0f, Material.TNT) else f.stranger.player
            val action = DamageAction(f.position, 10.0)
            assertNull(target.getComponent(Health::class.java))
            f.coreGameplay.health.registerDefinition(type, HealthDefinition(100.0))

            assertNull(target.getComponent(Health::class.java))
            assertTrue(f.actions.runAction(context, action).isSuccess)
            assertEquals(90.0, target.getComponent(Health::class.java)?.health)
        }
    }

    @Test
    fun `damage policy vetoes first health creation even with a maximum and an external grant`() {
        PaperTestFixture().use { f ->
            val type = ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes.INVULNERABLE
            f.installer.permissions.add("fornaxcitadel.admin")
            f.place(type)
            val target = assertNotNull(f.citadels.findProtecting(f.position))
            f.coreGameplay.health.registerDefinition(type, HealthDefinition(100.0, invulnerable = true))
            f.actions.rule(DamageAction::class.java) { _, _ ->
                Vote.GRANT
            }
            f.manager.saveAll().join()
            val saves = f.backend.saves
            assertEquals(100.0, f.coreGameplay.health.currentHealth(target))
            assertFalse(f.actions.runAction(f.stranger.player, DamageAction(f.position, 10.0)).isSuccess)
            assertNull(target.getComponent(Health::class.java))
            f.manager.saveAll().join()
            assertEquals(saves, f.backend.saves)
        }
    }

    @Test
    fun `unknown types with saved HP accept player and explosion damage without a maximum`() {
        PaperTestFixture().use { fixture ->
            val type = Key("external", "reinforcement")
            fixture.coreGameplay.registerDefinition(CitadelDefinition(type, emptyList()))
            fixture.place(type)
            assertNotNull(fixture.citadels.findProtecting(fixture.position)).putComponent(Health::class.java, Health(100.0))
            val ordinary = DamageAction(fixture.position, 10.0)
            val source = ExplosionSource.Block(ExplosionPosition(fixture.worldId, 1.0, 64.0, 2.0),
                4.0f, Material.TNT)
            val explosion = DamageAction(fixture.position, 10.0)

            assertTrue(fixture.actions.runAction(fixture.stranger.player, ordinary).isSuccess)
            assertTrue(fixture.actions.runAction(source, explosion).isSuccess)
            assertEquals(80.0, fixture.health())

            fixture.actions.rule(DamageAction::class.java) { _, action ->
                val kind = fixture.citadels.findProtecting(action.position)
                    ?.getComponent(CitadelKind::class.java)
                if (action.mode == DamageAction.Mode.DAMAGE && kind?.definitionKey == type)
                    Vote.GRANT else Vote.ABSTAIN
            }

            assertTrue(fixture.actions.runAction(fixture.stranger.player, ordinary).isSuccess)
            assertTrue(fixture.actions.runAction(source, explosion).isSuccess)
            assertEquals(60.0, fixture.health())
        }
    }

    @Test
    fun `configured damage denial vetoes ordinary damage but allows authorized creative destruction even with health`() {
        PaperTestFixture().use { fixture ->
            val type = Key("fornaxcitadel", "reinforced")
            fixture.coreGameplay.health.registerDefinition(type, HealthDefinition(100.0, invulnerable = true))
            fixture.installer.permissions.add("fornaxcitadel.admin")
            fixture.place(type)
            fixture.actions.rule(DamageAction::class.java) { _, _ ->
                Vote.GRANT
            }

            assertFalse(fixture.actions.runAction(fixture.stranger.player, DamageAction(fixture.position, 10.0)).isSuccess)
            assertEquals(100.0, fixture.health())

            val target = checkNotNull(fixture.citadels.findProtecting(fixture.position))
            fixture.coreGameplay.health.registerModifier(DamageModifier { _, _, _ ->
                error("Creative destruction must not calculate damage")
            })
            fixture.stranger.gameMode = GameMode.CREATIVE
            assertTrue(fixture.actions.runAction(fixture.stranger.player, DamageAction(fixture.position, 0.0, DamageAction.Mode.DESTROY)).isSuccess)
            assertFalse(target.isCurrent)
        }
    }

    @Test
    fun `damage authorization remains active when breaking listeners restart`() {
        PaperTestFixture().use { fixture ->
            fixture.place()
            val action = DamageAction(fixture.position, 10.0)
            val actions = fixture.actions
            val external = actions.rule(DamageAction::class.java) { _, _ -> Vote.ABSTAIN }
            fixture.breakingService.disable()
            assertTrue(fixture.actions.runAction(fixture.stranger.player, action).isSuccess)

            repeat(2) {
                fixture.breakingService.enable()

                fixture.breakingService.disable()

            }

            external.close()
            assertTrue(fixture.actions.runAction(fixture.stranger.player, action).isSuccess)
            assertEquals(80.0, fixture.health())
        }
    }

    @Test
    fun `damage executor rejects missing and unloaded targets without loading chunks`() {
        PaperTestFixture(load = false).use { fixture ->
            val validator = PaperDamageValidator(true)
            val action = DamageAction(fixture.position, 10.0)
            fun execute() = fixture.actions.runAction(fixture.stranger.player, action)
            assertSame(Vote.GRANT, validator.handle(fixture.stranger.player, action))
            assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, execute())
            assertFalse(fixture.manager.isChunkLoaded(fixture.worldId, 0, 0))

            fixture.loadChunk(0, 0)
            assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, execute())
            fixture.place()
            assertEquals(DispatchResult.Ok, execute())
            fixture.manager.unloadChunk(fixture.worldId, 0, 0).join()
            assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, execute())
            assertFalse(fixture.manager.isChunkLoaded(fixture.worldId, 0, 0))
        }
    }
}
