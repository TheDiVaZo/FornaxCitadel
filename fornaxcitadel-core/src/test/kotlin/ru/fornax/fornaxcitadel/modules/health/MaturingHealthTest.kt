package ru.fornax.fornaxcitadel.modules.health

import ru.fornax.fornaxcitadel.core.serialization.ChunkCordSnapshotMapper
import ru.fornax.fornaxcitadel.core.storage.ChunkCordSnapshot
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MaturingHealthTest {
    @Test
    fun `initialization records only placement time without publishing a partial citadel`() {
        val fixture = HealthFixture(createInitial = false)
        val clock = MutableHealthClock(1_793_204_123_456L)
        val initializer = MaturingInitializer(clock)
        val draft = fixture.draft()
        fixture.service.registerDefinition(HealthFixture.TYPE, HealthDefinition(40.0))
        HealthInitializer(fixture.health).initialize(draft)

        initializer.initialize(draft)

        val maturation = assertNotNull(draft.getComponent(Maturing::class.java))
        assertEquals(clock.timeMillis, maturation.startedAtMillis)
        assertEquals(40.0, assertNotNull(draft.getComponent(Health::class.java)).health)
        assertNull(fixture.manager.findCitadel(draft.world, draft.x, draft.y, draft.z))
        assertFalse(fixture.chunk.isDirty)

        val older = fixture.publish(draft)
        clock.timeMillis += 5_000L
        val laterDraft = fixture.draft(1)
        initializer.initialize(laterDraft)
        val newer = fixture.publish(laterDraft)

        assertSame(maturation, older.getComponent(Maturing::class.java))
        assertEquals(clock.timeMillis - 5_000L, maturation.startedAtMillis)
        assertEquals(clock.timeMillis, assertNotNull(newer.getComponent(Maturing::class.java)).startedAtMillis)
    }

    @Test
    fun `one damage destroys ten HP during the first ten seconds of a hundred second maturation`() {
        val fixture = HealthFixture(createInitial = false)
        fixture.service.registerDefinition(HealthFixture.TYPE, HealthDefinition(10.0))
        val ages = listOf(0L, 5_000L, 10_000L, 10_001L, 11_000L, 50_000L, 100_000L)
        for ((x, elapsed) in ages.withIndex()) {
            val citadel = fixture.create(x, startedAtMillis = 0L, maturationDurationMillis = 100_000L)
            fixture.clock.timeMillis = elapsed
            assertTrue(fixture.service.damage(citadel, 1.0))
            assertEquals(elapsed > 10_000L, citadel.isCurrent, "age in milliseconds: $elapsed")
            if (citadel.isCurrent) {
                assertEquals(9.0, fixture.health.currentHealth(citadel))
            }
        }
    }

    @Test
    fun `final damage from modifiers is compared against available health`() {
        val fixture = HealthFixture(createInitial = false)
        fixture.service.registerDefinition(HealthFixture.TYPE, HealthDefinition(10.0))
        val citadel = fixture.create(startedAtMillis = 0L, maturationDurationMillis = 100_000L)
        fixture.clock.timeMillis = 0L
        fixture.chunk.resetDirty()
        val shield = DamageModifier { _, _, _ -> 0.0 }
        fixture.service.registerModifier(shield)
        assertFalse(fixture.service.damage(citadel, 1.0))
        assertTrue(citadel.isCurrent)
        assertFalse(fixture.chunk.isDirty)
        assertNull(citadel.getComponent(Health::class.java))
        fixture.service.unregisterModifier(shield)

        fixture.clock.timeMillis = 50_000L
        fixture.service.registerModifier { _, _, amount -> amount / 2.0 }
        assertTrue(fixture.service.damage(citadel, 6.0))
        assertEquals(7.0, fixture.health.currentHealth(citadel))
        assertTrue(fixture.service.damage(citadel, 4.0))
        assertFalse(citadel.isCurrent)
    }

    @Test
    fun `missing maturation and zero duration both allow immediate use of all HP`() {
        val fixture = HealthFixture(createInitial = false)
        fixture.service.registerDefinition(HealthFixture.TYPE, HealthDefinition(10.0))
        val plain = fixture.create()
        val instant = fixture.create(1, startedAtMillis = fixture.clock.timeMillis, maturationDurationMillis = 0L)
        for (citadel in listOf(plain, instant)) {
            assertTrue(fixture.service.damage(citadel, 9.0))
            assertEquals(1.0, fixture.health.currentHealth(citadel))
            assertTrue(fixture.service.damage(citadel, 1.0))
            assertFalse(citadel.isCurrent)
        }
    }

    @Test
    fun `extreme timestamps clamp without overflowing elapsed time`() {
        val fixture = HealthFixture(createInitial = false, clock = MutableHealthClock(Long.MAX_VALUE))
        val past = fixture.create(startedAtMillis = Long.MIN_VALUE, maturationDurationMillis = Long.MAX_VALUE)
        val future = fixture.create(1, startedAtMillis = Long.MAX_VALUE, maturationDurationMillis = Long.MAX_VALUE)

        assertEquals(1.0, fixture.maturation.progress(past))
        fixture.clock.timeMillis = Long.MIN_VALUE
        assertEquals(0.0, fixture.maturation.progress(future))
    }

    @Test
    fun `damage at half maturity survives reload and leaves nine HP at full maturity`() {
        val fixture = HealthFixture(createInitial = false)
        fixture.service.registerDefinition(HealthFixture.TYPE, HealthDefinition(10.0))
        val startedAt = 1_793_204_123_456L
        val citadel = fixture.create(startedAtMillis = startedAt, maturationDurationMillis = 100_000L)
        fixture.clock.timeMillis = startedAt + 50_000L
        assertTrue(fixture.service.damage(citadel, 1.0))
        assertEquals(9.0, fixture.health.currentHealth(citadel))
        val mapper = ChunkCordSnapshotMapper(fixture.types)
        val bytes = mapper.snapshot(fixture.chunk).toByteArray()
        fixture.storage.chunk = null
        fixture.clock.timeMillis = startedAt + 100_000L
        fixture.storage.chunk = mapper.restore(ChunkCordSnapshot.fromByteArray(bytes))

        val restored = fixture.citadel
        assertEquals(startedAt, restored.getComponent(Maturing::class.java)?.startedAtMillis)
        assertEquals(9.0, fixture.health.currentHealth(restored))
        assertFalse(fixture.chunk.isDirty)
        assertTrue(fixture.service.damage(restored, 8.5))
        assertEquals(0.5, fixture.health.currentHealth(restored))
        assertTrue(fixture.service.damage(restored, 0.5))
        assertFalse(restored.isCurrent)
    }

    @Test
    fun `duplicate maturation initialization preserves the original component`() {
        val fixture = HealthFixture(createInitial = false)
        val draft = fixture.draft()
        val original = Maturing(42L)
        draft.addComponent(Maturing::class.java, original)

        assertFails { MaturingInitializer().initialize(draft) }
        assertSame(original, draft.getComponent(Maturing::class.java))
        assertEquals(42L, original.startedAtMillis)
        assertTrue(fixture.chunk.isEmpty)
        assertFalse(fixture.chunk.isDirty)
    }

    @Test
    fun `negative maturation duration is rejected`() {
        assertFailsWith<IllegalArgumentException> { MaturationDefinition(Duration.ofNanos(-1)) }
    }
}
