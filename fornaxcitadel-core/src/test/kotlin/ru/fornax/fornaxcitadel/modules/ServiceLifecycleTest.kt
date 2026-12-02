package ru.fornax.fornaxcitadel.modules

import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinition
import ru.fornax.fornaxcitadel.core.citadel.CitadelInitializer
import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.citadel.CitadelOwner
import ru.fornax.fornaxcitadel.core.component.TypeManager
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.resolver.ExactPositionResolver
import ru.fornax.fornaxcitadel.core.facade.CitadelManager
import ru.fornax.fornaxcitadel.core.storage.ChunkCord
import ru.fornax.fornaxcitadel.core.storage.CitadelStorage
import ru.fornax.fornaxcitadel.core.storage.WXZCord
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.health.DamageModifier
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.modules.health.HealthDefinition
import ru.fornax.fornaxcitadel.modules.health.Maturing
import ru.fornax.fornaxcitadel.modules.health.MaturingInitializer
import ru.fornax.fornaxcitadel.modules.health.MaturationDefinition
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ServiceLifecycleTest {
    @Test
    fun `core gameplay registers persisted types and exact executors`() {
        val fixture = RootFixture()

        assertNotNull(fixture.types.getType(CitadelKind::class.java))
        assertNotNull(fixture.types.getType(CitadelOwner::class.java))
        assertNotNull(fixture.types.getType(Health::class.java))
        assertNotNull(fixture.types.getType(Maturing::class.java))
        for (actionClass in listOf(PlaceAction::class.java, DamageAction::class.java, RemoveAction::class.java)) {
            assertFailsWith<IllegalArgumentException> {
                fixture.actions.registerExecutor(SystemSource::class.java, actionClass) { _, _ -> true }
            }
        }
    }

    @Test
    fun `a late conflict leaves core registrations untouched and the installation can be retried`() {
        val core = RootFixture().addon
        val actions = ActionFacade { _, _ -> }
        val damage = DamageAction(POSITION, 1.0)
        actions.registerExecutor(SystemSource::class.java, DamageAction::class.java) { _, _ -> true }
        actions.registerHandler(SystemSource::class.java, Key("test", "grant"), DamageAction::class.java) { _, _ -> Result.GRANT }

        assertFailsWith<IllegalArgumentException> { core.registerSystemActions(actions) }
        assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, actions.execute(SystemSource::class.java, SystemSource, PlaceAction(POSITION, TYPE)))
        assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, actions.execute(SystemSource::class.java, SystemSource, RemoveAction(POSITION)))
        assertEquals(DispatchResult.Ok, actions.execute(SystemSource::class.java, SystemSource, damage))

        actions.unregisterExecutor(SystemSource::class.java, DamageAction::class.java)
        core.registerSystemActions(actions)
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, actions.execute(SystemSource::class.java, SystemSource, damage))
    }

    @Test
    fun `a conflict on the system grant rolls back core operations and preserves the existing handler`() {
        val core = RootFixture().addon
        val actions = ActionFacade { _, _ -> }
        val sourceType = SystemSource::class.java
        val key = Key("citadel", "system_place")
        val place = PlaceAction(POSITION, TYPE)
        actions.registerHandler(sourceType, key, PlaceAction::class.java) { _, _ -> Result.GRANT }

        assertFailsWith<IllegalStateException> { core.registerSystemActions(actions) }
        assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, actions.execute(sourceType, SystemSource, place))
        actions.registerExecutor(sourceType, PlaceAction::class.java) { _, _ -> true }
        assertEquals(DispatchResult.Ok, actions.execute(sourceType, SystemSource, place))

        actions.unregisterExecutor(sourceType, PlaceAction::class.java)
        actions.unregisterHandler(sourceType, key)
        core.registerSystemActions(actions)
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, actions.execute(sourceType, SystemSource, place))
    }

    @Test
    fun `external damage handler can veto an otherwise authorized request`() {
        val fixture = RootFixture()
        fixture.addon.registerDefinition(CitadelDefinition(TYPE, initializers()))
        fixture.load()
        assertEquals(DispatchResult.Ok, fixture.execute(PlaceAction(POSITION, TYPE)))
        val damage = DamageAction(POSITION, 2.0)
        val veto = Key("external", "veto")
        fixture.actions.registerHandler(SystemSource::class.java, veto, DamageAction::class.java) { _, _ -> Result.DENY }
        assertEquals(DispatchResult.Failed.DENY, fixture.execute(damage))
        fixture.actions.unregisterHandler(SystemSource::class.java, veto)

        assertEquals(DispatchResult.Ok, fixture.execute(damage))
        assertEquals(8.0, fixture.citadels.findProtecting(POSITION)?.getComponent(Health::class.java)?.health)
    }

    @Test
    fun `unregistering a damage executor keeps persisted types definitions and placed components`() {
        val fixture = RootFixture()
        fixture.addon.registerDefinition(CitadelDefinition(TYPE, initializers()))
        fixture.load()
        assertEquals(DispatchResult.Ok, fixture.execute(PlaceAction(POSITION, TYPE)))
        val original = assertNotNull(fixture.citadels.findProtecting(POSITION))
        fixture.actions.unregisterExecutor(SystemSource::class.java, DamageAction::class.java)

        val damage = DamageAction(POSITION, 2.0)
        assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, fixture.execute(damage))
        assertEquals(10.0, original.getComponent(Health::class.java)?.health)
        assertNotNull(fixture.addon.definitions.find(TYPE))
        assertEquals(1_000L, original.getComponent(Maturing::class.java)?.startedAtMillis)

        fixture.actions.registerExecutor(SystemSource::class.java, DamageAction::class.java, fixture.addon.health::onDamage)
        assertEquals(DispatchResult.Ok, fixture.execute(damage))
        assertEquals(8.0, original.getComponent(Health::class.java)?.health)
    }

    @Test
    fun `external modifiers can prevent lethal damage to a newly placed citadel`() {
        val fixture = RootFixture()
        fixture.load()
        val health = fixture.addon.health
        health.registerDefinition(TYPE, HealthDefinition(100.0))
        val citadel = assertNotNull(fixture.citadels.createCitadel(POSITION) { draft ->
            draft.addComponent(CitadelKind::class.java, CitadelKind(TYPE))
            draft.addComponent(Health::class.java, Health(100.0))
            draft.addComponent(Maturing::class.java, Maturing(Long.MAX_VALUE))
        })
        val seen = mutableListOf<Double>()
        val shield = DamageModifier { _, _, damage ->
            seen.add(damage)
            0.0
        }
        health.registerModifier(shield)
        assertFalse(health.damage(citadel, 2.0))
        assertTrue(citadel.isCurrent)
        assertEquals(listOf(2.0), seen)
        health.unregisterModifier(shield)
        assertTrue(health.damage(citadel, 2.0))
        assertFalse(citadel.isCurrent)
    }

    private class RootFixture {
        val types = TypeManager()
        private val storage = MemoryStorage()
        val citadels = CitadelFacade(CitadelManager(storage, types), ExactPositionResolver)
        val actions = ActionFacade { _, _ -> }
        val addon = CoreGameplay(citadels)

        init {
            addon.registerSystemActions(actions)
            actions.registerHandler(SystemSource::class.java, Key("test", "damage"), DamageAction::class.java) { _, _ -> Result.GRANT }
            addon.maturation.registerDefinition(TYPE, MaturationDefinition(Duration.ofSeconds(10)))
        }

        fun execute(action: Action) = actions.execute(SystemSource::class.java, SystemSource, action)
        fun load() = ChunkCord(WXZCord(POSITION.world, 0, 0)).also { storage.chunk = it }
    }

    private class MemoryStorage : CitadelStorage {
        var chunk: ChunkCord? = null
        override fun getIfChunkLoaded(location: WXZCord): ChunkCord? = chunk?.takeIf { it.location == location }
        override fun loadChunk(location: WXZCord): Nothing = error("Unexpected chunk load")
        override fun unloadChunk(location: WXZCord): Nothing = error("Unexpected chunk unload")
        override fun updateOpaque(chunk: ChunkCord): Nothing = error("Unexpected opaque update")
        override fun updateOpaque(key: Key): Nothing = error("Unexpected opaque update")
        override fun beginSavePass(): Nothing = error("Unexpected autosave")
        override fun saveAll(): Nothing = error("Unexpected save")
        override fun closeAndSaveAll(): Nothing = error("Unexpected close")
    }

    private companion object {
        val POSITION = Position(UUID(1L, 2L), 1, 64, 2)
        val TYPE = Key("test", "standalone")
        fun initializers(): List<CitadelInitializer> = listOf(
            placementInitializer { draft -> draft.addComponent(Health::class.java, Health(10.0)) },
            MaturingInitializer(Clock.fixed(Instant.ofEpochMilli(1_000L), ZoneOffset.UTC))
        )

    }
}
