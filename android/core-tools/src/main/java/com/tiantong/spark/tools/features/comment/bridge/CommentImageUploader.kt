package com.tiantong.spark.tools.features.comment.bridge

import android.graphics.BitmapFactory
import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolModLog
import com.tiantong.spark.tools.core.ToolReflect
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class UploadedImage(
    val uri: String,
    val width: Int,
    val height: Int,
    val format: String,
)

object CommentImageUploader {

    private const val UPLOAD_AUTH_KEY = "comment_image_upload_auth_config"

    private const val IMAGE_LISTENER = "com.ss.bduploader.BDImageXUploaderListener"
    private const val VIDEO_LISTENER = "com.ss.bduploader.BDVideoUploaderListener"
    private const val IMAGE_OBJECT_KEY = "mImageTosKey"
    private const val IMAGE_FILE_INDEX = "mFileIndex"

    private const val NOTIFY_FILE_FINISHED = 6

    private const val NOTIFY_ALL_FINISHED = 0

    private const val NOTIFY_FAILED = 7

    const val MAX_IMAGES = 9

    private const val TIMEOUT_MS = 180_000L

    fun upload(paths: List<String>): List<UploadedImage> {
        require(paths.isNotEmpty()) { "图片路径为空" }
        require(paths.size <= MAX_IMAGES) { "最多 $MAX_IMAGES 张图片" }

        val method = resolveUploadMethod() ?: throw IllegalStateException("图片上传入口未定位")
        val keys = arrayOfNulls<String>(paths.size)
        val latch = CountDownLatch(paths.size)
        val failed = AtomicBoolean(false)

        val listenerClass = ToolHostRuntime.hostClass(IMAGE_LISTENER)
        val listener =
            Proxy.newProxyInstance(listenerClass.classLoader, arrayOf(listenerClass)) { _, m, args ->
                when (m.name) {
                    "onNotify" -> {
                        when ((args[0] as Number).toInt()) {
                            NOTIFY_FILE_FINISHED -> {
                                val info = args[2]
                                val index = (ToolReflect.field(info!!, IMAGE_FILE_INDEX) as? Number)?.toInt() ?: -1
                                val key = ToolReflect.field(info, IMAGE_OBJECT_KEY) as? String
                                if (index in keys.indices && key != null && keys[index] == null) {
                                    keys[index] = key
                                    latch.countDown()
                                }
                            }

                            NOTIFY_ALL_FINISHED -> {
                                drain(latch)
                            }

                            NOTIFY_FAILED -> {
                                failed.set(true)
                                drain(latch)
                            }
                        }
                        null
                    }

                    "imageXUploadCheckNetState" -> {
                        1
                    }

                    "toString" -> {
                        "DouMcpCommentImageUploadListener"
                    }

                    else -> {
                        null
                    }
                }
            }

        runCatching { method.invoke(null, null, paths, listener, false, ArrayList<Any>(), null) }
            .getOrElse {
                ToolModLog.e("评论图片上传：调用失败", it.cause ?: it)
                throw IllegalStateException("图片上传调用失败: ${it.cause ?: it}")
            }

        if (!latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) throw IllegalStateException("图片上传超时")
        if (failed.get()) throw IllegalStateException("图片上传失败")

        return paths.mapIndexed { index, path ->
            val uri = keys[index] ?: throw IllegalStateException("第 ${index + 1} 张图片上传失败")
            val size = imageSize(path)
            UploadedImage(uri, size.first, size.second, formatOf(path))
        }
    }

    private fun resolveUploadMethod(): Method? =
        DexKitSupport.resolveCached("comment_image_upload") { dexKit ->
            dexKit
                .findClass {
                    matcher { usingStrings(listOf(UPLOAD_AUTH_KEY), StringMatchType.Equals) }
                }.findMethod {
                    matcher {
                        paramTypes(
                            null,
                            "java.util.List",
                            IMAGE_LISTENER,
                            "boolean",
                            "java.util.List",
                            VIDEO_LISTENER,
                        )
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }

    private fun imageSize(path: String): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, options)
        return options.outWidth to options.outHeight
    }

    private fun formatOf(path: String): String =
        when (path.substringAfterLast('.', "").lowercase()) {
            "png" -> "png"
            "gif" -> "gif"
            "webp" -> "webp"
            "heic", "heif" -> "heic"
            else -> "jpeg"
        }

    private fun drain(latch: CountDownLatch) {
        while (latch.count > 0) latch.countDown()
    }
}
