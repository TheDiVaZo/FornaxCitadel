package ru.fornax.fornaxcitadel.core.storage

import java.util.concurrent.CompletableFuture

/** A finite pass over the storage's queue of chunks awaiting a save. */
fun interface SavePass {
    /**
     * Processes at most [maxChunks] candidates up to this pass's boundary. A skipped or failed
     * candidate also consumes one unit of budget. [maxChunks] must be positive.
     * Wait for this batch to complete before requesting another batch from this storage.
     */
    fun saveNext(maxChunks: Int): CompletableFuture<SaveBatchResult>
}

/**
 * [finished] means the pass has exhausted its candidates and this batch's operations have completed.
 * [failures] identifies individual saves to retry in a later pass.
 */
data class SaveBatchResult(val finished: Boolean, val failures: Map<WXZCord, Throwable> = emptyMap())
