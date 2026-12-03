package com.tiantong.spark.tools.features.publish.bridge

import android.media.MediaMetadataRetriever
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import com.tiantong.spark.tools.features.publish.model.PublishMention
import com.tiantong.spark.tools.features.publish.resolver.PublishResolver
import org.json.JSONArray
import org.json.JSONObject
import java.util.LinkedHashMap
import java.util.UUID

object PublishNoteBridge {

    private const val MAX_FILES = 9

    private const val CLIP_TYPE_IMAGE = 2

    private const val CLIP_TYPE_VIDEO = 4

    private const val SLIDE_SECONDS = 2.0

    fun publishJson(
        imagePaths: List<String>,
        text: String,
        title: String,
        mentions: List<PublishMention>,
        musicId: String?,
        isStory: Boolean,
    ): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")
        if (imagePaths.isEmpty()) return errorJson("缺少 imagePaths（本地图片或视频路径）")
        if (imagePaths.size > MAX_FILES) return errorJson("最多 $MAX_FILES 个文件")
        val caller = PublishResolver.resolvePublishCaller() ?: return errorJson("发布接口未定位")

        val videoFiles = imagePaths.filter { PublishUploader.isVideoFile(it) }
        val imageFiles = imagePaths - videoFiles.toSet()
        if (videoFiles.isNotEmpty() && imageFiles.isNotEmpty()) {
            return errorJson("图片与视频文件不能混传：视频走动图形态，请整批传图片或整批传视频")
        }

        val fields = PublishDefaults.note()
        runCatching {
            if (videoFiles.isNotEmpty()) {
                buildVideoNote(fields, videoFiles, text, title, mentions, musicId, isStory)
            } else {
                buildImageNote(fields, imageFiles, text, title, mentions, musicId, isStory)
            }
        }.getOrElse { return errorJson(it.message ?: "素材处理失败") }

        return runCatching { PublishReplayBridge.sendJson(caller, fields) }
            .getOrElse { errorJson("发布失败: ${it.cause ?: it}") }
    }

    private fun buildImageNote(
        fields: LinkedHashMap<String, String>,
        imagePaths: List<String>,
        text: String,
        title: String,
        mentions: List<PublishMention>,
        musicId: String?,
        isStory: Boolean,
    ) {
        val images =
            runCatching { PublishUploader.uploadImages(imagePaths) }
                .getOrElse { throw IllegalStateException("图片上传失败: ${it.cause ?: it}", it) }
        fields["images"] = buildImages(images)
        fields["clip_data"] = buildImageClipData(images)
        applyCommon(fields, text, title, mentions, musicId, isStory)
    }

    private fun buildVideoNote(
        fields: LinkedHashMap<String, String>,
        videoPaths: List<String>,
        text: String,
        title: String,
        mentions: List<PublishMention>,
        musicId: String?,
        isStory: Boolean,
    ) {
        val clips = JSONArray()
        val importInfo = JSONArray()
        for (path in videoPaths) {
            val video =
                runCatching { PublishUploader.uploadVideo(path) }
                    .getOrElse { throw IllegalStateException("视频上传失败: ${it.cause ?: it}", it) }
            val durationMs = videoDurationMs(path)
            clips.put(
                JSONObject()
                    .put("clip_type", CLIP_TYPE_VIDEO)
                    .put("cover_tsp", 0)
                    .put("width", video.width)
                    .put("height", video.height)
                    .put("cover_uri", video.coverUri)
                    .put("video_id", video.videoId),
            )
            importInfo.put(
                JSONObject()
                    .put("h", video.height)
                    .put("w", video.width)
                    .put("b", 0)
                    .put("e", durationMs),
            )
        }
        fields["video_id"] = runCatching { clips.getJSONObject(0).getString("video_id") }.getOrDefault("")
        fields["video_cover_uri"] = runCatching { clips.getJSONObject(0).optString("cover_uri") }.getOrDefault("")
        fields["clip_data"] = JSONObject().put("clips", clips).toString()
        fields["import_video_info"] = importInfo.toString()

        fields.remove("aweme_type")
        applyCommon(fields, text, title, mentions, musicId, isStory)
    }

    private fun applyCommon(
        fields: LinkedHashMap<String, String>,
        text: String,
        title: String,
        mentions: List<PublishMention>,
        musicId: String?,
        isStory: Boolean,
    ) {
        fields["creation_id"] = UUID.randomUUID().toString()
        fields["publish_trace_id"] = UUID.randomUUID().toString()
        PublishFieldKit.applyStory(fields, isStory)
        PublishFieldKit.applyText(fields, text, title, mentions)
        PublishFieldKit.applyMusic(fields, musicId)
    }

    private fun buildImages(images: List<UploadedMedia>): String {
        val array = JSONArray()
        for (image in images) {
            array.put(
                JSONObject()
                    .put("uri", image.uri)
                    .put("width", image.width)
                    .put("height", image.height)
                    .put("is_aigc_media", false)
                    .put("is_new_text_mode", 0)
                    .put("read_text", false),
            )
        }
        return array.toString()
    }

    private fun buildImageClipData(images: List<UploadedMedia>): String {
        val clips = JSONArray()
        for ((position, image) in images.withIndex()) {
            clips.put(
                JSONObject()
                    .put("clip_type", CLIP_TYPE_IMAGE)
                    .put("uri", image.uri)
                    .put("width", image.width)
                    .put("height", image.height)
                    .put("is_cover", position == 0)
                    .put("is_aigc_media", false)
                    .put("is_new_text_mode", 0)
                    .put("read_text", false),
            )
        }
        return JSONObject()
            .put("clips", clips)
            .put(
                "slides_duration",
                JSONObject()
                    .put("auto_slide_duration", SLIDE_SECONDS)
                    .put("total_duration", SLIDE_SECONDS * images.size),
            ).toString()
    }

    private fun videoDurationMs(path: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (t: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
