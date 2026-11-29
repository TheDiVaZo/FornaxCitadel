package ru.fornax.fornaxcitadel.core.storage

import ru.fornax.fornaxcitadel.core.scheduler.ManualScheduler
import ru.fornax.fornaxcitadel.core.util.Key
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CitadelAutosaveServiceTest {
    @Test
    fun `long pass spends one batch per tick and starts one overdue pass on the next tick`() {
        val fixture = Fixture(interval = 3, budget = 4)
        repeat(4) { fixture.batch(finished = false) }
        repeat(3) { fixture.batch(finished = true) }
        fixture.service.enable()
        fixture.advance(2)
        assertTrue(fixture.calls.isEmpty())

        fixture.advance(9)
        assertEquals(listOf(3, 4, 5, 6, 7, 8, 11), fixture.calls.map { it.tick })
        assertEquals(listOf(1, 1, 1, 1, 1, 2, 3), fixture.calls.map { it.pass })
        assertTrue(fixture.calls.all { it.limit == 4 })
        assertTrue(fixture.failures.isEmpty())
    }

    @Test
    fun `a pending batch pauses submission and reports failures by chunk when the game thread resumes`() {
        val fixture = Fixture(interval = 2)
        val pending = CompletableFuture<SaveBatchResult>()
        fixture.batches.add(pending)
        fixture.batch(finished = true)
        fixture.batch(finished = true)
        fixture.service.enable()
        fixture.advance(8)
        assertEquals(listOf(2), fixture.calls.map { it.tick })

        val location = WXZCord(UUID(0, 1), 2, 3)
        val failure = IllegalStateException("PDC write failed")
        pending.complete(SaveBatchResult(false, mapOf(location to failure)))
        assertTrue(fixture.failures.isEmpty())
        fixture.advance(2)
        assertEquals(location, fixture.failures.single().first)
        assertSame(failure, fixture.failures.single().second)
        assertEquals(listOf(Call(2, 1, 2), Call(9, 1, 2), Call(10, 2, 2)), fixture.calls)
    }

    @Test
    fun `disable and re-enable wait for accepted work and ignore stale timer callbacks`() {
        val fixture = Fixture(interval = 2)
        val pending = CompletableFuture<SaveBatchResult>()
        fixture.batches.add(pending)
        fixture.batch(finished = true)
        fixture.service.enable()
        fixture.service.enable()
        val original = fixture.scheduler.tasks.single()
        fixture.advance(2)

        fixture.service.disable()
        fixture.service.disable()
        assertTrue(original.isCancelled)
        fixture.service.enable()
        fixture.advance(5)
        original.callback.run()
        assertEquals(listOf(Call(2, 1, 2)), fixture.calls)
        val failure = IllegalStateException("Interrupted write")
        pending.completeExceptionally(CompletionException(failure))

        fixture.advance(1)
        assertEquals(listOf(Call(2, 1, 2), Call(8, 2, 2)), fixture.calls)
        assertEquals(1, fixture.failures.size)
        assertEquals(null, fixture.failures.single().first)
        assertSame(failure, fixture.failures.single().second)
        original.callback.run()
        assertEquals(2, fixture.calls.size)
    }

    @Test
    fun `a rejected timer can be retried and a failed pass start waits for the next interval`() {
        val fixture = Fixture(interval = 3)
        fixture.scheduler.timerFailure = IllegalStateException("Timer unavailable")
        assertFailsWith<IllegalStateException> { fixture.service.enable() }
        fixture.scheduler.timerFailure = null
        fixture.service.enable()
        val failure = IllegalStateException("Storage unavailable")
        fixture.beginFailure = failure
        fixture.advance(3)
        assertSame(failure, fixture.failures.single().second)

        fixture.beginFailure = null
        fixture.batch(finished = true)
        fixture.advance(3)
        assertEquals(listOf(Call(6, 1, 2)), fixture.calls)
    }

    @Test
    fun `interval and budget must be positive`() {
        assertFailsWith<IllegalArgumentException> { Fixture(interval = 0) }
        assertFailsWith<IllegalArgumentException> { Fixture(budget = 0) }
    }

    private data class Call(val tick: Int, val pass: Int, val limit: Int)

    private class Fixture(interval: Long = 3, budget: Int = 2) {
        val scheduler = ManualScheduler()
        val batches = ArrayDeque<CompletableFuture<SaveBatchResult>>()
        val calls = mutableListOf<Call>()
        val failures = mutableListOf<Pair<WXZCord?, Throwable>>()
        var beginFailure: Exception? = null
        private var tick = 0
        private var passes = 0
        private val storage = object : CitadelStorage {
            override fun beginSavePass(): SavePass {
                beginFailure?.let { throw it }
                val pass = ++passes
                return SavePass { limit ->
                    calls.add(Call(tick, pass, limit))
                    batches.removeFirst()
                }
            }

            override fun getIfChunkLoaded(location: WXZCord): Nothing = error("Unexpected read")
            override fun loadChunk(location: WXZCord): Nothing = error("Unexpected load")
            override fun unloadChunk(location: WXZCord): Nothing = error("Unexpected unload")
            override fun updateOpaque(chunk: ChunkCord): Nothing = error("Unexpected update")
            override fun updateOpaque(key: Key): Nothing = error("Unexpected update")
            override fun saveAll(): Nothing = error("Unexpected full save")
            override fun closeAndSaveAll(): Nothing = error("Unexpected close")
        }
        val service = CitadelAutosaveService(storage, scheduler, interval, budget) { location, failure ->
            failures.add(location to failure)
        }

        fun batch(finished: Boolean) {
            batches.add(CompletableFuture.completedFuture(SaveBatchResult(finished)))
        }

        fun advance(ticks: Int) {
            repeat(ticks) {
                tick++
                scheduler.tick()
            }
        }
    }
}
