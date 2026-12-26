package com.example.core.fs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Central worker boundary for streaming and CPU-heavy archive creation. */
object ArchiveCompressionRunner {
    suspend fun <T> run(block: suspend (checkActive: () -> Unit) -> T): T =
        withContext(Dispatchers.IO) {
            val operationContext = currentCoroutineContext()
            operationContext.ensureActive()
            block { operationContext.ensureActive() }
        }
}
