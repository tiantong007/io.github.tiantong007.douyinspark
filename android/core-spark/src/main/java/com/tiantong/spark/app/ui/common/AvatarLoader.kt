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
    private const val MAX_EDGE = 256
    private const val WORKERS = 3

    private val memo = LruCache<String, Bitmap>(96)
    private val pool = Executors.newFixedThreadPool(WORKERS)
    private val main = Handler(Looper.getMainLooper())

    private val COLORS = intArrayOf(
        0xFF3B7CFF.toInt(),
        0xFF12B886.toInt(),
        0xFFE8590C.toInt(),
        0xFF9C36B5.toInt(),
        0xFF1098AD.toInt(),
    )

    fun load(context: Context, view: ImageView, key: String, name: String, sizeDp: Int = 42) {
        roundClip(view)
        val px = (sizeDp * context.resources.displayMetrics.density).toInt()
        view.tag = key

        memo.get(slot(key, px))?.let { hit ->
            view.setImageBitmap(hit)
            return
        }

        view.setImageBitmap(placeholder(name, px))
        if (key.isBlank()) return

        pool.execute {
            val file = File(avatarDir(context), fileName(key))
            val bitmap = if (file.isFile) decode(file) else null
            if (bitmap == null) return@execute
            memo.put(slot(key, px), bitmap)
            main.post { if (view.tag == key) view.setImageBitmap(bitmap) }
        }
    }

    private fun roundClip(view: ImageView) {
        if (view.clipToOutline) return
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(target: View, outline: Outline) {
                outline.setOval(0, 0, target.width, target.height)
            }
        }
        view.clipToOutline = true
    }

    private fun placeholder(name: String, px: Int): Bitmap {
        val memoKey = "letter:$name:$px"
        memo.get(memoKey)?.let { return it }

        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val radius = px / 2f

        canvas.drawCircle(
            radius, radius, radius,
            Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = colorOf(name) },
        )

        val pen = Paint(Paint.ANTI_ALIAS_FLAG).also {
            it.color = Color.WHITE
            it.textSize = px * 0.45f
            it.textAlign = Paint.Align.CENTER
        }
        val glyph = name.trim().take(1).ifEmpty { "?" }
        val baseline = radius - (pen.descent() + pen.ascent()) / 2f
        canvas.drawText(glyph, radius, baseline, pen)

        memo.put(memoKey, bitmap)
        return bitmap
    }

    private fun colorOf(name: String): Int {
        var acc = 0
        for (ch in name) acc = acc * 31 + ch.code
        return COLORS[Math.abs(acc % COLORS.size)]
    }

    private fun decode(file: File): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > MAX_EDGE || bounds.outHeight / sample > MAX_EDGE) sample *= 2
        BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (t: Throwable) {
        null
    }

    private fun avatarDir(context: Context): File = File(context.cacheDir, "avatars")

    private fun fileName(key: String): String {
        val md5 = MessageDigest.getInstance("MD5").digest(key.toByteArray(Charsets.UTF_8))
        return md5.joinToString(separator = "") { b -> "%02x".format(b) } + ".png"
    }

    private fun slot(key: String, px: Int): String = "$key:$px"
}
