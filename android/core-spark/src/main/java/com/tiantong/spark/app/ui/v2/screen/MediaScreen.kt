package com.tiantong.spark.app.ui.v2.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import com.tiantong.spark.app.config.ConfigStore
import com.tiantong.spark.app.media.MediaRecord
import com.tiantong.spark.app.media.MediaRecordStore
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.sectionLabel
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.comp.textAction
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import org.json.JSONObject

class MediaScreen(private val shell: Shell) : PageView {
    private val ctx = shell.context
    private var rootView: LinearLayout? = null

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

        root.addView(
            ctx.card().apply {
                addView(ctx.text("媒体明细", Tokens.T_TITLE, Tokens.INK, bold = true))
                val sub =
                    if (latest == null) {
                        "先在抖音打开目标作品，再回来点「采集当前作品」"
                    } else {
                        "最近：${latest.capturedAt} · ${latest.desc.ifBlank { latest.aid }}"
                    }
                addView(ctx.text(sub, 12f, Tokens.INK_DIM).apply { setPadding(0, ctx.dp(4), 0, ctx.dp(4)) })
                addView(ctx.textAction("采集当前作品", Tokens.ACCENT) { requestCapture() })
                addView(ctx.textAction("刷新本地", Tokens.INK_DIM) { refresh() })
            },
        )

        if (latest != null) renderMedia(root, latest)

        root.addView(ctx.sectionLabel("采集记录 · ${records.size}"))
        root.addView(
            ctx.card().apply {
                if (records.isEmpty()) {
                    addView(ctx.text("暂无记录", 12f, Tokens.INK_DIM))
                } else {
                    records.take(50).forEachIndexed { index, r ->
                        if (index > 0) addView(ctx.divider())
                        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                        row.addView(
                            ctx.text("${r.capturedAt} · ${(r.desc.ifBlank { r.aid }).take(18)}", 13f, Tokens.INK)
                                .apply {
                                    setPadding(0, ctx.dp(9), 0, ctx.dp(9))
                                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                                },
                        )
                        row.addView(ctx.textAction("删除", Tokens.DANGER) { delete(r.id) })
                        addView(row)
                    }
                    if (records.size > 1) {
                        addView(ctx.divider())
                        addView(ctx.textAction("清空全部", Tokens.DANGER) { clearAll() })
                    }
                }
            },
        )
    }

    private fun renderMedia(
        root: LinearLayout,
        r: MediaRecord,
    ) {
        val obj = runCatching { JSONObject(r.payload) }.getOrNull() ?: return
        val video = obj.optJSONObject("video")
        val music = obj.optJSONObject("music")
        val videos = video?.optJSONArray("playUrls")
        val covers = video?.optJSONArray("coverUrls")

        if (videos != null && videos.length() > 0) {
            root.addView(ctx.sectionLabel("视频链接 · ${videos.length()}"))
            root.addView(
                ctx.card().apply {
                    for (i in 0 until minOf(videos.length(), 10)) {
                        val url = videos.optString(i)
                        if (url.isBlank()) continue
                        if (i > 0) addView(ctx.divider())
                        addView(linkRow("视频 ${i + 1}", url))
                    }
                },
            )
        }

        val audio = music?.optString("playUrl").orEmpty()
        if (audio.isNotBlank()) {
            val title = music?.optString("title").orEmpty().ifBlank { "原声" }
            root.addView(ctx.sectionLabel("音频 · $title"))
            root.addView(ctx.card().apply { addView(linkRow("音频", audio)) })
        }

        if (covers != null && covers.length() > 0) {
            root.addView(ctx.sectionLabel("封面链接 · ${covers.length()}"))
            root.addView(
                ctx.card().apply {
                    for (i in 0 until minOf(covers.length(), 3)) {
                        val url = covers.optString(i)
                        if (url.isBlank()) continue
                        if (i > 0) addView(ctx.divider())
                        addView(linkRow("封面 ${i + 1}", url))
                    }
                },
            )
        }

        root.addView(
            ctx.card().apply {
                addView(ctx.text("链接在采集时刻有效；视频/音频链接会过期，需要时重新「采集当前作品」。", 11f, Tokens.INK_DIM))
            },
        )
    }

    private fun linkRow(
        label: String,
        url: String,
    ): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ctx.dp(8), 0, ctx.dp(8))
            addView(ctx.text(label, 13f, Tokens.INK, bold = true))
            addView(ctx.text(url, 10f, Tokens.INK_DIM).apply { maxLines = 2 })
            val actions = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(ctx.textAction("复制链接", Tokens.ACCENT) { copy(url) })
            actions.addView(ctx.textAction("打开", Tokens.INK_DIM) { open(url) })
            addView(actions)
        }

    private fun copy(url: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("link", url))
        shell.say("已复制链接")
    }

    private fun open(url: String) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { shell.say("打开失败：${it.message}") }
    }

    private fun delete(id: String) {
        MediaRecordStore.delete(ctx, id)
        shell.say("已删除")
        refresh()
    }

    private fun clearAll() {
        MediaRecordStore.clear(ctx)
        shell.say("已清空")
        refresh()
    }

    private fun requestCapture() {
        ConfigStore.update(ctx) { it.copy(mediaCaptureRequested = true) }
        val launch = ctx.packageManager.getLaunchIntentForPackage("com.ss.android.ugc.aweme")
        if (launch == null) {
            shell.say("未检测到抖音")
            return
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(launch) }
            .onSuccess { shell.say("已请求采集，正在切到抖音…停在目标作品后回来「刷新本地」") }
            .onFailure { shell.say("打开抖音失败：${it.message}") }
    }
}
