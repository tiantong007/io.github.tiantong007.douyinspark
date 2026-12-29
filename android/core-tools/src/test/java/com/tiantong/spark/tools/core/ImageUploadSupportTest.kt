package com.tiantong.spark.tools.core

import java.util.concurrent.CountDownLatch
import org.junit.Assert.*
import org.junit.Test

class ImageUploadSupportTest {
    @Test fun repeatedNotificationCountsOnlyOnce() {
        val keys = arrayOfNulls<String>(2)
        val latch = CountDownLatch(2)
        ImageUploadSupport.record(keys, latch, -1, "invalid")
        ImageUploadSupport.record(keys, latch, 1, null)
        ImageUploadSupport.record(keys, latch, 1, "first")
        ImageUploadSupport.record(keys, latch, 1, "duplicate")
        assertEquals(1L, latch.count)
        assertEquals("first", keys[1])
        ImageUploadSupport.record(keys, latch, 0, "second")
        assertEquals(0L, latch.count)
        assertEquals("heic", ImageUploadSupport.formatOf("photo.HEIF"))
    }
}
