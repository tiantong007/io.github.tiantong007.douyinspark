package com.tiantong.spark.app.ui.v2.screen

import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.ui.v2.comp.badge
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.emptyState
import com.tiantong.spark.app.ui.v2.comp.miniButton
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.rounded
import com.tiantong.spark.app.ui.v2.comp.sectionLabel
import com.tiantong.spark.app.ui.v2.comp.switchChip
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens

class PetScreen(private val shell: Shell) : PageView {

    private data class PetTask(val name: String, val reward: Int, val done: Boolean)

    private val context = shell.context
    private val state = shell.state
    private var rootView: LinearLayout? = null
    private var tab = "feed"
    private var autoFeed = false
    private var autoTask = false
    private var firstFood = 0
    private var backupFood = 1
    private val foods = listOf("苹果", "香蕉", "蛋糕", "小饼干")
    private val tasks =
        listOf(
            PetTask("每日互发消息", 5, true),
            PetTask("当天发 10 条消息", 10, false),
            PetTask("互相分享 3 个视频", 8, false),
        )
    private val taskSel = booleanArrayOf(true, true, true)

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
        root.addView(tabRow())
        root.addView(if (tab == "feed") feedCard() else taskCard())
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
                "等级/亲密度来自宿主宠物缓存 Closeness；喂养/任务为原型界面，食物、任务与一键操作待接入宿主接口。",
                11.5f,
                Tokens.INK_FAINT,
            ).apply { setPadding(context.dp(4), context.dp(12), context.dp(4), 0) },
        )
    }

    private fun tabRow(): View =
        context.row().apply {
            setPadding(0, context.dp(12), 0, 0)
            addView(
                tabButton("🍽 喂养", tab == "feed") {
                    tab = "feed"
                    refresh()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(
                tabButton("🔥 赚火星任务", tab == "task") {
                    tab = "task"
                    refresh()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = context.dp(8)
                },
            )
        }

    private fun tabButton(label: String, on: Boolean, onClick: () -> Unit): TextView =
        context.text(label, 13f, if (on) 0xFFFFFFFF.toInt() else Tokens.INK_DIM, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, context.dp(9), 0, context.dp(9))
            rounded(if (on) Tokens.ACCENT else Tokens.SURFACE_SUNK, 12)
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun feedCard(): View =
        context.card().apply {
            addView(context.text("🍽 喂养", Tokens.T_TITLE, Tokens.INK, bold = true))
            addView(
                context.text("对全部正常精灵各喂一次；首选食物不行时用备选食物。", 12f, Tokens.INK_DIM)
                    .apply { setPadding(0, context.dp(4), 0, 0) },
            )
            addView(
                foodRow("首选食物", firstFood) {
                    firstFood = (firstFood + 1) % foods.size
                    refresh()
                },
            )
            addView(
                foodRow("备选食物", backupFood) {
                    backupFood = (backupFood + 1) % foods.size
                    refresh()
                },
            )
            addView(
                context.row().apply {
                    setPadding(0, context.dp(10), 0, 0)
                    addView(
                        context.miniButton("一键喂养", primary = true) {
                            shell.say("（预览）一键喂养：首选 ${foods[firstFood]}，备选 ${foods[backupFood]}")
                        },
                    )
                },
            )
            addView(
                toggleRow("自动喂食", "每天第一次打开抖音时给正常精灵喂一次", autoFeed) {
                    autoFeed = it
                    refresh()
                },
            )
        }

    private fun foodRow(label: String, index: Int, onClick: () -> Unit): View =
        context.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(10), 0, 0)
            addView(
                context.text(label, 13f, Tokens.INK),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(
                context.text("${foods[index]} ▾", 13f, Tokens.INK, bold = true).apply {
                    setPadding(context.dp(12), context.dp(7), context.dp(12), context.dp(7))
                    rounded(Tokens.SURFACE_SUNK, 10)
                    isClickable = true
                    setOnClickListener { onClick() }
                },
            )
        }

    private fun taskCard(): View =
        context.card().apply {
            addView(context.text("🔥 赚火星任务 · ${tasks.size}", Tokens.T_TITLE, Tokens.INK, bold = true))
            addView(
                context.text("勾选要自动完成的任务；一键完成只做勾选的未完成任务", 12f, Tokens.INK_DIM)
                    .apply { setPadding(0, context.dp(4), 0, 0) },
            )
            tasks.forEachIndexed { index, task ->
                addView(
                    context.row().apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, context.dp(10), 0, 0)
                        addView(
                            CheckBox(context).apply {
                                isChecked = taskSel[index]
                                setOnCheckedChangeListener { _, checked -> taskSel[index] = checked }
                            },
                        )
                        addView(
                            context.column().apply {
                                addView(context.text(task.name, 14f, Tokens.INK, bold = true))
                                addView(
                                    context.text("奖励 火星 +${task.reward}", 11.5f, Tokens.INK_DIM)
                                        .apply { setPadding(0, context.dp(2), 0, 0) },
                                )
                            },
                            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                        )
                        if (task.done) {
                            addView(context.badge("已完成", Tokens.OK, Tokens.OK_SOFT))
                        } else {
                            addView(context.badge("待完成", Tokens.WARN, Tokens.WARN_SOFT))
                        }
                    },
                )
            }
            val pending = tasks.indices.count { taskSel[it] && !tasks[it].done }
            addView(
                context.row().apply {
                    setPadding(0, context.dp(10), 0, 0)
                    addView(
                        context.miniButton("一键完成（$pending）", primary = true) {
                            shell.say("（预览）一键完成 $pending 个任务")
                        },
                    )
                },
            )
            addView(
                toggleRow("自动做任务", "每天第一次打开抖音时完成勾选的未完成任务", autoTask) {
                    autoTask = it
                    refresh()
                },
            )
        }

    private fun toggleRow(title: String, sub: String, on: Boolean, onToggle: (Boolean) -> Unit): View =
        context.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(12), 0, 0)
            addView(
                context.column().apply {
                    addView(context.text(title, 14f, Tokens.INK, bold = true))
                    addView(
                        context.text(sub, 11.5f, Tokens.INK_DIM).apply { setPadding(0, context.dp(2), 0, 0) },
                    )
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(context.switchChip(on, { onToggle(it) }))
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
