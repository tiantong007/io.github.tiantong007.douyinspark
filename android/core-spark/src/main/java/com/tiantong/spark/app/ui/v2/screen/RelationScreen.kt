package com.tiantong.spark.app.ui.v2.screen

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.tiantong.spark.app.relation.RelationDiff
import com.tiantong.spark.app.relation.RelationDiffEngine
import com.tiantong.spark.app.relation.RelationSnapshot
import com.tiantong.spark.app.relation.RelationSnapshotStore
import com.tiantong.spark.app.relation.RelationUser
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.badge
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.emptyState
import com.tiantong.spark.app.ui.v2.comp.gradient
import com.tiantong.spark.app.ui.v2.comp.icon
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.miniButton
import com.tiantong.spark.app.ui.v2.comp.pick
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.sectionLabel
import com.tiantong.spark.app.ui.v2.comp.shape
import com.tiantong.spark.app.ui.v2.comp.switchChip
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.comp.textAction
import com.tiantong.spark.app.ui.v2.comp.tip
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
    private var baseKey: String? = null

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
        val history = RelationSnapshotStore.load(ctx).sortedBy { it.sortKey() }
        val latest = history.lastOrNull()

        if (latest == null) {
            renderHeader(root, null, null, null, null)
            root.addView(ctx.sectionLabel("还没有快照"))
            root.addView(
                ctx.card().apply {
                    addView(
                        ctx.emptyState(
                            Tokens.Icon.LINK,
                            "还没有关系快照",
                            "在抖音打开一次后自动采集，或点「立即采集」",
                        ),
                    )
                },
            )
            return
        }

        val target = history.firstOrNull { it.sortKey() == targetKey } ?: latest
        val targetIdx = history.indexOf(target)
        val base =
            history.firstOrNull { it.sortKey() == baseKey && it.sortKey() != target.sortKey() }
                ?: history.subList(0, targetIdx).lastOrNull { it.complete }
        val diff = base?.let { RelationDiffEngine.diff(target, it) }
        val seqOf = history.withIndex().associate { it.value.sortKey() to it.index + 1 }

        renderHero(root, target, seqOf[target.sortKey()] ?: 0, diff)
        renderHeader(root, latest, target, base, seqOf)
        if (diff != null && base != null) {
            renderCompareHeader(root, base, target, seqOf, history)
            renderCompareChips(root, diff)
            renderGroup(root, "新增关注", diff.newFollowing, Tokens.OK, Tokens.OK_SOFT)
            renderGroup(root, "取关", diff.lostFollowing, Tokens.DANGER, Tokens.DANGER_SOFT)
            renderGroup(root, "新增粉丝", diff.newFollowers, Tokens.INFO, Tokens.INFO_SOFT)
            renderGroup(root, "掉粉", diff.lostFollowers, Tokens.DANGER, Tokens.DANGER_SOFT)
        } else {
            renderCompareHeader(root, null, target, seqOf, history)
            root.addView(
                ctx.card().apply {
                    addView(ctx.text("这条快照是基线；在「选择对比」里挑一条更早的快照即可对比变化", 12f, Tokens.INK_DIM))
                },
            )
        }
        renderHistory(root, history, target, seqOf)
        root.addView(
            ctx.text("点快照可切换查看；「选择对比」可改基准快照；同日多次手动采集各存一份，保留最近 30 份。", 11.5f, Tokens.INK_DIM).apply {
                setPadding(ctx.dp(4), ctx.dp(12), ctx.dp(4), 0)
            },
        )
    }

    private fun renderHeader(
        root: LinearLayout,
        latest: RelationSnapshot?,
        target: RelationSnapshot?,
        base: RelationSnapshot?,
        seqOf: Map<String, Int>?,
    ) {
        root.addView(
            ctx.card().apply {
                addView(ctx.text("关系变化", Tokens.T_TITLE, Tokens.INK, bold = true))
                val sub =
                    when {
                        latest == null -> "点「立即采集」经本机回环（19320）直接采集，不切前台；需 full 版且开启 MCP 服务。"
                        target != null && base != null && seqOf != null ->
                            "对比 #${seqOf[base.sortKey()]} ${stamp(base)} → #${seqOf[target.sortKey()]} ${stamp(target)}。点「立即采集」直接后台采集，不切前台。"
                        else -> "点「立即采集」直接后台采集，不切前台；需 full 版且开启 MCP 服务。"
                    }
                addView(
                    ctx.text(sub, 12f, Tokens.INK_DIM).apply {
                        setLineSpacing(ctx.dp(2).toFloat(), 1f)
                        setPadding(0, ctx.dp(5), 0, ctx.dp(10))
                    },
                )
                addView(
                    ctx.row().apply {
                        addView(ctx.miniButton("立即采集", primary = true) { requestCollect() })
                        if (collecting) {
                            addView(ctx.badge("采集中…", Tokens.INFO, Tokens.INFO_SOFT), ctx.lp(WRAP, WRAP, left = 8))
                        } else if (latest != null) {
                            val at = hm(latest.collectedAt).ifBlank { shortDate(latest.date) }
                            addView(ctx.badge("上次成功 $at", Tokens.OK, Tokens.OK_SOFT), ctx.lp(WRAP, WRAP, left = 8))
                        } else {
                            addView(ctx.badge("未采集", Tokens.WARN, Tokens.WARN_SOFT), ctx.lp(WRAP, WRAP, left = 8))
                        }
                    },
                )
                addView(ctx.divider(), ctx.lp(MATCH, 1, top = 12))
                addView(
                    ctx.row().apply {
                        setPadding(0, ctx.dp(10), 0, 0)
                        addView(
                            ctx.column().apply {
                                addView(ctx.text("每日自动采集", 14f, Tokens.INK, bold = true))
                                addView(
                                    ctx.text("打开抖音时自动采一次，当天只采一次", 11.5f, Tokens.INK_DIM),
                                    ctx.lp(MATCH, WRAP, top = 2),
                                )
                            },
                            ctx.lp(0, WRAP, 1f, right = 8),
                        )
                        addView(
                            ctx.switchChip(
                                shell.state.config.relationSnapshotEnabled,
                                onToggle = { on ->
                                    shell.state.update { it.copy(relationSnapshotEnabled = on) }
                                    shell.say(if (on) "已开启每日自动采集" else "已关闭每日自动采集")
                                    refresh()
                                },
                            ),
                            ctx.lp(44, 26),
                        )
                    },
                )
            },
        )
    }

    private fun renderHero(root: LinearLayout, target: RelationSnapshot, seq: Int, diff: RelationDiff?) {
        val mutual =
            target.following.map { it.uid }.toSet()
                .intersect(target.followers.map { it.uid }.toSet())
                .size
        val online = shell.state.config.hostAliveAt > 0
        val label = "记录 #$seq · ${stamp(target)} · ${if (online) "抖音在线" else "等待抖音连接"}"
        val newF = diff?.newFollowers?.size ?: 0
        val lostF = diff?.lostFollowers?.size ?: 0
        val net = newF - lostF

        root.addView(
            ctx.column().apply {
                background = ctx.gradient(Tokens.HERO_START, Tokens.HERO_END, 18)
                setPadding(ctx.dp(16), ctx.dp(16), ctx.dp(16), ctx.dp(16))
                layoutParams = ctx.lp(MATCH, WRAP, top = 12)
                addView(
                    ctx.row().apply {
                        addView(View(ctx).apply { background = ctx.shape(Tokens.OK, 3) }, ctx.lp(6, 6, right = 6))
                        addView(ctx.text(label, 11.5f, Tokens.ON_HERO_DIM))
                    },
                )
                addView(
                    ctx.row().apply {
                        gravity = Gravity.BOTTOM
                        addView(bigStat(target.following.size, "关注"), ctx.lp(0, WRAP, 1f))
                        addView(bigStat(target.followers.size, "粉丝"), ctx.lp(0, WRAP, 1f))
                        addView(bigStat(mutual, "互关"), ctx.lp(0, WRAP, 1f))
                    },
                    ctx.lp(MATCH, WRAP, top = 12),
                )
                addView(
                    ctx.row().apply {
                        addView(heroStat("净变化", signed(net)), ctx.lp(WRAP, WRAP, right = 16))
                        addView(heroStat("掉粉", if (lostF > 0) "-$lostF" else "0"), ctx.lp(WRAP, WRAP, right = 16))
                        addView(heroStat("新增", if (newF > 0) "+$newF" else "0"))
                    },
                    ctx.lp(MATCH, WRAP, top = 10),
                )
                addView(
                    ctx.text("每天一份，保留 30 份 · 下次打开抖音自动采集", 11f, Tokens.ON_HERO_FAINT),
                    ctx.lp(MATCH, WRAP, top = 10),
                )
            },
        )
    }

    private fun bigStat(count: Int, label: String): LinearLayout =
        ctx.row().apply {
            gravity = Gravity.BOTTOM
            addView(ctx.text("$count", 26f, Tokens.ON_HERO, bold = true))
            addView(ctx.text(label, 11f, Tokens.ON_HERO_DIM), ctx.lp(WRAP, WRAP, left = 4, bottom = 3))
        }

    private fun heroStat(label: String, value: String): LinearLayout =
        ctx.row().apply {
            addView(ctx.text("$label ", 11.5f, Tokens.ON_HERO_DIM))
            addView(ctx.text(value, 11.5f, Tokens.ON_HERO, bold = true))
        }

    private fun renderCompareHeader(
        root: LinearLayout,
        base: RelationSnapshot?,
        target: RelationSnapshot,
        seqOf: Map<String, Int>,
        history: List<RelationSnapshot>,
    ) {
        val title =
            if (base != null) {
                "对比 #${seqOf[base.sortKey()]} ${stamp(base)} → #${seqOf[target.sortKey()]} ${stamp(target)}"
            } else {
                "基线 #${seqOf[target.sortKey()]} ${stamp(target)}"
            }
        root.addView(
            ctx.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dp(4), ctx.dp(18), ctx.dp(0), ctx.dp(4))
                addView(
                    ctx.text(title, Tokens.T_SECTION, Tokens.INK_DIM, bold = true).apply {
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    ctx.lp(0, WRAP, 1f),
                )
                addView(ctx.textAction("选择对比", Tokens.ACCENT) { pickBase(history, target, seqOf) })
            },
        )
    }

    private fun pickBase(history: List<RelationSnapshot>, target: RelationSnapshot, seqOf: Map<String, Int>) {
        val candidates = history.filter { it.sortKey() != target.sortKey() }
        if (candidates.isEmpty()) {
            ctx.tip("只有这一份快照，暂无可对比的基准")
            return
        }
        val labels = ArrayList<String>()
        labels.add("自动（上一份完整快照）")
        candidates.forEach { s ->
            labels.add("#${seqOf[s.sortKey()]}  ${stamp(s)} · 关注 ${s.following.size} / 粉丝 ${s.followers.size}")
        }
        ctx.pick("选择基准快照（对比 #${seqOf[target.sortKey()]}）", labels) { index ->
            baseKey = if (index <= 0) null else candidates[index - 1].sortKey()
            refresh()
        }
    }

    private fun renderCompareChips(root: LinearLayout, diff: RelationDiff) {
        root.addView(
            ctx.card(pad = 12).apply {
                val items =
                    listOf(
                        Triple("新增关注 +${diff.newFollowing.size}", Tokens.OK, Tokens.OK_SOFT),
                        Triple("取关 -${diff.lostFollowing.size}", Tokens.MUTED, Tokens.MUTED_SOFT),
                        Triple("新增粉丝 +${diff.newFollowers.size}", Tokens.INFO, Tokens.INFO_SOFT),
                        Triple("掉粉 -${diff.lostFollowers.size}", Tokens.DANGER, Tokens.DANGER_SOFT),
                    )
                items.chunked(2).forEachIndexed { rowIndex, pair ->
                    addView(
                        ctx.row().apply {
                            pair.forEach { (label, fg, bg) ->
                                addView(
                                    ctx.badge(label, fg, bg).apply {
                                        setPadding(ctx.dp(9), ctx.dp(5), ctx.dp(9), ctx.dp(5))
                                    },
                                    ctx.lp(WRAP, WRAP, right = 6),
                                )
                            }
                        },
                        ctx.lp(MATCH, WRAP, top = if (rowIndex == 0) 0 else 6),
                    )
                }
            },
        )
    }

    private fun renderGroup(
        root: LinearLayout,
        title: String,
        users: List<RelationUser>,
        fg: Int,
        bg: Int,
    ) {
        if (users.isEmpty()) return
        root.addView(ctx.sectionLabel("$title · ${users.size}"))
        root.addView(
            ctx.card(pad = 4).apply {
                users.take(50).forEachIndexed { index, u ->
                    if (index > 0) addView(ctx.divider())
                    val name = u.nickname.ifBlank { u.uid }
                    val handle = u.uniqueId.ifBlank { u.uid }
                    addView(
                        ctx.row().apply {
                            setPadding(ctx.dp(4), ctx.dp(10), ctx.dp(4), ctx.dp(10))
                            addView(
                                ctx.text(name.take(1), 13f, Tokens.ACCENT, bold = true).apply {
                                    gravity = Gravity.CENTER
                                    background = ctx.shape(Tokens.ACCENT_SOFT, 11)
                                },
                                ctx.lp(38, 38, right = 10),
                            )
                            addView(
                                ctx.column().apply {
                                    addView(
                                        ctx.text(name, 14f, Tokens.INK, bold = true).apply {
                                            maxLines = 1
                                            ellipsize = TextUtils.TruncateAt.END
                                        },
                                    )
                                    addView(
                                        ctx.text("@$handle", 11.5f, Tokens.INK_DIM).apply {
                                            maxLines = 1
                                            ellipsize = TextUtils.TruncateAt.END
                                        },
                                        ctx.lp(MATCH, WRAP, top = 2),
                                    )
                                },
                                ctx.lp(0, WRAP, 1f, right = 8),
                            )
                            addView(ctx.badge(title, fg, bg), ctx.lp(WRAP, WRAP))
                        },
                    )
                }
                if (users.size > 50) {
                    addView(ctx.divider())
                    addView(
                        ctx.text("…等共 ${users.size} 个", 12f, Tokens.INK_DIM)
                            .apply { setPadding(ctx.dp(4), ctx.dp(9), ctx.dp(4), ctx.dp(9)) },
                    )
                }
            },
        )
    }

    private fun renderHistory(
        root: LinearLayout,
        history: List<RelationSnapshot>,
        target: RelationSnapshot,
        seqOf: Map<String, Int>,
    ) {
        root.addView(ctx.sectionLabel("快照 · ${history.size} 份"))
        root.addView(
            ctx.card(pad = 4).apply {
                history.reversed().forEachIndexed { index, s ->
                    if (index > 0) addView(ctx.divider())
                    val on = s.sortKey() == target.sortKey()
                    val seq = seqOf[s.sortKey()] ?: 0
                    addView(
                        ctx.row().apply {
                            setPadding(ctx.dp(6), ctx.dp(10), ctx.dp(6), ctx.dp(10))
                            if (on) background = ctx.shape(Tokens.ACCENT_SOFT, 10)
                            addView(
                                ctx.text("#$seq", 12.5f, if (on) Tokens.ACCENT else Tokens.INK_DIM, bold = true).apply {
                                    gravity = Gravity.CENTER
                                },
                                ctx.lp(32, WRAP),
                            )
                            addView(
                                ctx.column().apply {
                                    addView(
                                        ctx.text(stamp(s), 14f, Tokens.INK, bold = true),
                                        ctx.lp(MATCH, WRAP),
                                    )
                                    addView(
                                        ctx.text("关注 ${s.following.size} · 粉丝 ${s.followers.size}", 11.5f, Tokens.INK_DIM),
                                        ctx.lp(MATCH, WRAP, top = 2),
                                    )
                                },
                                ctx.lp(0, WRAP, 1f, right = 8),
                            )
                            if (on) addView(ctx.badge("当前", Tokens.ACCENT, Tokens.ACCENT_SOFT), ctx.lp(WRAP, WRAP, right = 4))
                            if (s.complete) {
                                addView(ctx.badge("完整", Tokens.OK, Tokens.OK_SOFT), ctx.lp(WRAP, WRAP))
                            } else {
                                addView(ctx.badge("不完整", Tokens.MUTED, Tokens.MUTED_SOFT), ctx.lp(WRAP, WRAP))
                            }
                            isClickable = true
                            setOnClickListener {
                                targetKey = s.sortKey()
                                baseKey = null
                                refresh()
                            }
                        },
                    )
                }
            },
        )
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

    private fun signed(n: Int): String = if (n > 0) "+$n" else n.toString()
}
