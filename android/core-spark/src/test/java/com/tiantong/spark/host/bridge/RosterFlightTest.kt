package com.tiantong.spark.host.bridge

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class RosterFlightTest {
    @Test
    fun matchingCountsDoNotHideDifferentIdsOrDifferentSparkStates() {
        fun sample(ids: List<String>, states: List<Int>, total: Int = ids.size): Map<String, String>? {
            val rows = JSONArray()
            ids.forEachIndexed { index, id ->
                rows.put(JSONObject().put("conversationId", id).put("spark", JSONObject().put("state", states[index])))
            }
            return Fetched(rows, "", total).sample()
        }
        val first = sample(listOf("a", "b"), listOf(1, 2))
        assertEquals(first, sample(listOf("b", "a"), listOf(2, 1)))
        assertNotEquals(first, sample(listOf("a", "b"), listOf(2, 1)))
        assertNotEquals(first, sample(listOf("a", "c"), listOf(1, 2)))
        assertNull(sample(listOf("a", "a"), listOf(1, 2)))
        assertNull(sample(listOf("a", "b"), listOf(1, 2), 3))
        assertNull(sample(emptyList(), emptyList()))
    }

    @Test
    fun overlappingRequestsShareOneRunAndDifferentAccountsDoNotShare() {
        val flight = RosterFlight<Int>()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = FutureTask<Int> {
            flight.join("a") {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                11
            }
        }
        val second = FutureTask<Int> { flight.join("a") { 22 } }
        val third = FutureTask<Int> { flight.join("b") { 33 } }
        Thread(first).start()
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            val threads = listOf(Thread(second), Thread(third))
            threads.forEach { it.start() }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (threads.any { it.state != Thread.State.WAITING } && System.nanoTime() < deadline) Thread.sleep(5)
            assertTrue(threads.all { it.state == Thread.State.WAITING })
        } finally {
            release.countDown()
        }
        assertEquals(11, first.get(3, TimeUnit.SECONDS))
        assertEquals(11, second.get(3, TimeUnit.SECONDS))
        assertEquals(33, third.get(3, TimeUnit.SECONDS))
        assertEquals(44, flight.join("a") { 44 })
    }

    @Test
    fun ordinaryChurnDoesNotBlockStableTargetsWhileChangesAndDuplicatesDo() {
        fun read(vararg entries: Pair<String, Int>): Fetched {
            val rows = JSONArray()
            for ((id, state) in entries) rows.put(JSONObject().put("conversationId", id).apply {
                if (state != 0) put("spark", JSONObject().put("state", state))
            })
            return Fetched(rows, "", entries.size + 1, owner = "a")
        }
        val samples = StableRows()
        fun frame(i: Int) = read("keep" to 2, "unknown" to 0, "flip" to i, "new$i" to -1, "dup" to 1)
        samples.observe(frame(1))
        samples.observe(frame(2))
        assertTrue(samples.verified(frame(2)).isEmpty())
        samples.observe(frame(2))
        val full = read("keep" to 2, "unknown" to 0, "flip" to 2, "dup" to 1, "dup" to 1)
        val ids = samples.verified(full)
        assertEquals(setOf("keep"), ids)
        val partial = full.copy(stableIds = ids, sampledAt = 1L, sampledDay = "day")
        assertTrue(partial.reusable("a", "day", 10L))
        assertTrue(!partial.reusable("b", "day", 10L))
        assertTrue(!partial.verified("unknown") && !partial.verified("flip"))
    }
}
