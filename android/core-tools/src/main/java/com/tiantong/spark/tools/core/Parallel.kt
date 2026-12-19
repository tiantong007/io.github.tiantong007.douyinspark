package com.tiantong.spark.tools.core

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal fun <T, R> parallelMap(
    items: List<T>,
    maxThreads: Int = 6,
    timeoutMs: Long = 8_000,
    block: (T) -> R,
): List<Result<R>> {
    if (items.isEmpty()) return emptyList()
    val pool = Executors.newFixedThreadPool(minOf(maxThreads, items.size))
    try {
        val futures =
            pool.invokeAll(
                items.map { item -> Callable { runCatching { block(item) } } },
                timeoutMs,
                TimeUnit.MILLISECONDS,
            )
        return futures.map { f ->
            try {
                f.get()
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    } finally {
        pool.shutdownNow()
    }
}
