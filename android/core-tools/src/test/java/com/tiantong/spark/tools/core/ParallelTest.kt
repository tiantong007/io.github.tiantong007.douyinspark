package com.tiantong.spark.tools.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParallelTest {
    @Test
    fun `parallel map keeps order and results`() {
        val out = parallelMap(listOf(1, 2, 3)) { it * 2 }
        assertEquals(listOf(2, 4, 6), out.map { it.getOrNull() })
    }

    @Test
    fun `exception becomes failed result`() {
        val out = parallelMap(listOf(1, 2)) { if (it == 2) error("boom") else it }
        assertTrue(out[0].isSuccess)
        assertTrue(out[1].isFailure)
        assertEquals(1, out[0].getOrNull())
    }

    @Test
    fun `timeout degrades to failed result`() {
        val out = parallelMap(listOf(1), timeoutMs = 100) { Thread.sleep(5_000); 1 }
        assertTrue(out[0].isFailure)
    }
}
