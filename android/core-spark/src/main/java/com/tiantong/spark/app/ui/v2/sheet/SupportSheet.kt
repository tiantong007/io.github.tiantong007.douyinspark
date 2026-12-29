package com.tiantong.spark.app.ui.v2.sheet

import android.app.Activity
import android.app.Dialog
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.Window
import android.widget.ImageView
import com.tiantong.spark.R
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.theme.Tokens
import kotlin.concurrent.thread

internal object SupportSheet {
    const val SAVE_DOCUMENT = 7103

    fun show(activity: Activity) = with(activity) {
        val sheet = Sheet.open(this, "支持作者", "谢谢你喜欢这个项目。赞赏完全自愿，不影响任何功能。", editor = true) { body ->
            body.gravity = Gravity.CENTER_HORIZONTAL
            body.addView(row().apply {
                gravity = Gravity.CENTER
                addView(lineIcon(R.drawable.line_heart, Tokens.ACCENT), lp(18, 18, right = 6))
                addView(text("微信赞赏码", 15f, Tokens.BANNER_INK, true))
            })
            body.addView(ImageView(this).apply {
                setImageResource(R.drawable.support_code)
                scaleType = ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
                maxWidth = dp(214)
                maxHeight = dp(214)
                background = shape(android.graphics.Color.WHITE, Tokens.R_LG)
                clipToOutline = true
                contentDescription = "放大微信赞赏码"
                setOnClickListener { enlarge(activity) }
            }, lp(WRAP, WRAP, top = 10))
            body.addView(text("点图片放大", 12f, Tokens.ACCENT_INK), lp(top = 6))
            body.addView(text("保存后，打开微信「扫一扫」，从相册选择这张图。", 13f, Tokens.INK_DIM).apply {
                gravity = Gravity.CENTER
            }, lp(MATCH, WRAP, top = 14))
        }
        val modern = Build.VERSION.SDK_INT >= 29
        lateinit var button: android.widget.TextView
        button = sheet.footerButton(if (modern) "保存到相册" else "选择保存位置") {
            if (modern) {
                button.isEnabled = false
                save(activity) { button.isEnabled = true }
            } else runCatching {
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/png"
                    putExtra(Intent.EXTRA_TITLE, "spark_support.png")
                }, SAVE_DOCUMENT)
            }.onFailure { tip("无法打开系统文件选择器") }
        }
    }

    private fun enlarge(activity: Activity) {
        val dialog = Dialog(activity, android.R.style.Theme_Material_NoActionBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(ImageView(activity).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(R.drawable.support_code)
            contentDescription = "微信赞赏码大图，点击返回"
            setOnClickListener { dialog.dismiss() }
        })
        dialog.show()
    }

    fun save(activity: Activity, document: Uri? = null, done: () -> Unit = {}) {
        thread(name = "spark-save-support") {
            val resolver = activity.contentResolver
            val result = runCatching {
                val target = document ?: run {
                    check(Build.VERSION.SDK_INT >= 29)
                    checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "spark_support.png")
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Spark")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }))
                }
                try {
                    activity.resources.openRawResource(R.drawable.support_code).use { source ->
                        checkNotNull(resolver.openOutputStream(target)).use { source.copyTo(it) }
                    }
                    if (document == null && Build.VERSION.SDK_INT >= 29) {
                        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                        check(resolver.update(target, values, null, null) == 1)
                    }
                } catch (error: Exception) {
                    if (document == null) runCatching { resolver.delete(target, null, null) }
                    throw error
                }
            }
            activity.runOnUiThread {
                done()
                if (!activity.isDestroyed) activity.tip(when {
                    result.isFailure -> "图片保存失败，请检查存储空间后重试"
                    document == null -> "已保存到相册 · Spark"
                    else -> "图片已保存"
                })
            }
        }
    }
}
