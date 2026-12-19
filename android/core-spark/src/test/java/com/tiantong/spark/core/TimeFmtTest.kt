package com.tiantong.spark.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TimeFmtTest {
    @Test
    fun `same pattern returns same formatted text`() {
        val d = Date(0)
        val expected = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(d)
        assertEquals(expected, TimeFmt.fmt("yyyy-MM-dd HH:mm:ss", d))
        assertEquals(expected, TimeFmt.fmt("yyyy-MM-dd HH:mm:ss", d))
    }

    @Test
    fun `different locale is isolated`() {
        val d = Date(0)
        val us = TimeFmt.fmt("EEEE", d, Locale.US)
        val fr = TimeFmt.fmt("EEEE", d, Locale.FRANCE)
        assertEquals(SimpleDateFormat("EEEE", Locale.US).format(d), us)
        assertEquals(SimpleDateFormat("EEEE", Locale.FRANCE).format(d), fr)
        assertTrue(us != fr)
    }
}
