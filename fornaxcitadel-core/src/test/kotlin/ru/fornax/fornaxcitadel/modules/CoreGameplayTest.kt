package ru.fornax.fornaxcitadel.modules

import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action
import ru.fornax.fornaxcitadel.core.facade.ActionFacade
import ru.fornax.fornaxcitadel.core.systems.dispatcher.NamedSource
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result
import ru.fornax.fornaxcitadel.addon.CoreGameplay
import ru.fornax.fornaxcitadel.core.facade.CitadelFacade
import ru.fornax.fornaxcitadel.core.resolver.ExactPositionResolver
import ru.fornax.fornaxcitadel.core.citadel.CitadelDefinition
import ru.fornax.fornaxcitadel.core.citadel.CitadelInitializer
import ru.fornax.fornaxcitadel.core.citadel.CitadelKind
import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition
import ru.fornax.fornaxcitadel.core.component.TypeManager
import ru.fornax.fornaxcitadel.core.facade.ComponentManager
import ru.fornax.fornaxcitadel.core.facade.ReadableHandle
import ru.fornax.fornaxcitadel.core.scheduler.ManualScheduler
import ru.fornax.fornaxcitadel.core.serialization.ChunkCordSnapshotMapper
import ru.fornax.fornaxcitadel.core.storage.ChunkBackendLifecycleCoordinator
import ru.fornax.fornaxcitadel.core.storage.ChunkCordSnapshot
import ru.fornax.fornaxcitadel.core.storage.DBStorage
import ru.fornax.fornaxcitadel.core.storage.WXZCord
import ru.fornax.fornaxcitadel.core.util.Key
import ru.fornax.fornaxcitadel.modules.health.DamageAction
import ru.fornax.fornaxcitadel.modules.health.DamageModifier
import ru.fornax.fornaxcitadel.modules.health.Health
import ru.fornax.fornaxcitadel.modules.health.HealthDefinition
import ru.fornax.fornaxcitadel.modules.health.HealthInitializer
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
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CoreGameplayTest {
    @Test
    fun `addon rejects duplicate registrations while its registry accepts the same instance again`() {
        val addon = Fixture().addon
        val original = CitadelDefinition(DEFAULT_KIND, emptyList())
        val replacement = CitadelDefinition(DEFAULT_KIND, emptyList())
        addon.registerDefinition(original)

        assertFailsWith<IllegalArgumentException> { addon.registerDefinition(original) }
        assertFailsWith<IllegalArgumentException> { addon.registerDefinition(replacement) }
        addon.definitions.register(original)
        assertFailsWith<IllegalArgumentException> { addon.definitions.register(replacement) }
        assertSame(original, addon.definitions.find(DEFAULT_KIND))
    }

    @Test
    fun `placement publishes a complete citadel and occupied placement leaves it unchanged`() {
        val fixture = Fixture()
        val clock = Clock.fixed(Instant.ofEpochMilli(1_793_204_123_456L), ZoneOffset.UTC)
        fixture.register(initializers = listOf(MaturingInitializer(clock)))
        fixture.addon.maturation.registerDefinition(DEFAULT_KIND, MaturationDefinition(Duration.ofSeconds(1), 5.0))
        fixture.load()
        var observedKind: Key? = null
        var observedHealth: Double? = null
        var observedStart: Long? = null
        fixture.onSuccess = { action ->
            if (action is PlaceAction) {
                val handle = fixture.handle(action.position)
                observedKind = handle.getComponent(CitadelKind::class.java)?.definitionKey
                observedHealth = handle.getComponent(Health::class.java)?.health
                observedStart = handle.getComponent(Maturing::class.java)?.startedAtMillis
            }
        }

        assertTrue(fixture.place())

        assertEquals(DEFAULT_KIND, observedKind)
        assertEquals(100.0, observedHealth)
        assertEquals(clock.millis(), observedStart)
        assertEquals(listOf(POSITION), fixture.placements)
        val original = fixture.handle()
        fixture.chunk().resetDirty()

        assertFalse(fixture.place(source = STRANGER_SOURCE))
        assertTrue(original.isCurrent)
        assertEquals(100.0, fixture.health().health)
        assertEquals(clock.millis(), fixture.handle().getComponent(Maturing::class.java)?.startedAtMillis)
        assertEquals(1, fixture.placements.size)
        assertFalse(fixture.chunk().isDirty)
    }

    @Test
    fun `vetoed placement leaves no entity components or notification`() {
        val fixture = Fixture()
        fixture.register()
        fixture.load()
        fixture.reject(PlaceAction::class.java)

        assertFalse(fixture.place())

        assertNull(fixture.find())
        assertTrue(fixture.chunk().isEmpty)
        assertFalse(fixture.chunk().isDirty)
        assertTrue(fixture.placements.isEmpty())
    }

    @Test
    fun `initializer failure discards the entire unpublished draft`() {
        val fixture = Fixture()
        fixture.register(initializers = listOf(placementInitializer { draft ->
            draft.addComponent(Maturing::class.java, Maturing(123L))
            error("Initialization failed after preparing a component")
        }))
        fixture.load()

        assertFailsWith<IllegalStateException> { fixture.place() }

        assertNull(fixture.find())
        assertTrue(fixture.chunk().isEmpty)
        assertFalse(fixture.chunk().isDirty)
        assertTrue(fixture.placements.isEmpty())
    }

    @Test
    fun `custom removal validator dismantles immediately only after global validation allows the action`() {
        val fixture = Fixture({ source, _ -> source.actorId == PLACER })
        fixture.register(authorizeDamage = { _, _ -> false })
        fixture.load()
        assertTrue(fixture.place())

        assertTrue(fixture.remove(PLACER_SOURCE))

        assertNull(fixture.find())
        assertEquals(listOf(POSITION), fixture.removals.map { it.position })
        assertEquals(listOf(false), fixture.removalSawExistingEntity)

        val protected = Fixture({ source, _ -> source.actorId == PLACER })
        protected.register(authorizeDamage = { _, _ -> false })
        protected.load()
        assertTrue(protected.place())
        protected.chunk().resetDirty()
        protected.reject(RemoveAction::class.java)

        assertFalse(protected.remove(PLACER_SOURCE))
        assertEquals(100.0, protected.health().health)
        assertFalse(protected.chunk().isDirty)
        assertTrue(protected.removals.isEmpty())
    }

    @Test
    fun `damage updates health and death removes once without running removal vetoes`() {
        val fixture = Fixture()
        fixture.register()
        fixture.load()
        assertTrue(fixture.place())
        var removalValidationCalls = 0
        fixture.actions.registerHandler(NamedSource::class.java, Key("test", "remove_veto"), RemoveAction::class.java) { _, _ ->
            removalValidationCalls++
            Result.DENY
        }

        val hit = DamageAction(POSITION, 25.0)
        val lethalHit = DamageAction(POSITION, 75.0)
        assertTrue(fixture.execute(hit, STRANGER_SOURCE))
        assertEquals(75.0, fixture.health().health)
        assertTrue(fixture.removals.isEmpty())
        assertTrue(fixture.execute(lethalHit, STRANGER_SOURCE))

        assertNull(fixture.find())
        assertEquals(0, removalValidationCalls)
        assertEquals(listOf(hit, lethalHit), fixture.damages)
        assertSame(lethalHit, fixture.damages.last())
        assertEquals(listOf(true, false), fixture.damageSawExistingEntity)
        assertTrue(fixture.removals.isEmpty())
        assertFalse(fixture.damage(STRANGER_SOURCE, 1.0))
        assertEquals(2, fixture.damages.size)
    }

    @Test
    fun `invulnerable type rejects damage from attributed and anonymous sources even with health`() {
        val fixture = Fixture()
        fixture.register(authorizeDamage = { _, _ -> false })
        fixture.load()
        assertTrue(fixture.place())
        fixture.chunk().resetDirty()

        assertFalse(fixture.damage(PLACER_SOURCE, 1_000.0))
        assertFalse(fixture.damage(STRANGER_SOURCE, 1_000.0))
        assertFalse(
            fixture.execute(DamageAction(POSITION, 1_000.0), NamedSource(PLAYER_SOURCE))
        )

        assertEquals(100.0, fixture.health().health)
        assertFalse(fixture.chunk().isDirty)
        assertTrue(fixture.removals.isEmpty())
    }

    @Test
    fun `invulnerable definition needs no artificial health component`() {
        val fixture = Fixture()
        fixture.register(maxHealth = null, authorizeDamage = { _, _ -> false })
        fixture.load()
        assertTrue(fixture.place())

        assertNull(fixture.handle().getComponent(Health::class.java))
        assertFalse(fixture.damage(PLACER_SOURCE, 100.0))
        assertFalse(
            fixture.execute(DamageAction(POSITION, 100.0), NamedSource(PLAYER_SOURCE))
        )
        assertNotNull(fixture.find())
        assertTrue(fixture.removals.isEmpty())
    }

    @Test
    fun `explicit destruction is denied by default even when ordinary damage is allowed`() {
        for (withHealth in listOf(false, true)) {
            val fixture = Fixture()
            fixture.register(maxHealth = if (withHealth) 100.0 else null)
            fixture.load()
            assertTrue(fixture.place())
            val original = fixture.handle()
            fixture.chunk().resetDirty()

            for (source in listOf(PLACER_SOURCE, STRANGER_SOURCE)) {
                assertFalse(fixture.destroy(source))
            }

            assertTrue(original.isCurrent)
            if (withHealth) assertEquals(100.0, fixture.health().health)
            assertFalse(fixture.chunk().isDirty)
            assertTrue(fixture.removals.isEmpty())
        }
    }

    @Test
    fun `authorized destruction removes protected healthy and healthless citadels without damage modifiers`() {
        for (withHealth in listOf(false, true)) {
            var modifierCalls = 0
            val fixture = Fixture(authorizeDestruction = { source, citadel ->
                source.actorId == PLACER && citadel.position == POSITION
            })
            fixture.addon.health.registerModifier(DamageModifier { _, _, _ ->
                modifierCalls++
                error("Destruction must not calculate damage")
            })
            fixture.register(maxHealth = if (withHealth) 100.0 else null, authorizeDamage = { _, _ -> false })
            fixture.load()
            assertTrue(fixture.place())
            if (withHealth) assertTrue(fixture.handle().editComponent(Health::class.java) { it.health = 73.0 })
            fixture.manager.saveAll().join()
            val original = fixture.handle()
            val originalHealth = original.getComponent(Health::class.java)
            fixture.chunk().resetDirty()
            // Explicit destruction stays in the damage pipeline; administrative validators do not apply.
            fixture.reject(RemoveAction::class.java)

            assertFalse(fixture.destroy(STRANGER_SOURCE))
            assertFalse(fixture.chunk().isDirty)
            assertTrue(fixture.destroy(PLACER_SOURCE))

            assertEquals(0, modifierCalls)
            if (withHealth) assertEquals(73.0, assertNotNull(originalHealth).health)
            assertFalse(original.isCurrent)
            assertNull(fixture.find())
            assertTrue(fixture.chunk().isEmpty)
            assertTrue(fixture.chunk().isDirty)
            assertEquals(POSITION, fixture.damages.single().position)
            assertEquals(DamageAction.Mode.DESTROY, fixture.damages.single().mode)
            assertTrue(fixture.removals.isEmpty())
            assertEquals(listOf(false), fixture.damageSawExistingEntity)
            assertFalse(fixture.destroy(PLACER_SOURCE))
            assertEquals(1, fixture.damages.size)

            fixture.manager.unloadChunk(WORLD, 0, 0).join()
            fixture.load()

            assertNull(fixture.find())
            assertTrue(fixture.chunk().isEmpty)
            assertEquals(1, fixture.damages.size)
        }
    }

    @Test
    fun `generic and damage validators can reject authorized destruction`() {
        for (rejectedType in listOf(Action::class.java, DamageAction::class.java)) {
            val fixture = Fixture(authorizeDestruction = { _, _ -> true })
            fixture.register(authorizeDamage = { _, _ -> false })
            fixture.load()
            assertTrue(fixture.place())
            fixture.chunk().resetDirty()
            fixture.reject(rejectedType)

            assertFalse(fixture.destroy(PLACER_SOURCE))

            assertEquals(100.0, fixture.health().health)
            assertFalse(fixture.chunk().isDirty)
            assertTrue(fixture.removals.isEmpty())
        }
    }

    @Test
    fun `destruction denies missing and unloaded targets without loading chunks`() {
        var validationCalls = 0
        val fixture = Fixture(authorizeDestruction = { _, _ -> validationCalls++; true })
        fixture.register()

        assertFalse(fixture.destroy(PLACER_SOURCE))
        assertFalse(fixture.manager.isChunkLoaded(WORLD, 0, 0))
        fixture.load()
        assertFalse(fixture.destroy(PLACER_SOURCE))
        assertFalse(fixture.chunk().isDirty)
        assertTrue(fixture.place())
        fixture.manager.unloadChunk(WORLD, 0, 0).join()

        assertFalse(fixture.destroy(PLACER_SOURCE))

        assertFalse(fixture.manager.isChunkLoaded(WORLD, 0, 0))
        assertEquals(0, validationCalls)
        assertTrue(fixture.removals.isEmpty())
        fixture.load()
        assertEquals(100.0, fixture.health().health)
    }

    @Test
    fun `damage constructors retain ordinary damage and never use destruction authorization`() {
        val fixture = Fixture(authorizeDestruction = { _, _ ->
            error("Ordinary damage must not use destruction authorization")
        })
        fixture.register()
        fixture.load()
        assertTrue(fixture.place())
        val actions = listOf(
            DamageAction(POSITION, 10.0),
            DamageAction(WORLD, POSITION.x, POSITION.y, POSITION.z, 10.0)
        )

        for (action in actions) {
            assertEquals(DamageAction.Mode.DAMAGE, action.mode)
            assertTrue(fixture.execute(action))
        }

        assertEquals(80.0, fixture.health().health)
        assertTrue(fixture.removals.isEmpty())
    }

    @Test
    fun `type validators and common validators apply to every damage action`() {
        val fixture = Fixture()
        fixture.register(authorizeDamage = { source, citadel ->
            source.actorId == PLACER && citadel.position == POSITION
        })
        fixture.load()
        assertTrue(fixture.place())
        fixture.chunk().resetDirty()

        assertFalse(fixture.damage(STRANGER_SOURCE, 10.0))
        assertEquals(100.0, fixture.health().health)
        assertFalse(fixture.chunk().isDirty)

        assertTrue(fixture.damage(PLACER_SOURCE, 10.0))
        assertEquals(90.0, fixture.health().health)
        fixture.chunk().resetDirty()
        fixture.reject(DamageAction::class.java)

        assertFalse(fixture.damage(PLACER_SOURCE, 10.0))
        assertEquals(90.0, fixture.health().health)
        assertFalse(fixture.chunk().isDirty)
    }

    @Test
    fun `a type with health but no approving damage validator rejects damage`() {
        val fixture = Fixture()
        fixture.addon.health.registerDefinition(DEFAULT_KIND, HealthDefinition(100.0))
        fixture.addon.registerDefinition(CitadelDefinition(DEFAULT_KIND, listOf(HealthInitializer(fixture.addon.healthFacade))))
        fixture.load()
        assertTrue(fixture.place())
        fixture.chunk().resetDirty()

        assertFalse(fixture.damage(PLACER_SOURCE, 100.0))
        assertEquals(100.0, fixture.health().health)
        assertFalse(fixture.chunk().isDirty)
        assertTrue(fixture.removals.isEmpty())
    }

    @Test
    fun `unloaded absent unknown occupied and unhandled actions are denied`() {
        val fixture = Fixture()
        fixture.register()

        assertFalse(fixture.place())
        assertFalse(fixture.damage(STRANGER_SOURCE, 1.0))
        fixture.load()
        assertFalse(fixture.damage(STRANGER_SOURCE, 1.0))
        assertFalse(fixture.place(key = Key("test", "missing")))
        assertTrue(fixture.place())
        assertFalse(fixture.place())
        assertFalse(
            fixture.execute(object : Action { override val key = Key("test", "unhandled") })
        )
    }

    @Test
    fun `one addon applies maturation per target while stored health stays directly readable`() {
        val fixture = Fixture()
        val clock = Clock.fixed(Instant.ofEpochMilli(Long.MAX_VALUE), ZoneOffset.UTC)
        fixture.register(maxHealth = 25.0)
        fixture.register(MATURING_KIND, initializers = listOf(MaturingInitializer(clock)))
        fixture.addon.maturation.registerDefinition(MATURING_KIND, MaturationDefinition(Duration.ofSeconds(1), 5.0))
        fixture.load()
        assertTrue(fixture.place())
        assertTrue(fixture.place(SECOND_POSITION, MATURING_KIND))
        fixture.chunk().resetDirty()


        assertEquals(100.0, fixture.health(SECOND_POSITION).health)
        assertFalse(fixture.chunk().isDirty)
        assertTrue(fixture.damage(STRANGER_SOURCE, 5.0))
        assertTrue(fixture.damage(STRANGER_SOURCE, 10.0, SECOND_POSITION))
        assertEquals(20.0, fixture.health().health)
        assertEquals(50.0, fixture.health(SECOND_POSITION).health)

        assertTrue(fixture.handle(SECOND_POSITION).editComponent(Maturing::class.java) { it.startedAtMillis = 0L })
        fixture.chunk().resetDirty()
        assertEquals(50.0, fixture.health(SECOND_POSITION).health)

        assertFalse(fixture.chunk().isDirty)
        assertTrue(fixture.damage(STRANGER_SOURCE, 10.0, SECOND_POSITION))
        assertEquals(40.0, fixture.health(SECOND_POSITION).health)
    }

    @Test
    fun `administrative removal requires explicit authorization and source names grant no privilege`() {
        val fixture = Fixture({ source, _ -> source.actorId == ADMIN })
        fixture.register()
        fixture.load()
        assertTrue(fixture.place())
        val forgedSource = NamedSource(Key("test", "admin"), STRANGER)

        assertFalse(fixture.remove(forgedSource))
        assertFalse(fixture.remove(PLACER_SOURCE))
        assertNotNull(fixture.find())
        assertTrue(
            fixture.remove(NamedSource(PLAYER_SOURCE, ADMIN))
        )

        assertNull(fixture.find())
        assertEquals(listOf(POSITION), fixture.removals.map { it.position })
    }

    @Test
    fun `administrative removal is denied by default`() {
        val fixture = Fixture()
        fixture.register()
        fixture.load()
        assertTrue(fixture.place())

        assertFalse(fixture.remove(NamedSource(PLAYER_SOURCE)))
        assertNotNull(fixture.find())
    }

    @Test
    fun `direct services change state without dispatching action handlers`() {
        val fixture = Fixture()
        fixture.register()
        fixture.load()

        assertTrue(fixture.addon.place.place(PlaceAction(POSITION, DEFAULT_KIND), PLACER))
        assertTrue(fixture.addon.place.place(PlaceAction(SECOND_POSITION, DEFAULT_KIND), PLACER))
        val first = fixture.handle()
        val second = fixture.handle(SECOND_POSITION)
        assertTrue(fixture.addon.health.damage(first, 25.0))
        assertEquals(75.0, fixture.health().health)
        assertTrue(fixture.addon.remove.remove(first))
        assertEquals(1, fixture.addon.remove.removeAll(listOf(first, second)))

        assertFalse(first.isCurrent)
        assertFalse(second.isCurrent)
        assertTrue(fixture.chunk().isEmpty)
        assertTrue(fixture.completed.isEmpty())
    }

    @Test
    fun `save and reload preserve type damage and maturation without another placement`() {
        val fixture = Fixture()
        val startedAt = Long.MAX_VALUE
        val clock = Clock.fixed(Instant.ofEpochMilli(startedAt), ZoneOffset.UTC)
        fixture.register(initializers = listOf(MaturingInitializer(clock)))
        fixture.addon.maturation.registerDefinition(DEFAULT_KIND, MaturationDefinition(Duration.ofSeconds(1), 5.0))
        fixture.load()
        assertTrue(fixture.place())
        assertTrue(fixture.damage(STRANGER_SOURCE, 15.0))
        val oldHandle = fixture.handle()

        fixture.manager.unloadChunk(WORLD, 0, 0).join()
        fixture.load()

        val restored = fixture.handle()
        assertFalse(oldHandle.isCurrent)
        assertEquals(DEFAULT_KIND, restored.getComponent(CitadelKind::class.java)?.definitionKey)
        val maturing = assertNotNull(restored.getComponent(Maturing::class.java))
        assertEquals(startedAt, maturing.startedAtMillis)
        assertEquals(25.0, fixture.health().health)

        assertFalse(fixture.chunk().isDirty)
        assertTrue(fixture.damage(STRANGER_SOURCE, 1.0))
        assertEquals(20.0, fixture.health().health)

        assertTrue(restored.editComponent(Maturing::class.java) { it.startedAtMillis = 0L })
        fixture.manager.unloadChunk(WORLD, 0, 0).join()
        fixture.load()

        assertEquals(20.0, fixture.health().health)

        assertFalse(fixture.chunk().isDirty)
        assertTrue(fixture.damage(STRANGER_SOURCE, 5.0))
        assertEquals(15.0, fixture.health().health)
        assertEquals(listOf(POSITION), fixture.placements)
        assertTrue(fixture.chunk().isDirty)
    }

    @Test
    fun `removal using an expired handle cannot delete a replacement at the same position`() {
        val fixture = Fixture()
        fixture.register()
        fixture.load()
        assertTrue(fixture.place())
        val oldHandle = fixture.handle()
        assertTrue(fixture.damage(PLACER_SOURCE, 100.0))
        assertTrue(fixture.place(source = STRANGER_SOURCE))
        val replacement = fixture.handle()
        fixture.chunk().resetDirty()

        assertFalse(fixture.addon.remove.remove(oldHandle))

        assertFalse(oldHandle.isCurrent)
        assertTrue(replacement.isCurrent)
        assertEquals(100.0, fixture.health().health)
        assertEquals(1, fixture.damages.size)
        assertTrue(fixture.removals.isEmpty())
        assertFalse(fixture.chunk().isDirty)
    }

    private class Fixture(
        authorizeRemoval: ((NamedSource, ReadableHandle) -> Boolean)? = null,
        authorizeDestruction: ((NamedSource, ReadableHandle) -> Boolean)? = null
    ) {
        val types = TypeManager()
        val mapper = ChunkCordSnapshotMapper(types)
        val backend = MemoryBackend()
        val scheduler = ManualScheduler()
        val storage = ChunkBackendLifecycleCoordinator(backend, scheduler, mapper, Executor(Runnable::run))
        val manager = ComponentManager(storage, types)
        val citadels = CitadelFacade(manager, ExactPositionResolver)
        val addon = CoreGameplay(citadels)

        val completed = mutableListOf<Action>()
        val placements get() = completed.filterIsInstance<PlaceAction>().map { it.position }
        val removals get() = completed.filterIsInstance<RemoveAction>()
        val damages get() = completed.filterIsInstance<DamageAction>()
        val removalSawExistingEntity = mutableListOf<Boolean>()
        val damageSawExistingEntity = mutableListOf<Boolean>()

        var onSuccess: (Action) -> Unit = {}
        val actions = ActionFacade { _, action ->
            completed.add(action)
            when (action) {
                is RemoveAction -> removalSawExistingEntity.add(find(action.position) != null)
                is DamageAction -> damageSawExistingEntity.add(find(action.position) != null)
            }
            onSuccess(action)
        }

        init {
            addon.registerActions(actions, NamedSource::class.java) { it.actorId }
            actions.registerHandler(NamedSource::class.java, Key("test", "place"), PlaceAction::class.java) { _, _ -> Result.GRANT }
            authorizeRemoval?.let { actions.validateRemoval(NamedSource::class.java, citadels, it) }
            authorizeDestruction?.let { actions.validateDamage(NamedSource::class.java, citadels, mode = DamageAction.Mode.DESTROY, allowed = it) }
        }

        fun execute(action: Action, source: NamedSource = PLACER_SOURCE) = actions.execute(NamedSource::class.java, source, action).isSuccess

        fun register(
            key: Key = DEFAULT_KIND,
            maxHealth: Double? = 100.0,
            authorizeDamage: (NamedSource, ReadableHandle) -> Boolean = { _, _ -> true },
            initializers: List<CitadelInitializer> = emptyList()
        ) {
            maxHealth?.let { addon.health.registerDefinition(key, HealthDefinition(it)) }
            val prepared = initializers + HealthInitializer(addon.healthFacade)
            addon.registerDefinition(CitadelDefinition(key, prepared))
            actions.validateDamage(NamedSource::class.java, citadels, key, allowed = authorizeDamage)
        }

        fun load() { manager.loadChunk(WORLD, 0, 0).join() }

        fun place(
            position: CitadelPosition = POSITION,
            key: Key = DEFAULT_KIND,
            source: NamedSource = PLACER_SOURCE
        ) = execute(PlaceAction(position, key), source)

        fun damage(source: NamedSource, damage: Double, position: CitadelPosition = POSITION) =
            execute(DamageAction(position, damage), source)

        fun destroy(source: NamedSource, position: CitadelPosition = POSITION) =
            execute(DamageAction(position, 0.0, DamageAction.Mode.DESTROY), source)

        fun remove(source: NamedSource, position: CitadelPosition = POSITION) =
            execute(RemoveAction(position), source)

        fun find(position: CitadelPosition = POSITION) =
            manager.findCitadel(position.world, position.x, position.y, position.z)

        fun handle(position: CitadelPosition = POSITION) = assertNotNull(find(position))
        fun health(position: CitadelPosition = POSITION) = assertNotNull(handle(position).getComponent(Health::class.java))
        fun chunk() = assertNotNull(storage.getIfChunkLoaded(WXZCord(WORLD, 0, 0)))

        fun <T : Action> reject(type: Class<T>) {
            actions.registerHandler(NamedSource::class.java, Key("test", "veto"), type) { _, _ -> Result.DENY }
        }
    }

    private class MemoryBackend : DBStorage {
        private val persisted = mutableMapOf<WXZCord, ChunkCordSnapshot>()

        override fun loadChunk(location: WXZCord): CompletableFuture<ChunkCordSnapshot?> =
            CompletableFuture.completedFuture(persisted[location])

        override fun saveChunk(snapshot: ChunkCordSnapshot): CompletableFuture<Void> {
            persisted[snapshot.location] = ChunkCordSnapshot.fromByteArray(snapshot.toByteArray())
            return CompletableFuture.completedFuture(null)
        }
    }

    private companion object {
        val WORLD: UUID = UUID(1L, 2L)
        val PLACER: UUID = UUID(3L, 4L)
        val STRANGER: UUID = UUID(5L, 6L)
        val ADMIN: UUID = UUID(7L, 8L)
        val POSITION = CitadelPosition(WORLD, 1, 64, 2)
        val SECOND_POSITION = CitadelPosition(WORLD, 3, 64, 4)
        val DEFAULT_KIND = Key("test", "basic")
        val MATURING_KIND = Key("test", "maturing")
        val PLAYER_SOURCE = Key("test", "player")
        val PLACER_SOURCE = NamedSource(PLAYER_SOURCE, PLACER)
        val STRANGER_SOURCE = NamedSource(PLAYER_SOURCE, STRANGER)
    }
}
