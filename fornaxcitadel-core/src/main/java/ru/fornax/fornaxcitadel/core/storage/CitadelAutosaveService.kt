package ru.fornax.fornaxcitadel.core.storage

import ru.fornax.fornaxcitadel.core.lifecycle.LifecycleService
import ru.fornax.fornaxcitadel.core.scheduler.ScheduledTask
import ru.fornax.fornaxcitadel.core.scheduler.Scheduler
import java.util.concurrent.CompletableFuture

/** Schedules one storage-wide batch per game tick during each autosave pass. */
class CitadelAutosaveService(
    private val beginSavePass: () -> SavePass,
    private val scheduler: Scheduler,
    private val saveIntervalTicks: Long,
    private val maxChunksPerTick: Int,
    private val onFailure: (WXZCord?, Throwable) -> Unit
) : LifecycleService {
    constructor(
        storage: CitadelStorage,
        scheduler: Scheduler,
        saveIntervalTicks: Long,
        maxChunksPerTick: Int,
        onFailure: (WXZCord?, Throwable) -> Unit
    ) : this(storage::beginSavePass, scheduler, saveIntervalTicks, maxChunksPerTick, onFailure)

    private var run: Run? = null
    // An accepted write belongs to storage and may outlive disable/enable.
    private var inFlight: CompletableFuture<SaveBatchResult>? = null

    init {
        require(saveIntervalTicks > 0) { "Save interval must be positive" }
        require(maxChunksPerTick > 0) { "Save budget must be positive" }
    }

    override fun enable() {
        if (run != null) return
        val started = Run()
        started.timer = scheduler.runTaskTimer(Runnable {
            if (run === started) tick(started)
        }, saveIntervalTicks, 1)
        run = started
    }

    override fun disable() {
        val stopped = run ?: return
        run = null
        stopped.pass = null
        stopped.timer.cancel()
    }

    private fun tick(current: Run) {
        if (current.ticksUntilPass > 0) current.ticksUntilPass--
        if (!collectBatchIfDone(current) || run !== current) return

        try {
            var pass = current.pass
            if (pass == null) {
                if (current.ticksUntilPass > 0) return
                current.ticksUntilPass = saveIntervalTicks
                pass = beginSavePass()
                current.pass = pass
            }
            inFlight = pass.saveNext(maxChunksPerTick)
        } catch (failure: Exception) {
            current.pass = null
            onFailure(null, failure.unwrapCompletionException())
            return
        }
        collectBatchIfDone(current)
    }

    /** Consume completions on the game thread, including inline Paper PDC writes. */
    private fun collectBatchIfDone(current: Run): Boolean {
        val batch = inFlight ?: return true
        if (!batch.isDone) return false
        inFlight = null
        val result = try {
            batch.join()
        } catch (failure: Exception) {
            current.pass = null
            onFailure(null, failure.unwrapCompletionException())
            return true
        }
        if (result.finished) current.pass = null
        result.failures.forEach { (location, failure) -> onFailure(location, failure) }
        return true
    }

    private class Run {
        lateinit var timer: ScheduledTask
        var pass: SavePass? = null
        var ticksUntilPass = 0L
    }
}
