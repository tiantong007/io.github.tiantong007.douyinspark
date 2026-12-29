package com.tiantong.spark.tools.core

import android.graphics.BitmapFactory
import java.util.concurrent.CountDownLatch

internal object ImageUploadSupport {
    fun record(keys: Array<String?>, latch: CountDownLatch, index: Int, key: String?) {
        if (index !in keys.indices || key == null) return
        synchronized(keys) {
            if (keys[index] == null) {
                keys[index] = key
                latch.countDown()
            }
        }
    }

    fun imageSize(path: String): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, options)
        return options.outWidth to options.outHeight
    }

    fun formatOf(path: String): String =
        when (path.substringAfterLast('.', "").lowercase()) {
            "png" -> "png"
            "gif" -> "gif"
            "webp" -> "webp"
            "heic", "heif" -> "heic"
            else -> "jpeg"
        }

    fun drain(latch: CountDownLatch) {
        while (latch.count > 0) latch.countDown()
    }
}
