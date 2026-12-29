package com.tiantong.spark.app.ui.v2.screen

import android.view.Gravity
import android.view.View
import android.widget.ScrollView
import com.tiantong.spark.R
import com.tiantong.spark.app.config.PetRunRecord
import com.tiantong.spark.app.config.PetRunRecord.Outcome
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import com.tiantong.spark.core.TimeFmt
import java.util.Date

internal fun Shell.openPetHistory() {
    state.reload()
    val cfg = state.config
    val sources = listOf(null) + PetRunRecord.Source.values()
    val filters = sources.map { it?.label ?: "全部" }
    val sheet = Sheet.open(activity, "运行记录", "当前账号最近 ${PetRunRecord.LIMIT} 条 · 按开始时间倒序") {}
    val body = sheet.body
    val today = TimeFmt.fmt("yyyy-MM-dd")
    val pageSize = 20
    fun draw(filter: Int, limit: Int) {
        body.removeAllViews()
        body.addView(context.chips(filters, filter) { draw(it, pageSize) }, context.lp(MATCH, WRAP, bottom = 6))
        val source = sources[filter]
        val runs = cfg.petRuns.filter { source == null || source == it.source }
        val shown = runs.take(limit)
        val days = shown.groupBy { TimeFmt.fmt("yyyy-MM-dd", Date(it.at)) }
        for ((date, events) in days) {
            val day = if (date == today) "今天 · $date" else date
            body.addView(context.text(day, 13f, Tokens.INK_DIM, true), context.lp(MATCH, WRAP, top = 12, bottom = 10))
            for ((index, event) in events.withIndex()) {
                val (ink, tint) = when (event.outcome) {
                    Outcome.SUCCESS -> Tokens.MINT to Tokens.OK_SOFT
                    Outcome.FAILED -> Tokens.NEGATIVE to Tokens.DANGER_SOFT
                    Outcome.PARTIAL, Outcome.WAITING -> Tokens.STATUS_WAIT to Tokens.WARN_SOFT
                    Outcome.SKIPPED -> Tokens.INK_DIM to Tokens.SURFACE_SUNK
                }
                body.addView(context.row().apply {
                    gravity = Gravity.TOP
                    addView(context.column().apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        addView(View(context).apply { rounded(ink, Tokens.R_PILL) }, context.lp(8, 8, top = 7))
                        if (index != events.lastIndex) addView(context.divider(Tokens.SEG_BG), context.lp(2, 0, 1f, top = 4))
                    }, context.lp(12, MATCH, right = 10))
                    addView(context.column().apply {
                        addView(context.row().apply {
                            addView(context.text(TimeFmt.fmt("HH:mm:ss", Date(event.at)), 12f, Tokens.INK_DIM))
                            addView(context.text(event.source.label, 12f, Tokens.INK_DIM), context.lp(0, WRAP, 1f, left = 8))
                            addView(context.badge(event.outcome.label, ink, tint))
                        })
                        addView(context.text(event.title, 15f, Tokens.INK, true), context.lp(MATCH, WRAP, top = 4))
                        addView(context.text(event.scope, 12f, Tokens.INK_DIM), context.lp(MATCH, WRAP, top = 2))
                        addView(context.text(event.detail, 13f, Tokens.CONTROL_INK), context.lp(MATCH, WRAP, top = 5, bottom = 16))
                    }, context.lp(0, WRAP, 1f))
                }, context.lp(MATCH, WRAP))
            }
        }
        if (runs.size > limit) {
            body.addView(context.ghostButton("查看更多（剩余 ${runs.size - limit} 条）") {
                val parent = body.parent as? ScrollView
                val y = parent?.scrollY ?: 0
                draw(filter, limit + pageSize)
                parent?.post { parent.scrollTo(0, y) }
            }, context.lp(MATCH, WRAP))
        }
        if (runs.isEmpty()) {
            body.addView(context.emptyState(R.drawable.line_history, "暂无${source?.label.orEmpty()}运行记录",
                "刷新精灵、喂养或领取奖励后，可在这里查看结果。"))
        }
    }
    draw(0, pageSize)
}
