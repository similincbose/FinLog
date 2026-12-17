package dev.similin.finlog.data.local.database

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Where the repositories use the database, away from the thread that draws the
 * screen. One piece of work at a time, so a check and the write that follows it
 * can't be interleaved with another screen's.
 */
val databaseDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)

internal suspend fun <T> CoroutineDispatcher.read(block: () -> T): T = withContext(this) { block() }

/** Like [read], but finishes even when the screen that asked for it is closed. */
internal suspend fun <T> CoroutineDispatcher.write(block: () -> T): T = withContext(this + NonCancellable) { block() }
