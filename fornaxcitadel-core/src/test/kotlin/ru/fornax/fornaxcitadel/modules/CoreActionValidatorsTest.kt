package ru.fornax.fornaxcitadel.modules

import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinition
import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.core.citadel.Position
import ru.fornax.fornaxcitadel.core.citadel.MutableCitadelDraft
import ru.fornax.fornaxcitadel.core.component.TypeManager
import ru.fornax.fornaxcitadel.core.facade.CitadelHandle
import ru.fornax.fornaxcitadel.core.facade.CitadelManager
import ru.fornax.fornaxcitadel.core.resolver.CitadelResolver
import ru.fornax.fornaxcitadel.core.storage.ChunkCord
import ru.fornax.fornaxcitadel.core.storage.CitadelStorage
import ru.fornax.fornaxcitadel.core.storage.WXZCord
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult
import ru.fornax.fornaxcitadel.core.systems.dispatcher.SystemSource
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.health.DamageModifier
import ru.fornax.fornaxcitadel.modules.place.PlaceAction
import ru.fornax.fornaxcitadel.modules.remove.RemoveAction
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CoreActionValidatorsTest {
    @Test
    fun `core executors reject invalid targets after authorization`() {
        val fixture = Fixture(approve = true)
        for (position in listOf(POSITION.copy(y = -65), POSITION.copy(x = 524288), UNLOADED)) {
            for (action in targetActions(position) + PlaceAction(position, TYPE)) {
                assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, fixture.execute(action))
            }
        }
        for (action in targetActions(POSITION)) {
            assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, fixture.execute(action))
        }
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, fixture.execute(
            PlaceAction(POSITION, Key("test", "unknown"))
        ))
        fixture.create()
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, fixture.execute(
            PlaceAction(POSITION, TYPE)
        ))
        assertTrue(fixture.completed.isEmpty())
    }

    @Test
    fun `placement also requires a loaded and unoccupied responsible position`() {
        val fixture = Fixture(approve = true)
        fixture.responsible = UNLOADED
        val action = PlaceAction(POSITION, TYPE)
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, fixture.execute(action))

        fixture.responsible = SECOND
        fixture.create(SECOND)
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, fixture.execute(action))
        assertTrue(fixture.completed.isEmpty())
    }

    @Test
    fun `valid prerequisites remain neutral and do not authorize protected actions`() {
        val fixture = Fixture()
        fixture.create()
        for (action in targetActions(POSITION)) {
            assertEquals(DispatchResult.Failed.ABSTAIN, fixture.execute(action))
        }
        assertTrue(fixture.completed.isEmpty())
        val place = PlaceAction(SECOND, TYPE)
        assertEquals(DispatchResult.Ok, fixture.execute(place))
        assertEquals(listOf<Action>(place), fixture.completed)
    }

    @Test
    fun `missing health passes validation and is handled by the damage service`() {
        val fixture = Fixture()
        val target = fixture.create(withHealth = false)
        var calculations = 0
        fixture.addon.health.registerModifier(DamageModifier { _, _, _ ->
            calculations++
            0.0
        })

        val damage = DamageAction(POSITION, 1.0)
        val destroy = DamageAction(POSITION, 0.0, DamageAction.Mode.DESTROY)
        assertEquals(DispatchResult.Failed.ABSTAIN, fixture.execute(damage))
        assertEquals(DispatchResult.Failed.ABSTAIN, fixture.execute(destroy))
        fixture.approve()
        assertEquals(DispatchResult.Ok, fixture.execute(damage))
        assertFalse(target.isCurrent)
        assertEquals(1, calculations)
        val replacement = fixture.create(withHealth = false)
        assertEquals(DispatchResult.Ok, fixture.execute(destroy))
        assertFalse(replacement.isCurrent)
        assertEquals(1, calculations)
    }

    @Test
    fun `each dispatch validates current target availability`() {
        val fixture = Fixture(approve = true)
        fixture.create()
        val chunk = fixture.storage.chunk
        fixture.storage.chunk = null
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, fixture.execute(RemoveAction(POSITION)))
        assertTrue(fixture.completed.isEmpty())

        fixture.storage.chunk = chunk
        val damage = DamageAction(SECOND, 1.0)
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, fixture.execute(damage))
        fixture.create(SECOND)
        assertEquals(DispatchResult.Ok, fixture.execute(damage))
        assertEquals(listOf<Action>(damage), fixture.completed)
    }

    @Test
    fun `physical placement checks the responsible position before an initializer runs`() {
        val evaluated = mutableListOf<Position>()
        val fixture = Fixture { position ->
            evaluated.add(position)
            false
        }
        fixture.responsible = SECOND
        val key = Key("test", "physical")
        fixture.addon.registerDefinition(CitadelDefinition(key, listOf(placementInitializer {
            error("An unsupported block cannot be initialized")
        })))
        assertEquals(DispatchResult.Failed.EXECUTOR_FAILED, fixture.execute(PlaceAction(POSITION, key)))
        assertEquals(listOf(SECOND), evaluated)
        assertTrue(fixture.completed.isEmpty())
    }

    private class Fixture(approve: Boolean = false, canReinforce: (Position) -> Boolean = { true }) {
        val storage = MemoryStorage()
        val manager = CitadelManager(storage, TypeManager())
        var responsible = POSITION
        private val resolver = object : CitadelResolver {
            override fun getResponsiblePosition(position: Position) =
                if (position == POSITION) responsible else position

            override fun getProtectionCandidates(position: Position) = sequenceOf(position)
        }
        val citadels = CitadelFacade(manager, resolver)
        val addon: CoreGameplay
        val completed = mutableListOf<Action>()
        private val actions = ActionFacade { _, action -> completed.add(action) }

        fun execute(action: Action) = actions.execute(SystemSource::class.java, SystemSource, action)

        init {
            if (approve) approve()
            addon = CoreGameplay(citadels, canReinforce)
            addon.registerSystemActions(actions)
            addon.registerDefinition(CitadelDefinition(TYPE, emptyList()))
        }

        fun create(position: Position = POSITION, withHealth: Boolean = true): CitadelHandle {
            val draft = MutableCitadelDraft(position).apply {
                addComponent(CitadelKind::class.java, CitadelKind(TYPE))
                if (withHealth) addComponent(ru.fornax.fornaxcitadel.modules.health.Health::class.java, ru.fornax.fornaxcitadel.modules.health.Health(20.0))
            }
            assertTrue(manager.createCitadel(draft))
            return assertNotNull(manager.findCitadel(position.world, position.x, position.y, position.z))
        }

        fun approve() {
            actions.registerHandler(SystemSource::class.java, Key("test", "approve"), Action::class.java) { _, _ -> Result.GRANT }
        }
    }

    private class MemoryStorage : CitadelStorage {
        var chunk: ChunkCord? = ChunkCord(WXZCord(WORLD, 0, 0))
        override fun getIfChunkLoaded(location: WXZCord) = chunk?.takeIf { it.location == location }
        override fun loadChunk(location: WXZCord): Nothing = error("Unexpected chunk load")
        override fun unloadChunk(location: WXZCord): Nothing = error("Unexpected chunk unload")
        override fun updateOpaque(chunk: ChunkCord): Nothing = error("Unexpected opaque update")
        override fun updateOpaque(key: Key): Nothing = error("Unexpected opaque update")
        override fun beginSavePass(): Nothing = error("Unexpected autosave")
        override fun saveAll(): Nothing = error("Unexpected save")
        override fun closeAndSaveAll(): Nothing = error("Unexpected close")
    }

    private companion object {
        val WORLD = UUID(1L, 2L)
        val POSITION = Position(WORLD, 1, 64, 2)
        val SECOND = POSITION.copy(x = 2)
        val UNLOADED = POSITION.copy(x = 16)
        val TYPE = Key("test", "reinforced")

        fun targetActions(position: Position): List<Action> = listOf(
            DamageAction(position, 1.0),
            DamageAction(position, 0.0, DamageAction.Mode.DESTROY),
            RemoveAction(position)
        )
    }
}
