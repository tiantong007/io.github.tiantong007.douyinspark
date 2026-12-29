package com.tiantong.spark.app.ui.v2.screen

import com.tiantong.spark.R
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import com.tiantong.spark.app.ui.common.AvatarLoader
import com.tiantong.spark.app.relation.RelationDiff
import com.tiantong.spark.app.relation.RelationDiffEngine
import com.tiantong.spark.app.relation.RelationSnapshot
import com.tiantong.spark.app.relation.RelationSnapshotStore
import com.tiantong.spark.app.relation.RelationUser
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class RelationScreen(private val shell: Shell) : PageView {
    private val ctx = shell.context
    private var rootView: LinearLayout? = null
    private var collecting = false
    private var targetKey: String? = null
    private var choosingBase = false
    private var baseKey: String? = null

    override fun root(): View = rootView ?: ctx.column().also { rootView = it }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val history = RelationSnapshotStore.load(ctx).sortedBy { it.sortKey() }
        val latest = history.lastOrNull()

        if (latest == null) {
            renderHero(root, null, null, null)
            renderHeader(root, null)
            root.addView(ctx.emptyState(Tokens.Icon.PEOPLE, "还没有关系快照", "打开抖音并开启 MCP 服务后，点「立即采集」。"))
            return
        }

        val target = history.firstOrNull { it.sortKey() == targetKey } ?: latest
        val targetIdx = history.indexOf(target)
        val base =
            history.firstOrNull { it.sortKey() == baseKey && it.sortKey() != target.sortKey() }
                ?: history.subList(0, targetIdx).lastOrNull { it.complete }
        val diff = base?.let { RelationDiffEngine.diff(target, it) }
        val seqOf = history.withIndex().associate { it.value.sortKey() to it.index + 1 }

        renderHero(root, target, base, seqOf[target.sortKey()])
        renderHeader(root, latest)
        renderCompareHeader(root, base, target, seqOf, history)
        if (diff != null) {
            renderChanges(root, diff)
        } else {
            root.addView(ctx.emptyState(R.drawable.line_history, "这条快照是基线", "选择其他快照作为对比基准后查看变化。"))
        }
        renderHistory(root, history, target, seqOf)
        root.addView(ctx.text("点快照可切换查看。同日多次手动采集各存一份，保留最近 30 份。", 12f, Tokens.INK_DIM),
            ctx.lp(MATCH, WRAP, top = 9, left = 3))
    }

    private fun renderHero(root: LinearLayout, target: RelationSnapshot?, base: RelationSnapshot?, seq: Int?) {
        fun mutual(snapshot: RelationSnapshot) =
            snapshot.following.map { it.uid }.toSet().intersect(snapshot.followers.map { it.uid }.toSet()).size

        fun metric(label: String, count: (RelationSnapshot) -> Int): HeroMetric {
            val value = target?.let(count) ?: return HeroMetric(label, "—")
            return HeroMetric(label, value, base?.let { value - count(it) })
        }

        val online = shell.state.hostOnline()
        root.addView(Hero(
            ctx, R.drawable.art_relation, "关注与粉丝",
            if (target == null) "暂无快照" else "快照 #$seq · ${stamp(target)}",
            if (online) "抖音在线" else "抖音离线", online,
            metric("关注") { it.following.size }, metric("粉丝") { it.followers.size }, metric("互关", ::mutual),
        ))
    }

    private fun renderHeader(root: LinearLayout, latest: RelationSnapshot?) {
        root.addView(ctx.row().apply {
            val caption = when {
                collecting -> "采集中…"
                latest == null -> "未采集"
                else -> "上次成功 · ${stamp(latest)}"
            }
            addView(ctx.text(caption, 12f, Tokens.INK_DIM), ctx.lp(0, WRAP, 1f, right = 8))
            addView(ctx.tbtn(R.drawable.line_scan, "立即采集", primary = true) { requestCollect() }.apply {
                isEnabled = !collecting
                alpha = if (collecting) 0.55f else 1f
            }, ctx.lp(WRAP, WRAP))
        }, ctx.lp(MATCH, WRAP, top = 13, bottom = 13))
        root.addView(ctx.panel(13).apply {
            addView(ctx.row().apply {
                addView(ctx.tileIcon(Tokens.Icon.CALENDAR, 2), ctx.lp(34, 34, right = 10))
                addView(ctx.detailText("每日自动采集", "每天首次打开抖音时采集一次"), ctx.lp(0, WRAP, 1f, right = 8))
                val toggle = ctx.switchChip(shell.state.config.relationSnapshotEnabled, onToggle = { on ->
                    if (shell.state.update { it.copy(relationSnapshotEnabled = on) }) {
                        shell.say(if (on) "已开启每日自动采集" else "已关闭每日自动采集")
                    } else {
                        shell.say("未能保存自动采集设置，请重试")
                    }
                    refresh()
                })
                addView(toggle)
                setOnClickListener { toggle.performClick() }
            })
        })
    }

    private fun renderCompareHeader(
        root: LinearLayout,
        base: RelationSnapshot?,
        target: RelationSnapshot,
        seqOf: Map<String, Int>,
        history: List<RelationSnapshot>,
    ) {
        val pick = ctx.row().apply {
            minimumHeight = ctx.dp(32)
            addView(ctx.text(if (choosingBase) "收起" else "选择对比", 12f, Tokens.ACCENT_INK, true))
            addView(ctx.lineIcon(Tokens.Icon.SWAP, Tokens.ACCENT_INK), ctx.lp(15, 15, left = 4))
            setOnClickListener {
                choosingBase = !choosingBase
                refresh()
            }
        }
        root.addView(ctx.sectionHeader("关系变化", action = pick.apply { layoutParams = ctx.lp(WRAP, WRAP) }))
        val reference = if (base == null) "基线快照 · 暂无对比记录" else
            "#${seqOf[base.sortKey()]} · ${stamp(base)}  →  #${seqOf[target.sortKey()]} · ${stamp(target)}"
        root.addView(ctx.text(reference, 12f, Tokens.INK_DIM), ctx.lp(MATCH, WRAP, left = 2, bottom = 10))
        if (!target.complete || base?.complete == false) {
            root.addView(ctx.text("快照不完整，仅统计已采集的数据。", 12f, Tokens.NEGATIVE), ctx.lp(MATCH, WRAP, bottom = 9))
        }
        if (!choosingBase) return
        val candidates = history.filter { it.sortKey() != target.sortKey() }
        root.addView(ctx.panel().apply {
            fun option(item: RelationSnapshot?) {
                val key = item?.sortKey()
                val selected = if (item == null) candidates.none { it.sortKey() == baseKey } else key == baseKey
                if (childCount > 0) addView(ctx.divider())
                addView(ctx.row().apply {
                    isSelected = selected
                    setPadding(0, ctx.dp(13), 0, ctx.dp(13))
                    addView(ctx.selectionDot(selected), ctx.lp(20, 20, right = 10))
                    val label = if (item == null) "自动（上一份完整快照）" else "#${seqOf[item.sortKey()]} · ${stamp(item)}"
                    val detail = item?.let { "关注 ${it.following.size} · 粉丝 ${it.followers.size}" }.orEmpty()
                    addView(ctx.detailText(label, detail), ctx.lp(0, WRAP, 1f))
                    setOnClickListener {
                        baseKey = key
                        choosingBase = false
                        refresh()
                    }
                })
            }
            option(null)
            candidates.asReversed().forEach(::option)
            if (candidates.isEmpty()) addView(ctx.formHint("只有这一份快照，暂无可对比的基准"))
        }, ctx.lp(MATCH, WRAP, bottom = 10))
    }

    private fun renderChanges(root: LinearLayout, diff: RelationDiff) {
        val totals = ctx.row()
        root.addView(totals)
        val groups = listOf(
            "新增关注" to diff.newFollowing, "取关" to diff.lostFollowing,
            "新增粉丝" to diff.newFollowers, "掉粉" to diff.lostFollowers,
        )
        groups.forEachIndexed { index, (title, users) ->
            val gain = index % 2 == 0
            val fg = if (gain) Tokens.MINT else Tokens.NEGATIVE
            val bg = if (gain) Tokens.OK_SOFT else Tokens.DANGER_SOFT
            val sign = if (users.isEmpty()) "" else if (gain) "+" else "−"
            val heading = ctx.sectionHeader(title, users.size.toString())
            totals.addView(ctx.column().apply {
                paper(14)
                gravity = Gravity.CENTER
                setPadding(0, ctx.dp(10), 0, ctx.dp(10))
                addView(ctx.text("$sign${users.size}", 19f, fg, true).apply { gravity = Gravity.CENTER })
                addView(ctx.text(title, 11.5f, Tokens.INK_DIM).apply { gravity = Gravity.CENTER })
                if (users.isNotEmpty()) setOnClickListener { root.scrollPageTo(heading) }
            }, ctx.lp(0, WRAP, 1f, left = if (index == 0) 0 else 6))
            if (users.isNotEmpty()) {
                root.addView(heading)
                renderGroup(root, title, users, fg, bg)
            }
        }
    }

    private fun renderGroup(root: LinearLayout, title: String, users: List<RelationUser>, fg: Int, bg: Int) {
        root.addView(ctx.panel().apply {
            var shown = 0
            fun appendPage() {
                val end = minOf(shown + 50, users.size)
                while (shown < end) {
                    if (shown > 0) addView(ctx.divider())
                    val user = users[shown++]
                    val name = user.nickname.ifBlank { user.uid }
                    val handle = user.uniqueId.ifBlank { user.uid }
                    addView(ctx.row().apply {
                        setPadding(0, ctx.dp(13), 0, ctx.dp(13))
                        addView(ImageView(ctx).apply {
                            AvatarLoader.load(ctx, this, "", name, 36)
                        }, ctx.lp(36, 36, right = 10))
                        addView(ctx.detailText(name, "@$handle", true), ctx.lp(0, WRAP, 1f, right = 8))
                        addView(ctx.badge(title, fg, bg))
                    })
                }
                if (shown < users.size) {
                    addView(ctx.textAction("查看更多 · 剩余 ${users.size - shown}", Tokens.ACCENT_INK) {
                        removeViewAt(childCount - 1)
                        appendPage()
                    })
                }
            }
            appendPage()
        })
    }

    private fun renderHistory(
        root: LinearLayout,
        history: List<RelationSnapshot>,
        target: RelationSnapshot,
        seqOf: Map<String, Int>,
    ) {
        root.addView(ctx.sectionHeader("快照记录", "${history.size} 份"))
        root.addView(ctx.panel().apply {
            history.asReversed().forEachIndexed { index, item ->
                if (index > 0) addView(ctx.divider())
                val key = item.sortKey()
                val current = key == target.sortKey()
                addView(ctx.row().apply {
                    setPadding(0, ctx.dp(13), 0, ctx.dp(13))
                    isSelected = current
                    addView(ctx.text("#${seqOf[key]}", 13f, if (current) Tokens.ACCENT_INK else Tokens.INK_DIM, current),
                        ctx.lp(WRAP, WRAP, right = 6))
                    addView(ctx.detailText(stamp(item), "关注 ${item.following.size} · 粉丝 ${item.followers.size}"),
                        ctx.lp(0, WRAP, 1f, right = 6))
                    if (current) addView(ctx.badge("当前", Tokens.ACCENT_INK, Tokens.ACCENT_SOFT), ctx.lp(WRAP, WRAP, right = 6))
                    if (item.complete) addView(ctx.badge("完整", Tokens.OK, Tokens.OK_SOFT))
                    else addView(ctx.badge("不完整", Tokens.MUTED, Tokens.MUTED_SOFT))
                    setOnClickListener {
                        targetKey = key
                        baseKey = null
                        choosingBase = false
                        refresh()
                        root.scrollPageTo()
                    }
                })
            }
        })
    }

    private fun requestCollect() {
        if (collecting) return
        collecting = true
        refresh()
        Thread {
            val (ok, message) = postCollect()
            shell.activity.runOnUiThread {
                collecting = false
                refresh()
                if (ok) {
                    shell.say("采集完成：$message")
                } else {
                    ctx.tip("采集失败：$message", long = true)
                }
            }
        }.apply {
            isDaemon = true
            name = "dyspark-relation-read"
        }.start()
    }

    private fun postCollect(): Pair<Boolean, String> {
        val fallback = "连不上 127.0.0.1:19320（确认已开启 MCP 服务、抖音已打开过）"
        return runCatching {
            val conn =
                (URL("http://127.0.0.1:19320/internal/relation/collect").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 1500
                    readTimeout = 45000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
            try {
                conn.outputStream.use { it.write("{}".toByteArray()) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val obj = runCatching { JSONObject(text) }.getOrNull()
                if (obj != null && obj.optBoolean("ok")) {
                    true to obj.optString("message").ifBlank { "已采集" }
                } else {
                    false to (obj?.optString("error").orEmpty().ifBlank { "HTTP $code" }).take(120)
                }
            } finally {
                conn.disconnect()
            }
        }.getOrElse { false to (it.message ?: fallback) }
    }

    private fun shortDate(date: String): String = if (date.length >= 10) date.substring(5, 10) else date

    private fun hm(collectedAt: String): String =
        if (collectedAt.length >= 16) collectedAt.substring(11, 16) else ""

    private fun stamp(s: RelationSnapshot): String {
        val d = shortDate(s.date)
        val t = hm(s.collectedAt)
        return if (t.isBlank()) d else "$d $t"
    }
}
