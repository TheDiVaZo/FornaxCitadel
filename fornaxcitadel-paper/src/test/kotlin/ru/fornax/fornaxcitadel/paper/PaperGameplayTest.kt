package ru.fornax.fornaxcitadel.paper

import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.entity.Player
import org.bukkit.event.Listener
import org.junit.jupiter.api.io.TempDir
import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.systems.dispatcher.NamedSource
import ru.fornax.fornaxcitadel.core.systems.observation.ObservationService
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.paper.config.PaperMessages
import ru.fornax.fornaxcitadel.paper.config.PaperSettings
import ru.fornax.fornaxcitadel.paper.modules.breaking.PaperBreakingListener
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleSettings
import ru.fornax.fornaxcitadel.paper.modules.environment.PaperEnvironmentListener
import ru.fornax.fornaxcitadel.paper.modules.explosion.PaperExplosionListener
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionPowerSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.BlockListType
import ru.fornax.fornaxcitadel.paper.modules.placement.CitadelTypeSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.CitadelTypesSettings
import ru.fornax.fornaxcitadel.modules.health.HealthDefinition
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperPlacementListener
import ru.fornax.fornaxcitadel.paper.modules.placement.PlacementSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.register
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaperGameplayTest {
    @Test
    fun `newcomer damage modifier applies only to the gameplay instance that enables it`() {
        PaperTestFixture(initializeSystems = false).use { paper ->
            fun gameplay(settings: PaperSettings) = PaperGameplay(
                paper.plugin, settings, PaperMessages.defaults(), ActionFacade(paper.publisher), paper.citadels,
                paper.coreGameplay, paper.materials, paper.materialPlacement, paper.blockFinder,
                ObservationService<Player>(paper.manager, ManualScheduler())
            )
            val ordinary = gameplay(paper.settings)
            val newcomers = gameplay(paper.settings.copy(
                playerDamage = paper.settings.playerDamage.copy(newcomersEnabled = true, newcomerPlayTimeTicks = 100)
            ))
            paper.place()
            val target = assertNotNull(paper.citadels.findProtecting(paper.position))
            val player = paper.stranger
            player.firstPlayed = Long.MAX_VALUE // Only play time contributes to the modifier.
            player.playTimeTicks = 50

            assertEquals(0.5, newcomers.playerDamage.getDamage(target, player.player))
            assertEquals(1.0, ordinary.playerDamage.getDamage(target, player.player))
        }
    }

    @Test
    fun `reload validates both files before publishing and reads only live sections`(@TempDir dataFolder: File) {
        platform().use { paper ->
            val language = PaperMessages.defaults()
            val gameplay = Runtime(paper).construct(language)
            val config = dataFolder.resolve("config.yml")
            val lang = dataFolder.resolve("lang.yml")
            val originalDescription = language.plainText("commands.description")
            config.writeText("""
                placement:
                  block-list:
                    type: BLACKLIST
                storage:
                  max-chunks-per-tick: invalid
            """.trimIndent())
            lang.writeText("format: invalid")

            assertFailsWith<IllegalArgumentException> { reloadPaperConfiguration(dataFolder, gameplay, language) }
            assertEquals(BlockListType.WHITELIST, gameplay.placement.blockList.listType)
            assertEquals(originalDescription, language.plainText("commands.description"))

            lang.writeText("commands:\n  description: Updated")
            reloadPaperConfiguration(dataFolder, gameplay, language)
            assertEquals(BlockListType.BLACKLIST, gameplay.placement.blockList.listType)
            assertEquals("Updated", language.plainText("commands.description"))

            lang.writeText("commands:\n  description: Another update")
            config.writeText("explosions: invalid")
            assertFailsWith<IllegalArgumentException> { reloadPaperConfiguration(dataFolder, gameplay, language) }
            config.writeText("dismantle: [")
            assertFailsWith<InvalidConfigurationException> { reloadPaperConfiguration(dataFolder, gameplay, language) }
            assertEquals(BlockListType.BLACKLIST, gameplay.placement.blockList.listType)
            assertEquals("Updated", language.plainText("commands.description"))
        }
    }

    @Test
    fun `named placements require an explicit grant on their source route`() = platform().use { paper ->
        val runtime = Runtime(paper)
        val gameplay = runtime.construct()
        paper.loadChunk(0, 0)

        val source = NamedSource(Key("addon", "builder"))
        val place = PlaceAction(paper.position, Key("fornaxcitadel", "test_wall"))
        assertEquals(DispatchResult.Failed.ABSTAIN, runtime.actions.execute(NamedSource::class.java, source, place))

        runtime.actions.registerHandler(NamedSource::class.java, Key("addon", "build"), PlaceAction::class.java) { _, _ ->
            Result.GRANT
        }
        gameplay.updateSettings(PlacementSettings(BlockListType.WHITELIST, emptySet()), DismantleSettings(), ExplosionPowerSettings())
        assertEquals(DispatchResult.Failed.DENY, runtime.actions.execute(NamedSource::class.java, source, place))
        gameplay.updateSettings(PlacementSettings(BlockListType.BLACKLIST, emptySet()), DismantleSettings(), ExplosionPowerSettings())
        assertEquals(DispatchResult.Ok, runtime.actions.execute(NamedSource::class.java, source, place))
    }

    @Test
    fun `configured definitions exist before gameplay construction and survive restarts`() = platform().use { paper ->
        val runtime = Runtime(paper)
        val type = Key("fornaxcitadel", "test_wall")
        val definition = assertNotNull(runtime.core.definitions.find(type))
        val health = runtime.core.healthFacade
        assertEquals(65.0, assertNotNull(health.findDefinition(type)).maxHealth)
        assertNotNull(runtime.core.maturationFacade.findDefinition(type))
        val addon = runtime.construct()
        assertFalse(paper.citadels.isChunkLoaded(paper.worldId, 0, 0))
        assertTrue(paper.listenerRegistrations.isEmpty())

        paper.loadChunk(0, 0)
        try {
            addon.onEnable()
            addon.onEnable()
            assertGameplayListeners(paper)
            val action = PlaceAction(paper.position, type)
            assertTrue(runtime.actions.runAction(paper.installer.player, action).isSuccess)
            val citadel = assertNotNull(paper.citadels.findProtecting(paper.position))
            addon.onDisable()
            addon.onDisable()
            assertTrue(paper.listenerRegistrations.isEmpty())
            addon.onEnable()
            assertGameplayListeners(paper)
            assertSame(definition, runtime.core.definitions.find(type))
            assertEquals(65.0, health.currentHealth(citadel))
        } finally {
            addon.onDisable()
        }
    }

    @Test
    fun `a late executor conflict preserves existing registrations and allows a retry`() = platform().use { paper ->
        val runtime = Runtime(paper)
        val source = NamedSource(Key("addon", "builder"))
        val action = PlaceAction(paper.position, Key("fornaxcitadel", "test_wall"))
        val sourceType = NamedSource::class.java
        var calls = 0
        runtime.actions.registerHandler(sourceType, Key("addon", "place"), PlaceAction::class.java) { _, _ -> Result.GRANT }
        runtime.actions.registerExecutor(sourceType, PlaceAction::class.java) { _, _ ->
            calls++
            true
        }

        assertFailsWith<IllegalArgumentException> { runtime.construct() }
        assertTrue(paper.listenerRegistrations.isEmpty())
        assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, runtime.actions.execute(Player::class.java, paper.installer.player, action))
        assertEquals(DispatchResult.Ok, runtime.actions.execute(sourceType, source, action))
        assertEquals(1, calls)

        runtime.actions.unregisterExecutor(sourceType, PlaceAction::class.java)
        runtime.construct()
        paper.loadChunk(0, 0)
        assertEquals(DispatchResult.Ok, runtime.actions.execute(sourceType, source, action))
        assertNotNull(paper.citadels.findProtecting(paper.position))
        assertEquals(1, calls)
    }

    @Test
    fun `failed environment startup releases earlier services and preserves a foreign listener`() = platform().use { paper ->
        val external = object : Listener {}
        paper.server.pluginManager.registerEvents(external, paper.plugin)
        val failure = IllegalStateException("Bukkit listener registration failed")
        paper.failingListenerType = PaperEnvironmentListener::class.java
        paper.listenerRegistrationFailure = failure
        val runtime = Runtime(paper)
        val addon = runtime.construct()

        assertSame(failure, assertFailsWith<IllegalStateException> { addon.onEnable() })
        assertEquals(listOf(external to paper.plugin), paper.listenerRegistrations)
        paper.listenerRegistrationFailure = null
        try {
            addon.onEnable()
            assertGameplayListeners(paper, external)
        } finally {
            addon.onDisable()
        }
        assertEquals(listOf(external to paper.plugin), paper.listenerRegistrations)
    }

    private fun assertGameplayListeners(paper: PaperTestFixture, external: Listener? = null) {
        val expected = listOf(PaperPlacementListener::class, PaperBreakingListener::class,
            PaperExplosionListener::class, PaperEnvironmentListener::class)
        val active = paper.listenerRegistrations.filter { it.first !== external }
        assertEquals(expected, active.map { it.first::class })
        assertTrue(active.all { it.second === paper.plugin })
    }

    private fun platform() = PaperTestFixture(load = false, registerTypes = false, initializeSystems = false,
        trackListenerLifecycle = true)

    private class Runtime(private val paper: PaperTestFixture) {
        val actions = ActionFacade(paper.publisher)
        val core = CoreGameplay(paper.citadels)
        private val settings = PaperSettings(citadelTypes = CitadelTypesSettings(mapOf(
            "test_wall" to CitadelTypeSettings(Key("minecraft", "iron_ingot"), 1, health = HealthDefinition(65.0))
        )))

        init {
            settings.citadelTypes.register(core)
        }

        fun construct(messages: PaperMessages = PaperMessages.defaults()) =
            PaperGameplay(paper.plugin, settings, messages, actions, paper.citadels,
                core, paper.materials, paper.materialPlacement, paper.blockFinder,
                ObservationService<Player>(paper.manager, ManualScheduler()))
    }
}
