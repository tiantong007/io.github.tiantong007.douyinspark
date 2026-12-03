package com.tiantong.spark.app.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

object AvatarLoader {
    private val memory = LruCache<String, Bitmap>(96)
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    private const val MAX_EDGE = 256

    fun load(
        context: Context,
        view: ImageView,
        key: String,
        name: String,
        sizeDp: Int = 42,
    ) {
        clipToCircle(view)
        val size = (sizeDp * context.resources.displayMetrics.density).toInt()
        view.tag = key
        val placeholder = placeholder(name, size)
        memory.get(memoryKey(key, size))?.let {
            view.setImageBitmap(it)
            return
        }
        view.setImageBitmap(placeholder)
        if (key.isBlank()) return

        pool.execute {
            val cache = File(avatarDir(context), fileName(key))
            val bitmap = if (cache.isFile) decode(cache) else null
            if (bitmap == null) return@execute
            memory.put(memoryKey(key, size), bitmap)
            main.post {
                if (view.tag == key) view.setImageBitmap(bitmap)
            }
        }
    }

    private fun clipToCircle(view: ImageView) {
        if (view.clipToOutline) return
        view.outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(
                    target: View,
                    outline: Outline,
                ) {
                    outline.setOval(0, 0, target.width, target.height)
                }
            }
        view.clipToOutline = true
    }

    private fun placeholder(
        name: String,
        size: Int,
    ): Bitmap {
        val key = "placeholder:${name}:$size"
        memory.get(key)?.let { return it }
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorOf(name) }
        val radius = size / 2f
        canvas.drawCircle(radius, radius, radius, fill)
        val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.45f
            textAlign = Paint.Align.CENTER
        }
        val text = name.trim().take(1).ifEmpty { "?" }
        val offset = (letter.descent() + letter.ascent()) / 2f
        canvas.drawText(text, radius, radius - offset, letter)
        memory.put(key, bitmap)
        return bitmap
    }

    private fun colorOf(name: String): Int {
        val palette =
            intArrayOf(0xFF3B7CFF.toInt(), 0xFF12B886.toInt(), 0xFFE8590C.toInt(), 0xFF9C36B5.toInt(), 0xFF1098AD.toInt())
        val hash = name.fold(0) { acc, c -> acc * 31 + c.code }
        return palette[Math.abs(hash % palette.size)]
    }

    private fun decode(file: File): Bitmap? =
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val options =
                BitmapFactory.Options().apply {
                    inSampleSize =
                        generateSequence(1) { it * 2 }
                            .takeWhile { bounds.outWidth / it > MAX_EDGE || bounds.outHeight / it > MAX_EDGE }
                            .lastOrNull() ?: 1
                }
            BitmapFactory.decodeFile(file.absolutePath, options)
        }.getOrNull()

    private fun avatarDir(context: Context): File = File(context.cacheDir, "avatars")

    private fun fileName(key: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(key.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) } + ".png"
    }

    private fun memoryKey(
        key: String,
        size: Int,
    ): String = "$key:$size"
}
