package ru.fornax.fornaxcitadel.paper

import org.bukkit.ExplosionResult
import org.bukkit.Material
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityExplodeEvent
import org.junit.jupiter.api.io.TempDir
import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.systems.dispatcher.NamedSource
import ru.fornax.fornaxcitadel.core.systems.observation.ObservationService
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.paper.config.ConfigLang
import ru.fornax.fornaxcitadel.paper.config.MessageRender
import ru.fornax.fornaxcitadel.paper.config.ConfigPlugin
import ru.fornax.fornaxcitadel.paper.modules.breaking.PaperBreakingListener
import ru.fornax.fornaxcitadel.paper.modules.dismantle.DismantleSettings
import ru.fornax.fornaxcitadel.paper.modules.environment.PaperEnvironmentListener
import ru.fornax.fornaxcitadel.paper.modules.explosion.PaperExplosionListener
import ru.fornax.fornaxcitadel.paper.modules.explosion.ExplosionPowerSettings
import ru.fornax.fornaxcitadel.paper.modules.placement.BlockListType
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperPlacementListener
import ru.fornax.fornaxcitadel.paper.modules.placeholder.CitadelPlaceholderService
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
            fun gameplay(settings: ConfigPlugin.Settings) = PaperGameplay(
                paper.plugin, settings, paper.messages, paper.placeholders, ActionFacade(paper.publisher), paper.citadels,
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
    fun `reload applies valid plugin settings to gameplay before loading the language`(@TempDir dataFolder: File) {
        platform().use { paper ->
            val runtime = Runtime(paper)
            val gameplay = runtime.construct()
            val config = dataFolder.resolve("config.yml")
            val lang = dataFolder.resolve("lang.yml")
            val original = runtime.config.settings
            val originalDescription = runtime.messages.plainText("commands.description")
            val placement = "placement:\n  block-list:\n    type: BLACKLIST\n"

            fun assertUnchanged() {
                assertSame(original, runtime.config.settings)
                assertEquals(BlockListType.WHITELIST, gameplay.placement.blockList.listType)
                assertEquals(originalDescription, runtime.messages.plainText("commands.description"))
            }
            fun reload() = reloadPaperConfiguration(dataFolder, runtime.config, gameplay, runtime.language)

            lang.writeText("commands:\n  description: Updated")
            for (invalid in listOf("storage:\n  max-chunks-per-tick: invalid", "acid:\n  enabled: invalid", "explosions: invalid")) {
                config.writeText(placement + invalid)
                assertFailsWith<IllegalArgumentException> { reload() }
                assertUnchanged()
            }
            config.writeText("dismantle: [")
            assertFailsWith<InvalidConfigurationException> { reload() }
            assertUnchanged()

            config.writeText(placement)
            lang.writeText("format: invalid\ncommands:\n  description: Unpublished")
            assertFailsWith<IllegalArgumentException> { reload() }
            assertEquals(BlockListType.BLACKLIST, runtime.config.settings.placement.listType)
            assertEquals(BlockListType.BLACKLIST, gameplay.placement.blockList.listType)
            assertEquals(originalDescription, runtime.messages.plainText("commands.description"))
        }
    }

    @Test
    fun `reload publishes all settings and updates live gameplay services`(@TempDir dataFolder: File) {
        platform().use { paper ->
            val runtime = Runtime(paper)
            val gameplay = runtime.construct()
            val wall = Key("fornaxcitadel", "test_wall")
            val place = PlaceAction(paper.position, wall)
            paper.loadChunk(0, 0)
            paper.material(Material.DIRT)
            dataFolder.resolve("config.yml").writeText("""
                storage:
                  max-chunks-per-tick: 19
                acid:
                  enabled: false
                citadel-types:
                  test_wall:
                    health: 120
                placement:
                  block-list:
                    type: BLACKLIST
                    blocks: []
                dismantle:
                  refund-chance: 0.0
                explosions:
                  default-entity-power: 2.0
            """.trimIndent())
            dataFolder.resolve("lang.yml").writeText("commands:\n  description: Updated")
            try {
                gameplay.onEnable()
                assertEquals(DispatchResult.Failed.DENY, runtime.actions.runAction(paper.installer.player, place))
                reloadPaperConfiguration(dataFolder, runtime.config, gameplay, runtime.language)
                val settings = runtime.config.settings
                assertEquals(19, settings.maxChunksPerTick)
                assertFalse(settings.acid.enabled)
                assertEquals(120.0, settings.citadelTypes.types.getValue("test_wall").health.maxHealth)
                assertEquals("Updated", runtime.messages.plainText("commands.description"))
                assertEquals(BlockListType.BLACKLIST, gameplay.placement.blockList.listType)
                assertTrue(gameplay.acid.registry.settings.enabled)
                assertEquals(65.0, runtime.core.healthFacade.findDefinition(wall)?.maxHealth)
                assertEquals(DispatchResult.Ok, runtime.actions.runAction(paper.installer.player, place))
                val target = assertNotNull(paper.citadels.findProtecting(paper.position))
                val creeper = paperProxy<Entity>("creeper") { method, _ ->
                    when (method.name) {
                        "getUniqueId" -> paper.stranger.id
                        "getType" -> EntityType.CREEPER
                        else -> unsupported(method)
                    }
                }
                val block = paper.block()
                val event = EntityExplodeEvent(creeper, block.location, mutableListOf(block), 1.0f, ExplosionResult.DESTROY)
                dispatch(paper.explosionListener, event, paper.plugin)
                assertEquals(45.0, runtime.core.healthFacade.currentHealth(target))
                assertEquals(DispatchResult.Ok, runtime.actions.runAction(paper.installer.player, DismantleAction(paper.position)))
                assertTrue(paper.droppedItems.isEmpty())
            } finally {
                gameplay.onDisable()
            }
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
    fun `gameplay starts with an existing named placement executor and installs its other actions`() = platform().use { paper ->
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

        val gameplay = runtime.construct()
        assertTrue(paper.listenerRegistrations.isEmpty())
        paper.loadChunk(0, 0)
        try {
            gameplay.onEnable()
            assertGameplayListeners(paper)
            assertEquals(DispatchResult.Ok, runtime.actions.execute(sourceType, source, action))
            assertEquals(1, calls)

            assertEquals(DispatchResult.Ok, runtime.actions.execute(Player::class.java, paper.installer.player, action))
            val target = assertNotNull(paper.citadels.findProtecting(paper.position))
            assertEquals(DispatchResult.Ok, runtime.actions.execute(sourceType, source, DamageAction(paper.position, 5.0)))
            assertEquals(60.0, runtime.core.healthFacade.currentHealth(target))
        } finally {
            gameplay.onDisable()
        }
        assertTrue(paper.listenerRegistrations.isEmpty())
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
        val language = ConfigLang.defaults()
        private val placeholders = CitadelPlaceholderService(core, language.typeNames)
        val messages = MessageRender(language.messages, language.typeNames, placeholders)
        val config = ConfigPlugin.read(YamlConfiguration().apply {
            set("citadel-types.test_wall.item", "minecraft:iron_ingot")
            set("citadel-types.test_wall.lvl", 1)
            set("citadel-types.test_wall.health", 65.0)
            set("dismantle.refund-chance", 1.0)
        })

        init {
            config.settings.citadelTypes.register(core)
        }

        fun construct() =
            PaperGameplay(paper.plugin, config.settings, messages, placeholders, actions, paper.citadels,
                core, paper.materials, paper.materialPlacement, paper.blockFinder,
                ObservationService<Player>(paper.manager, ManualScheduler()))
    }
}
