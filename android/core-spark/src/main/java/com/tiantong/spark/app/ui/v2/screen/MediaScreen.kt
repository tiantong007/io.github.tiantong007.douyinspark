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
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.badge
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.confirm
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.dpF
import com.tiantong.spark.app.ui.v2.comp.emptyState
import com.tiantong.spark.app.ui.v2.comp.gradient
import com.tiantong.spark.app.ui.v2.comp.hscroll
import com.tiantong.spark.app.ui.v2.comp.icon
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.miniButton
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.sectionLabel
import com.tiantong.spark.app.ui.v2.comp.shape
import com.tiantong.spark.app.ui.v2.comp.tbtn
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.comp.textAction
import com.tiantong.spark.app.ui.v2.comp.tip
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

    override fun root(): View {
        val view = rootView ?: ctx.column().also { rootView = it }
        fill(view)
        return view
    }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val records = MediaRecordStore.load(ctx)
        val latest = records.firstOrNull()
        val current = records.firstOrNull { it.id == selectedId } ?: latest
        selectedId = current?.id

        renderHeader(root, latest, loading)

        if (latest == null) {
            root.addView(ctx.sectionLabel("还没有作品"))
            root.addView(
                ctx.card().apply {
                    addView(
                        ctx.emptyState(
                            Tokens.Icon.PLAY,
                            "还没有采集到作品",
                            "先在抖音打开目标作品，再回来点「采当前作品」",
                        ),
                    )
                },
            )
            addFooterHint(root)
            return
        }

        val cur = current ?: latest
        val payload = runCatching { JSONObject(cur.payload) }.getOrNull() ?: JSONObject()
        renderWork(root, cur, payload)
        renderLinks(root, payload)
        renderRecords(root, records)
        addFooterHint(root)
    }

    private fun renderHeader(root: LinearLayout, latest: MediaRecord?, loading: Boolean) {
        root.addView(
            ctx.card().apply {
                addView(ctx.text("媒体明细", Tokens.T_TITLE, Tokens.INK, bold = true))
                addView(
                    ctx.text(
                        "先在抖音打开目标作品，再回来点「采当前作品」直接后台读取，不切前台；需 full 版且开启 MCP 服务。直链带签名会过期，优先用分享链接。",
                        12f, Tokens.INK_DIM,
                    ).apply {
                        setLineSpacing(ctx.dpF(2f), 1f)
                        setPadding(0, ctx.dp(5), 0, ctx.dp(10))
                    },
                )
                addView(
                    ctx.row().apply {
                        addView(ctx.miniButton("采当前作品", primary = true) { requestCapture() })
                        val label =
                            when {
                                loading -> "读取中…"
                                latest != null -> "已采集 · ${shortTime(latest.capturedAt)}"
                                else -> "未采集"
                            }
                        val fg =
                            when {
                                loading -> Tokens.INFO
                                latest != null -> Tokens.OK
                                else -> Tokens.WARN
                            }
                        val bg =
                            when {
                                loading -> Tokens.INFO_SOFT
                                latest != null -> Tokens.OK_SOFT
                                else -> Tokens.WARN_SOFT
                            }
                        addView(ctx.badge(label, fg, bg), ctx.lp(WRAP, WRAP, left = 8))
                    },
                )
            },
        )
    }

    private fun renderWork(root: LinearLayout, r: MediaRecord, payload: JSONObject) {
        val author = payload.optJSONObject("author")?.optString("nickname").orEmpty().ifBlank { r.authorName }
        val createTime = payload.optLong("createTime", 0L)
        val duration = payload.optLong("duration", 0L)
        val shareUrl = payload.optString("shareUrl")

        val meta = ArrayList<String>()
        if (author.isNotBlank()) meta.add("@$author")
        if (createTime > 0) meta.add(TimeFmt.fmt("yyyy-MM-dd HH:mm", Date(createTime * 1000L), Locale.US))
        if (duration > 0) meta.add(formatDurationMs(duration))

        root.addView(ctx.sectionLabel("作品"))
        root.addView(
            ctx.card().apply {
                addView(
                    ctx.row().apply {
                        gravity = Gravity.TOP
                        addView(thumb(null, 26f), ctx.lp(84, 112))
                        addView(
                            ctx.column().apply {
                                addView(
                                    ctx.text(r.desc.ifBlank { "（无标题）" }, 15f, Tokens.INK, bold = true).apply {
                                        maxLines = 3
                                        ellipsize = TextUtils.TruncateAt.END
                                        setLineSpacing(ctx.dpF(2f), 1f)
                                    },
                                )
                                if (meta.isNotEmpty()) {
                                    addView(
                                        ctx.text(meta.joinToString(" · "), 11.5f, Tokens.INK_DIM),
                                        ctx.lp(MATCH, WRAP, top = 6),
                                    )
                                }
                                statsRow(payload)?.let { addView(it, ctx.lp(MATCH, WRAP, top = 8)) }
                                if (shareUrl.isNotBlank() || r.desc.isNotBlank()) {
                                    addView(
                                        ctx.row().apply {
                                            if (shareUrl.isNotBlank()) {
                                                addView(ctx.miniButton("复制分享链接") { copy(shareUrl, "已复制分享链接") })
                                            }
                                            if (r.desc.isNotBlank()) {
                                                addView(
                                                    ctx.miniButton("复制文案") { copy(r.desc, "已复制文案") },
                                                    ctx.lp(WRAP, WRAP, left = if (shareUrl.isNotBlank()) 8 else 0),
                                                )
                                            }
                                        },
                                        ctx.lp(WRAP, WRAP, top = 10),
                                    )
                                }
                            },
                            ctx.lp(0, WRAP, 1f, left = 12),
                        )
                    },
                )
            },
        )
    }

    private fun statsRow(payload: JSONObject): LinearLayout? {
        val st = payload.optJSONObject("statistics") ?: return null
        val items = ArrayList<String>()
        if (st.has("diggCount")) items.add("赞 " + fmtCount(st.optLong("diggCount", 0L)))
        if (st.has("commentCount")) items.add("评 " + fmtCount(st.optLong("commentCount", 0L)))
        if (st.has("shareCount")) items.add("转 " + fmtCount(st.optLong("shareCount", 0L)))
        if (items.isEmpty()) return null
        return ctx.row().apply {
            items.forEachIndexed { index, label ->
                addView(ctx.text(label, 12.5f, Tokens.INK), ctx.lp(WRAP, WRAP, left = if (index == 0) 0 else 14))
            }
        }
    }

    private fun renderRecords(root: LinearLayout, records: List<MediaRecord>) {
        root.addView(ctx.sectionLabel("记录 · ${records.size}"))
        root.addView(
            ctx.card(pad = 6).apply {
                records.forEach { r ->
                    val on = r.id == selectedId
                    val p = runCatching { JSONObject(r.payload) }.getOrNull()
                    val type = if ((p?.optJSONArray("images")?.length() ?: 0) > 0) "图文" else "视频"
                    val rawTitle = r.desc.ifBlank { r.aid }
                    val title = if (rawTitle.length > 16) rawTitle.take(16) + "…" else rawTitle
                    addView(
                        ctx.row().apply {
                            setPadding(ctx.dp(8), ctx.dp(9), ctx.dp(8), ctx.dp(9))
                            if (on) background = ctx.shape(Tokens.ACCENT_SOFT, 10)
                            addView(
                                ctx.icon(Tokens.Icon.PLAY, 14f, if (on) Tokens.ACCENT else Tokens.INK_DIM),
                                ctx.lp(26, WRAP),
                            )
                            addView(
                                ctx.column().apply {
                                    addView(
                                        ctx.text(title, 14f, Tokens.INK, bold = on).apply {
                                            maxLines = 1
                                            ellipsize = TextUtils.TruncateAt.END
                                        },
                                    )
                                    addView(
                                        ctx.text("${shortTime(r.capturedAt)} · $type", 11.5f, Tokens.INK_DIM),
                                        ctx.lp(MATCH, WRAP, top = 2),
                                    )
                                },
                                ctx.lp(0, WRAP, 1f),
                            )
                            if (on) addView(ctx.badge("当前", Tokens.ACCENT, Tokens.ACCENT_SOFT), ctx.lp(WRAP, WRAP, left = 8))
                            isClickable = true
                            setOnClickListener {
                                selectedId = r.id
                                refresh()
                            }
                        },
                        ctx.lp(MATCH, WRAP),
                    )
                }
                addView(ctx.divider(), ctx.lp(MATCH, 1, top = 4))
                addView(
                    ctx.row().apply {
                        addView(ctx.textAction("删除当前记录", Tokens.DANGER) { confirmDelete() })
                        addView(ctx.textAction("清空全部", Tokens.DANGER) { confirmClear() })
                    },
                )
            },
        )
    }

    private fun renderLinks(root: LinearLayout, payload: JSONObject) {
        val shareUrl = payload.optString("shareUrl")
        if (shareUrl.isNotBlank()) {
            root.addView(ctx.sectionLabel("分享链接 · 不过期"))
            root.addView(
                ctx.card(pad = 4).apply {
                    addView(
                        iconRow(
                            leading = ctx.icon(Tokens.Icon.LINK, 15f, Tokens.INFO),
                            title = "作品分享页",
                            sub = shareUrl,
                            copyValue = shareUrl,
                            tipText = "已复制分享链接",
                        ),
                    )
                },
            )
        }

        val playUrls = payload.optJSONObject("video")?.optJSONArray("playUrls")
        if (playUrls != null && playUrls.length() > 0) {
            root.addView(ctx.sectionLabel("视频直链 · ${playUrls.length()}（会过期）"))
            root.addView(
                ctx.card(pad = 4).apply {
                    var shown = 0
                    for (i in 0 until minOf(playUrls.length(), 10)) {
                        val url = playUrls.optString(i)
                        if (url.isBlank()) continue
                        if (shown > 0) addView(ctx.divider())
                        shown++
                        addView(
                            iconRow(
                                leading = ctx.text("${i + 1}", 12.5f, Tokens.INK_DIM, bold = true).apply {
                                    gravity = Gravity.CENTER
                                },
                                title = "视频 ${i + 1} · mp4",
                                sub = hostOf(url),
                                copyValue = url,
                                tipText = "已复制视频直链",
                            ),
                        )
                    }
                },
            )
        }

        val music = payload.optJSONObject("music")
        if (music != null) {
            val title = music.optString("title").ifBlank { "原声" }
            val audio = music.optString("playUrl")
            val dur = music.optLong("duration", 0L)
            val musicId = music.optString("musicId")
            val sub = ArrayList<String>()
            if (dur > 0) sub.add("时长 " + formatDurationMs(dur))
            if (musicId.isNotBlank()) sub.add("musicId $musicId")
            root.addView(ctx.sectionLabel("音频"))
            root.addView(
                ctx.card(pad = 4).apply {
                    addView(
                        iconRow(
                            leading = ctx.icon(Tokens.Icon.PLAY, 15f, Tokens.ACCENT),
                            title = title,
                            sub = sub.joinToString(" · ").ifBlank { hostOf(audio) },
                            copyValue = audio,
                            tipText = "已复制音频链接",
                        ),
                    )
                },
            )
        }

        val images = payload.optJSONArray("images")
        if (images != null && images.length() > 0) {
            root.addView(ctx.sectionLabel("图文 · ${images.length()} 张"))
            root.addView(
                ctx.card().apply {
                    addView(
                        ctx.hscroll().apply {
                            addView(
                                ctx.row().apply {
                                    for (i in 0 until images.length()) {
                                        addView(thumb("图${i + 1}", 12f), ctx.lp(84, 112, right = 8))
                                    }
                                },
                            )
                        },
                        ctx.lp(MATCH, WRAP),
                    )
                    val first = images.optString(0)
                    if (first.isNotBlank()) {
                        addView(
                            ctx.miniButton("复制首图") { copy(first, "已复制首图") },
                            ctx.lp(WRAP, WRAP, top = 10),
                        )
                    }
                },
            )
        }

        val textExtra = payload.optJSONArray("textExtra")
        val tags = tagList(textExtra)
        if (tags.isNotEmpty()) {
            root.addView(ctx.sectionLabel("话题 / @"))
            root.addView(
                ctx.card().apply {
                    addView(
                        ctx.hscroll().apply {
                            addView(
                                ctx.row().apply {
                                    tags.forEach { (label, isTag) ->
                                        addView(
                                            ctx.badge(
                                                label,
                                                if (isTag) Tokens.INFO else Tokens.WARN,
                                                if (isTag) Tokens.INFO_SOFT else Tokens.WARN_SOFT,
                                            ),
                                            ctx.lp(WRAP, WRAP, right = 6),
                                        )
                                    }
                                },
                            )
                        },
                        ctx.lp(MATCH, WRAP),
                    )
                },
            )
        }
    }

    private fun tagList(textExtra: JSONArray?): List<Pair<String, Boolean>> {
        if (textExtra == null) return emptyList()
        val out = ArrayList<Pair<String, Boolean>>()
        for (i in 0 until textExtra.length()) {
            val item = textExtra.optJSONObject(i) ?: continue
            val tag = item.optString("hashtag")
            if (tag.isNotBlank()) {
                out.add("#$tag" to true)
                continue
            }
            val uid = item.optString("userId")
            if (uid.isNotBlank()) out.add("@$uid" to false)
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
            setPadding(ctx.dp(4), ctx.dp(10), ctx.dp(4), ctx.dp(10))
            addView(leading, ctx.lp(30, WRAP))
            addView(
                ctx.column().apply {
                    addView(
                        ctx.text(title, 14f, Tokens.INK, bold = true).apply {
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        },
                    )
                    if (sub.isNotBlank()) {
                        addView(
                            ctx.text(sub, 11.5f, Tokens.INK_DIM).apply {
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                            },
                            ctx.lp(MATCH, WRAP, top = 2),
                        )
                    }
                },
                ctx.lp(0, WRAP, 1f, right = 8),
            )
            if (!copyValue.isNullOrBlank()) {
                addView(ctx.tbtn(Tokens.Icon.COPY, "复制") { copy(copyValue, tipText) }, ctx.lp(WRAP, WRAP))
            }
        }

    private fun thumb(label: String?, iconSize: Float): View =
        FrameLayout(ctx).apply {
            background = ctx.gradient(Tokens.HERO_START, Tokens.HERO_END, 12)
            addView(
                ctx.icon(Tokens.Icon.PLAY, iconSize, Tokens.ON_HERO),
                FrameLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER },
            )
            if (!label.isNullOrBlank()) {
                addView(
                    ctx.text(label, 11f, Tokens.ON_HERO_DIM).apply { gravity = Gravity.CENTER },
                    FrameLayout.LayoutParams(MATCH, WRAP).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL },
                )
            }
        }

    private fun addFooterHint(root: LinearLayout) {
        root.addView(
            ctx.text("直链带签名会过期，优先用分享链接；删除 / 清空需要二次确认。", 11.5f, Tokens.INK_DIM).apply {
                setLineSpacing(ctx.dpF(2f), 1f)
                setPadding(ctx.dp(4), ctx.dp(12), ctx.dp(4), 0)
            },
        )
    }

    private fun confirmDelete() {
        val id = selectedId ?: return
        ctx.confirm(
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
        ctx.confirm(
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
