package com.tiantong.spark.app.ui.v2.screen

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.ui.v2.comp.badge
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.emptyState
import com.tiantong.spark.app.ui.v2.comp.miniButton
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.sectionLabel
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens

class PetScreen(private val shell: Shell) : PageView {

    private val context = shell.context
    private val state = shell.state
    private var rootView: LinearLayout? = null

    override fun root(): View {
        val view = rootView ?: context.column().also { rootView = it }
        fill(view)
        return view
    }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val pets = state.config.snapshots.filter { it.petElf }
        if (pets.isEmpty()) {
            root.addView(context.sectionLabel("精灵 · 0"))
            root.addView(
                context.emptyState(
                    Tokens.Icon.FIRE,
                    "还没有精灵",
                    "和好友连续互动点亮火花后，可在抖音里邀请合养",
                ),
            )
            return
        }
        val normal = pets.filter { it.hasSpark && it.state != 3 }
        val relight = pets.filter { it.hasSpark && it.state == 3 }
        val expired = pets.filter { !it.hasSpark }
        root.addView(
            context.card().apply {
                addView(context.text("有精灵 ${pets.size}", Tokens.T_TITLE, Tokens.INK, bold = true))
                addView(
                    context.text(
                        "正常 ${normal.size} · 重燃中 ${relight.size} · 过期 ${expired.size}",
                        12f,
                        Tokens.INK_DIM,
                    ).apply { setPadding(0, context.dp(4), 0, 0) },
                )
            },
        )
        root.addView(
            context.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(context.dp(4), context.dp(18), context.dp(4), context.dp(8))
                addView(
                    context.text("精灵 · ${pets.size}", Tokens.T_SECTION, Tokens.INK_DIM, bold = true),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(context.miniButton("手动刷新", primary = true) { shell.refreshFromHost() })
            },
        )
        addGroup(root, "正常精灵", normal, false)
        addGroup(root, "重燃中", relight, false)
        addGroup(root, "过期精灵", expired, true)
        root.addView(
            context.text(
                "等级/亲密度来自宿主宠物缓存 Closeness；一键喂养、赚火星任务、喂食尚未接入原生；过期精灵（无火花）不参与一键操作。",
                11.5f,
                Tokens.INK_FAINT,
            ).apply { setPadding(context.dp(4), context.dp(12), context.dp(4), 0) },
        )
    }

    private fun addGroup(
        root: LinearLayout,
        title: String,
        items: List<ConversationSnapshot>,
        expired: Boolean,
    ) {
        if (items.isEmpty()) return
        root.addView(context.sectionLabel("$title · ${items.size}"))
        root.addView(
            context.card().apply {
                items.forEachIndexed { index, snapshot ->
                    if (index > 0) addView(context.divider())
                    addView(petRow(snapshot, expired))
                }
            },
        )
    }

    private fun petRow(snapshot: ConversationSnapshot, expired: Boolean): View =
        context.row().apply {
            setPadding(0, context.dp(9), 0, context.dp(9))
            gravity = Gravity.CENTER_VERTICAL
            addView(context.text("🐾", 17f, if (expired) Tokens.INK_FAINT else Tokens.INK))
            addView(
                context.column().apply {
                    setPadding(context.dp(10), 0, 0, 0)
                    addView(
                        context.text(
                            snapshot.displayName,
                            14.5f,
                            if (expired) Tokens.INK_DIM else Tokens.INK,
                            bold = true,
                        ),
                    )
                    val closenessText =
                        if (snapshot.petLevel > 0) {
                            "Lv.${snapshot.petLevel} · 亲密度 ${snapshot.petCloseness}/${snapshot.petClosenessTarget}"
                        } else {
                            "等级 — · 亲密度 —"
                        }
                    val sparkText = if (snapshot.hasSpark) "火花 ${snapshot.days} 天" else "无火花"
                    addView(
                        context.text("$sparkText · $closenessText", 12f, Tokens.INK_DIM)
                            .apply { setPadding(0, context.dp(2), 0, 0) },
                    )
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(stateBadge(snapshot))
        }

    private fun stateBadge(snapshot: ConversationSnapshot): View {
        val sent = state.sentToday(snapshot.conversationId)
        return when {
            !snapshot.hasSpark -> context.badge("已过期", Tokens.MUTED, Tokens.MUTED_SOFT)
            snapshot.state == 1 -> context.badge("已燃", Tokens.OK, Tokens.OK_SOFT)
            snapshot.state == 3 ->
                context.badge(
                    if (snapshot.expireText.isNotBlank()) snapshot.expireText else "重燃中",
                    Tokens.DANGER,
                    Tokens.DANGER_SOFT,
                )
            sent -> context.badge("待互动", Tokens.WARN, Tokens.WARN_SOFT)
            else -> context.badge("待发", Tokens.WARN, Tokens.WARN_SOFT)
        }
    }
}
