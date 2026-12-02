package com.tiantong.spark.app.config.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SparkKindTest {
    @Test
    fun `maps real douyin states`() {
        assertEquals(SparkKind.LIT, SparkKind.of(true, 1, "12"))
        assertEquals(SparkKind.WAITING, SparkKind.of(true, 2, "12"))
        assertEquals(SparkKind.RELIGHT, SparkKind.of(true, 3, "重燃中 1/3"))
        assertEquals(SparkKind.RELIGHT_VANISH, SparkKind.of(true, 3, "4 天后消失", "4 天后消失"))
        assertEquals(SparkKind.LIGHTABLE, SparkKind.of(false, -1, "可点亮"))
        assertEquals(SparkKind.NONE, SparkKind.of(false, -1, ""))
    }
}
