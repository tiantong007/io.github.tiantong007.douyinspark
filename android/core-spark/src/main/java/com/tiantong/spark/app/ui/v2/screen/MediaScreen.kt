package com.tiantong.spark.app.ui.v2.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.tiantong.spark.app.media.MediaRecord
import com.tiantong.spark.app.media.MediaRecordStore
import android.widget.ImageView
import com.tiantong.spark.R
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import com.tiantong.spark.core.TimeFmt
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Date
import java.util.Locale

class MediaScreen(private val shell: Shell) : PageView {
    private val ctx = shell.context
    private var rootView: LinearLayout? = null
    private var selectedId: String? = null
    private var loading = false

    override fun root(): View = rootView ?: ctx.column().also { rootView = it }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val records = MediaRecordStore.load(ctx)
        val latest = records.firstOrNull()
        val current = records.firstOrNull { it.id == selectedId } ?: latest
        selectedId = current?.id

        val payload = runCatching { JSONObject(current?.payload ?: "{}") }.getOrNull() ?: JSONObject()
        renderHeader(root, current, records.size, payload)

        if (latest == null) {
            root.addView(ctx.emptyState(R.drawable.line_video, "还没有采集到作品", "打开作品后，返回这里点「采当前作品」。"))
            return
        }

        val cur = current ?: latest
        renderWork(root, cur, payload)
        renderLinks(root, payload)
        renderRecords(root, records)
    }

    private fun renderHeader(root: LinearLayout, current: MediaRecord?, count: Int, payload: JSONObject) {
        val pictures = payload.optJSONArray("images")?.length() ?: 0
        val videos = payload.optJSONObject("video")?.optJSONArray("playUrls")?.length() ?: 0
        val duration = payload.optLong("duration")
        val summary = if (current == null) "暂无作品" else buildList {
            add(if (pictures > 0) "图文" else "视频")
            if (duration > 0) add(formatDurationMs(duration))
            add("$pictures 张图")
        }.joinToString(" · ")
        val status = when {
            loading -> "读取中…"
            current != null -> "已采集"
            else -> "未采集"
        }
        root.addView(Hero(
            ctx, R.drawable.art_media, "作品资源", summary, status, !loading && current != null,
            HeroMetric("记录", count), HeroMetric("视频直链", videos), HeroMetric("图片", pictures),
        ))
        root.addView(ctx.row().apply {
            val caption = current?.let { "采集于 ${shortTime(it.capturedAt)}" } ?: "请先在抖音打开作品"
            addView(ctx.text(caption, 12f, Tokens.INK_DIM), ctx.lp(0, WRAP, 1f, right = 8))
            addView(ctx.tbtn(R.drawable.line_scan, "采当前作品", primary = true) { requestCapture() }.apply {
                isEnabled = !loading
                alpha = if (loading) 0.55f else 1f
            }, ctx.lp(WRAP, WRAP))
        }, ctx.lp(MATCH, WRAP, top = 13, bottom = 13))
    }

    private fun renderWork(root: LinearLayout, r: MediaRecord, payload: JSONObject) {
        val author = payload.optJSONObject("author")?.optString("nickname").orEmpty().ifBlank { r.authorName }
        val createTime = payload.optLong("createTime")
        val duration = payload.optLong("duration")
        val shareUrl = payload.optString("shareUrl")
        val meta = buildList {
            if (author.isNotBlank()) add("@$author")
            if (createTime > 0) add(TimeFmt.fmt("yyyy-MM-dd HH:mm", Date(createTime * 1000L), Locale.US))
        }
        root.addView(ctx.panel(14).apply {
            addView(ctx.row().apply {
                val side = if (resources.configuration.screenWidthDp < 356) 70 else 84
                addView(poster(if (duration > 0) formatDurationMs(duration) else ""), ctx.lp(side, side * 128 / 100))
                addView(ctx.column().apply {
                    addView(ctx.text(r.desc.ifBlank { "（无标题）" }, 15f, Tokens.INK, true).apply {
                        maxLines = 3
                        ellipsize = TextUtils.TruncateAt.END
                        setLineSpacing(ctx.dpF(2f), 1f)
                    })
                    if (meta.isNotEmpty()) addView(ctx.text(meta.joinToString(" · "), 12f, Tokens.INK_DIM),
                        ctx.lp(MATCH, WRAP, top = 3))
                    statsRow(payload)?.let { addView(it, ctx.lp(MATCH, WRAP, top = 8)) }
                }, ctx.lp(0, WRAP, 1f, left = 13))
            })
            if (shareUrl.isNotBlank() || r.desc.isNotBlank()) addView(ctx.row().apply {
                if (shareUrl.isNotBlank()) addView(copyButton("复制分享链接", shareUrl), ctx.lp(0, WRAP, 1f))
                if (r.desc.isNotBlank()) addView(copyButton("复制文案", r.desc),
                    ctx.lp(0, WRAP, 1f, left = if (shareUrl.isNotBlank()) 8 else 0))
            }, ctx.lp(MATCH, WRAP, top = 13))
        })
    }

    private fun copyButton(label: String, value: String) =
        ctx.tbtn(Tokens.Icon.COPY, label, small = true) { copy(value, "已$label") }

    private fun statsRow(payload: JSONObject): View? {
        val st = payload.optJSONObject("statistics") ?: return null
        val items = ArrayList<String>()
        if (st.has("diggCount")) items.add("赞 " + fmtCount(st.optLong("diggCount", 0L)))
        if (st.has("commentCount")) items.add("评 " + fmtCount(st.optLong("commentCount", 0L)))
        if (st.has("shareCount")) items.add("转 " + fmtCount(st.optLong("shareCount", 0L)))
        if (items.isEmpty()) return null
        return ctx.text(items.joinToString("   "), 11.5f, Tokens.CONTROL_INK)
    }

    private fun renderRecords(root: LinearLayout, records: List<MediaRecord>) {
        root.addView(ctx.sectionHeader("采集记录", records.size.toString()))
        root.addView(ctx.panel().apply {
            records.forEachIndexed { index, record ->
                if (index > 0) addView(ctx.divider())
                val payload = runCatching { JSONObject(record.payload) }.getOrNull()
                val type = if ((payload?.optJSONArray("images")?.length() ?: 0) > 0) "图文" else "视频"
                addView(ctx.row().apply {
                    setPadding(0, ctx.dp(13), 0, ctx.dp(13))
                    isSelected = record.id == selectedId
                    addView(ctx.tileIcon(R.drawable.line_history, 1), ctx.lp(34, 34, right = 10))
                    addView(ctx.detailText(record.desc.ifBlank { record.aid }, "${shortTime(record.capturedAt)} · $type", true),
                        ctx.lp(0, WRAP, 1f, right = 8))
                    if (isSelected) addView(ctx.badge("当前", Tokens.ACCENT_INK, Tokens.ACCENT_SOFT))
                    else addView(ctx.lineIcon(Tokens.Icon.CHEVRON, Tokens.INK_DIM), ctx.lp(16, 16))
                    setOnClickListener {
                        selectedId = record.id
                        refresh()
                        root.scrollPageTo()
                    }
                })
            }
            addView(ctx.divider())
            addView(ctx.row().apply {
                addView(ctx.textAction("删除当前记录", Tokens.DANGER) { confirmDelete() })
                addView(ctx.textAction("清空全部", Tokens.DANGER) { confirmClear() })
            })
        })
    }

    private fun renderLinks(root: LinearLayout, payload: JSONObject) {
        val shareUrl = payload.optString("shareUrl")
        if (shareUrl.isNotBlank()) {
            root.addView(ctx.sectionLabel("分享链接"))
            root.addView(ctx.panel().apply {
                addView(iconRow(ctx.tileIcon(Tokens.Icon.LINK, 2), "作品分享页", shareUrl, shareUrl, "已复制分享链接"))
            })
        }
        val playUrls = payload.optJSONObject("video")?.optJSONArray("playUrls")
        if (playUrls != null && playUrls.length() > 0) {
            root.addView(ctx.sectionHeader("视频直链", action = ctx.text("链接会过期", 12f, Tokens.INK_DIM)))
            root.addView(ctx.panel().apply {
                for (i in 0 until playUrls.length()) {
                    val url = playUrls.optString(i)
                    if (url.isBlank()) continue
                    if (childCount > 0) addView(ctx.divider())
                    addView(iconRow(ctx.tileIcon(R.drawable.line_video), "视频 ${i + 1} · MP4",
                        hostOf(url), url, "已复制视频直链"))
                }
            })
        }
        val images = payload.optJSONArray("images")
        if (images != null && images.length() > 0) {
            root.addView(ctx.sectionLabel("图片"))
            root.addView(ctx.panel(12).apply {
                addView(ctx.hscroll().apply {
                    addView(ctx.row().apply {
                        for (i in 0 until images.length()) {
                            val url = images.optString(i)
                            if (url.isBlank()) continue
                            addView(poster("图 ${i + 1}", i).apply {
                                contentDescription = "复制第 ${i + 1} 张图片链接"
                                setOnClickListener { copy(url, "已复制图片链接") }
                            }, ctx.lp(84, 108, right = 8))
                        }
                    })
                })
                addView(ctx.row().apply {
                    addView(ctx.lineIcon(R.drawable.line_picture, Tokens.INK_DIM), ctx.lp(15, 15, right = 5))
                    addView(ctx.text("点图片复制链接", 12f, Tokens.INK_DIM), ctx.lp(0, WRAP, 1f))
                    val first = images.optString(0)
                    if (first.isNotBlank()) addView(copyButton("复制首图", first), ctx.lp(WRAP, WRAP))
                }, ctx.lp(MATCH, WRAP, top = 10))
            })
        }
        payload.optJSONObject("music")?.let { music ->
            val title = music.optString("title").ifBlank { "原声" }
            val url = music.optString("playUrl")
            val duration = music.optLong("duration")
            val sub = buildList {
                if (duration > 0) add(formatDurationMs(duration))
                music.optString("musicId").takeIf { it.isNotBlank() }?.let { add(it) }
            }.joinToString(" · ").ifBlank { hostOf(url) }
            root.addView(ctx.sectionLabel("音频"))
            root.addView(ctx.panel().apply {
                addView(iconRow(ctx.tileIcon(R.drawable.line_music, 3), title, sub, url, "已复制音频链接"))
            })
        }
        if ((playUrls?.length() ?: 0) > 0) root.addView(
            ctx.text("视频直链会过期，建议优先复制分享链接。", 12f, Tokens.INK_DIM),
            ctx.lp(MATCH, WRAP, left = 3, top = 9),
        )
        val tags = tagList(payload.optJSONArray("textExtra"))
        if (tags.isNotEmpty()) {
            root.addView(ctx.sectionLabel("话题与提及"))
            root.addView(ctx.hscroll().apply {
                addView(ctx.row().apply {
                    tags.forEach { label ->
                        addView(ctx.text(label, 12f, 0xFF386288.toInt()).apply {
                            setPadding(ctx.dp(9), ctx.dp(6), ctx.dp(9), ctx.dp(6))
                            background = ctx.shape(0xFFE9F0F8.toInt(), 9)
                        }, ctx.lp(WRAP, WRAP, right = 8))
                    }
                })
            })
        }
    }

    private fun tagList(textExtra: JSONArray?): List<String> {
        if (textExtra == null) return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until textExtra.length()) {
            val item = textExtra.optJSONObject(i) ?: continue
            val tag = item.optString("hashtag")
            if (tag.isNotBlank()) {
                out.add("#$tag")
                continue
            }
            val uid = item.optString("userId")
            if (uid.isNotBlank()) out.add("@$uid")
        }
        return out
    }

    private fun iconRow(
        leading: View,
        title: String,
        sub: String,
        copyValue: String?,
        tipText: String,
    ): LinearLayout =
        ctx.row().apply {
            setPadding(0, ctx.dp(13), 0, ctx.dp(13))
            addView(leading, ctx.lp(34, 34, right = 10))
            addView(ctx.detailText(title, sub, true), ctx.lp(0, WRAP, 1f, right = 8))
            if (!copyValue.isNullOrBlank()) {
                addView(ctx.tbtn(Tokens.Icon.COPY, "复制", small = true) { copy(copyValue, tipText) }, ctx.lp(WRAP, WRAP))
            }
        }

    private fun poster(label: String, index: Int = 0): View =
        FrameLayout(ctx).apply {
            val sky = when (index % 3) {
                1 -> 0xFFFFA774.toInt()
                2 -> 0xFF88C7BC.toInt()
                else -> 0xFF8BC4E7.toInt()
            }
            background = ctx.shape(sky, Tokens.R_MD)
            clipToOutline = true
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.art_poster)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            if (label.isNotBlank()) addView(ctx.text(label, 10f, Tokens.SURFACE).apply {
                background = ctx.shape(0xAA161312.toInt(), 5)
                setPadding(ctx.dp(5), ctx.dp(2), ctx.dp(5), ctx.dp(2))
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = ctx.dp(6)
                bottomMargin = ctx.dp(6)
            })
        }

    private fun confirmDelete() {
        val id = selectedId ?: return
        shell.activity.confirm(
            "删除这条记录？",
            "只删除本机保存的这条媒体记录，不影响抖音里的作品。",
            positive = "删除",
            danger = true,
        ) {
            MediaRecordStore.delete(ctx, id)
            selectedId = null
            shell.say("已删除")
            refresh()
        }
    }

    private fun confirmClear() {
        val count = MediaRecordStore.load(ctx).size
        shell.activity.confirm(
            "清空全部记录？",
            "会删除本机保存的全部 $count 条媒体记录，不影响抖音里的作品。",
            positive = "清空",
            danger = true,
        ) {
            MediaRecordStore.clear(ctx)
            selectedId = null
            shell.say("已清空")
            refresh()
        }
    }

    private fun requestCapture() {
        if (loading) return
        loading = true
        refresh()
        Thread {
            val (obj, error) = fetchCurrentWork()
            shell.activity.runOnUiThread {
                loading = false
                if (obj == null) {
                    refresh()
                    ctx.tip("没读到当前作品：$error", long = true)
                } else {
                    val rec = saveCaptured(obj)
                    selectedId = rec.id
                    refresh()
                    shell.say("已采集当前作品")
                }
            }
        }.apply {
            isDaemon = true
            name = "dyspark-media-read"
        }.start()
    }

    private fun fetchCurrentWork(): Pair<JSONObject?, String> {
        var lastError = "连不上 127.0.0.1:19320（确认已开启 MCP 服务、抖音已打开过）"
        for (tool in listOf("getCurrentAweme", "getFeedCurrent")) {
            val (raw, err) = postTool(tool)
            if (raw == null) {
                if (!err.isNullOrBlank()) lastError = err
                continue
            }
            val obj = runCatching { JSONObject(raw) }.getOrNull()
            if (obj != null && obj.optBoolean("ok")) return obj to ""
            val msg = obj?.optString("error").orEmpty()
            if (msg.isNotBlank()) lastError = msg
        }
        return null to lastError.take(120)
    }

    private fun postTool(name: String): Pair<String?, String?> =
        runCatching {
            val conn =
                (URL("http://127.0.0.1:19320/api/$name").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 1500
                    readTimeout = 3000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
            try {
                conn.outputStream.use { it.write("{}".toByteArray()) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }
                if (code in 200..299) text to null else null to "HTTP $code"
            } finally {
                conn.disconnect()
            }
        }.getOrElse { null to (it.message ?: it.javaClass.simpleName) }

    private fun saveCaptured(obj: JSONObject): MediaRecord {
        val aid = obj.optString("aid").ifBlank { obj.optString("awemeId") }
        val desc = obj.optString("desc")
        val author = obj.optJSONObject("author")?.optString("nickname").orEmpty()
        val slim = JSONObject()
        for (k in SLIM_FIELDS) {
            if (obj.has(k)) slim.put(k, obj.get(k))
        }
        val stamp = TimeFmt.fmt("yyyy-MM-dd HH:mm:ss")
        val rec = MediaRecord("$stamp#$aid", stamp, aid, desc, author, slim.toString())
        MediaRecordStore.add(ctx, rec)
        return rec
    }

    private fun copy(value: String, message: String) {
        runCatching {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("link", value))
        }.onSuccess { shell.say(message) }.onFailure { shell.say("复制失败：${it.message}") }
    }

    private fun shortTime(stamp: String): String =
        if (stamp.length >= 16) stamp.substring(5, 16) else stamp

    private fun formatDurationMs(ms: Long): String {
        val sec = ((ms + 500L) / 1000L).coerceAtLeast(1L)
        return "${sec}s"
    }

    private fun fmtCount(n: Long): String =
        when {
            n >= 10000L -> trim1(n / 10000.0) + "万"
            n >= 1000L -> trim1(n / 1000.0) + "k"
            else -> n.toString()
        }

    private fun trim1(value: Double): String {
        val s = String.format(Locale.US, "%.1f", value)
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }

    private fun hostOf(url: String): String =
        runCatching { android.net.Uri.parse(url).host.orEmpty() }.getOrDefault("").ifBlank { url }

    private companion object {
        val SLIM_FIELDS =
            listOf(
                "aid", "awemeId", "desc", "createTime", "awemeType", "shareUrl", "duration",
                "author", "statistics", "video", "music", "textExtra", "images",
            )
    }
}
