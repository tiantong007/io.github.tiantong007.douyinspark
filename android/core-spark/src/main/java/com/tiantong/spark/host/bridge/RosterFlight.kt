package com.tiantong.spark.host.bridge

import java.util.concurrent.FutureTask

internal class RosterFlight<T> {
    private data class Flight<T>(val owner: String, val task: FutureTask<T>)
    private var active: Flight<T>? = null

    fun join(owner: String, work: () -> T): T {
        while (true) {
            val current = synchronized(this) {
                active?.takeUnless { it.task.isDone } ?: Flight(owner, FutureTask<T> { work() }).also { active = it }
            }
            if (current.owner != owner) {
                runCatching { current.task.get() }
                continue
            }
            current.task.run()
            return current.task.get()
        }
    }
}
