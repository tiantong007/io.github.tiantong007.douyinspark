package com.tiantong.spark.app.ui.v2.screen

import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import com.tiantong.spark.app.config.ConfigStore
import com.tiantong.spark.app.relation.RelationDiffEngine
import com.tiantong.spark.app.relation.RelationSnapshotStore
import com.tiantong.spark.app.relation.RelationUser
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

class RelationScreen(private val shell: Shell) : PageView {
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
        val history = RelationSnapshotStore.load(ctx).sortedBy { it.date }
        val latest = history.lastOrNull()
        val prev = if (history.size >= 2) history[history.size - 2] else null

        root.addView(
            ctx.card().apply {
                addView(ctx.text("关系变化", Tokens.T_TITLE, Tokens.INK, bold = true))
                val sub =
                    if (latest == null) {
                        "尚无快照：默认每天采集一次（打开抖音自动采），也可点「立即采集」手动触发"
                    } else {
                        val at = if (latest.collectedAt.isBlank()) "" else " · 采集于 ${latest.collectedAt}"
                        "最近快照 ${latest.date}$at · 关注 ${latest.following.size} · 粉丝 ${latest.followers.size}"
                    }
                addView(ctx.text(sub, 12f, Tokens.INK_DIM).apply { setPadding(0, ctx.dp(4), 0, ctx.dp(4)) })
                addView(ctx.textAction("立即采集", Tokens.ACCENT) { requestCollect() })
                addView(ctx.textAction("刷新本地", Tokens.INK_DIM) { refresh() })
            },
        )

        if (latest == null) return

        if (prev != null) {
            val diff = RelationDiffEngine.diff(latest, prev)
            root.addView(ctx.sectionLabel("对比 ${prev.date}"))
            root.addView(
                ctx.card().apply {
                    addView(
                        ctx.text(
                            if (diff.isEmpty) "与上一份快照相比没有变化" else "与上一份快照相比有变化",
                            12f, Tokens.INK_DIM,
                        ),
                    )
                },
            )
            addChangeGroup(root, "新增关注", "+", diff.newFollowing, Tokens.OK)
            addChangeGroup(root, "取关", "-", diff.lostFollowing, Tokens.DANGER)
            addChangeGroup(root, "新增粉丝", "+", diff.newFollowers, Tokens.OK)
            addChangeGroup(root, "掉粉", "-", diff.lostFollowers, Tokens.DANGER)
        } else {
            root.addView(ctx.sectionLabel("基线"))
            root.addView(
                ctx.card().apply {
                    addView(ctx.text("已建立首份基线；下一次采集起可对比变化", 12f, Tokens.INK_DIM))
                },
            )
        }
    }

    private fun requestCollect() {
        ConfigStore.update(ctx) { it.copy(relationCollectRequested = true) }
        val launch = ctx.packageManager.getLaunchIntentForPackage("com.ss.android.ugc.aweme")
        if (launch == null) {
            shell.say("未检测到抖音")
            return
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(launch) }
            .onSuccess { shell.say("已请求采集，正在打开抖音…采集完成后回来「刷新本地」查看") }
            .onFailure { shell.say("打开抖音失败：${it.message}") }
    }

    private fun addChangeGroup(
        root: LinearLayout,
        title: String,
        sign: String,
        users: List<RelationUser>,
        color: Int,
    ) {
        if (users.isEmpty()) return
        root.addView(ctx.sectionLabel("$title · ${users.size}"))
        root.addView(
            ctx.card().apply {
                users.take(50).forEachIndexed { index, u ->
                    if (index > 0) addView(ctx.divider())
                    val name = u.nickname.ifBlank { u.uid }
                    addView(
                        ctx.text("$sign $name", 14f, color).apply {
                            setPadding(0, ctx.dp(9), 0, ctx.dp(9))
                        },
                    )
                }
                if (users.size > 50) {
                    addView(ctx.divider())
                    addView(
                        ctx.text("…等共 ${users.size} 个", 12f, Tokens.INK_DIM)
                            .apply { setPadding(0, ctx.dp(9), 0, ctx.dp(9)) },
                    )
                }
            },
        )
    }
}
