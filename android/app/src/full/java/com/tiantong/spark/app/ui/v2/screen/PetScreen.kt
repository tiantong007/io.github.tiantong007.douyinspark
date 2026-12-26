package com.tiantong.spark.app.ui.v2.screen

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.config.SparkConfig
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
import com.tiantong.spark.core.TimeFmt
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

class PetScreen(private val shell: Shell) : PageView {

    private val context = shell.context
    private val state = shell.state
    private var rootView: LinearLayout? = null
    private var tab = "feed"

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
        val cfg = state.config
        val petState = parseState(cfg.petStateJson)
        val pets = petState?.optJSONArray("pets") ?: JSONArray()
        root.addView(headerCard(cfg, petState))
        if (pets.length() == 0) {
            root.addView(
                context.emptyState(
                    Tokens.Icon.FIRE,
                    "还没有精灵缓存",
                    "在抖音打开一次精灵页，或点「刷新」请求宿主同步。",
                ),
            )
            root.addView(footer())
            return
        }
        root.addView(tabRow())
        when (tab) {
            "closeness" -> root.addView(closenessCard(cfg, petState))
            "task" -> root.addView(taskCard(cfg, petState))
            else -> root.addView(feedCard(cfg, petState))
        }
        renderPets(root, pets)
        root.addView(footer())
    }

    private fun headerCard(cfg: SparkConfig, petState: JSONObject?): View =
        context.card().apply {
            addView(context.text("精灵自动化", Tokens.T_TITLE, Tokens.INK, bold = true))
            val balance = petState?.optInt("sparkBalance", -1) ?: -1
            val closeness = petState?.optInt("closeness", -1) ?: -1
            val level = petState?.optInt("levelNum", -1) ?: -1
            addView(
                context.text(
                    "火星余额 ${if (balance >= 0) balance else "—"} · 亲密度 ${if (closeness >= 0) closeness else "—"} · 等级 ${if (level > 0) "Lv.$level" else "—"}",
                    13f,
                    Tokens.INK,
                ).apply { setPadding(0, context.dp(6), 0, 0) },
            )
            val updated = petState?.optLong("updatedAt", 0L) ?: 0L
            if (updated > 0) {
                addView(
                    context.text(
                        "缓存时间 ${TimeFmt.fmt("MM-dd HH:mm", Date(updated))}",
                        11.5f,
                        Tokens.INK_DIM,
                    ).apply { setPadding(0, context.dp(3), 0, 0) },
                )
            }
            if (cfg.petLastResult.isNotBlank()) {
                addView(
                    context.text("最近结果：${cfg.petLastResult}", 11.5f, Tokens.INK_DIM)
                        .apply { setPadding(0, context.dp(3), 0, 0) },
                )
            }
            val error = petState?.optString("error").orEmpty()
            if (error.isNotBlank()) {
                addView(
                    context.text("错误：$error", 11.5f, Tokens.DANGER)
                        .apply { setPadding(0, context.dp(3), 0, 0) },
                )
            }
            addView(
                context.row().apply {
                    setPadding(0, context.dp(10), 0, 0)
                    addView(
                        context.miniButton("刷新", primary = true) {
                            requestFlag("petRefreshRequested", "已请求宿主刷新精灵")
                        },
                    )
                    addView(
                        context.miniButton("一键喂养") {
                            requestFlag("petFeedRequested", "已请求宿主喂养精灵")
                        },
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { leftMargin = context.dp(8) },
                    )
                },
            )
            addView(
                toggleRow(
                    "自动喂食",
                    "每天首次打开抖音时，仅在服务端返回 price=0 时喂全部精灵",
                    cfg.petAutoFeed,
                ) { setFlag("petAutoFeed", it) },
            )
            addView(
                toggleRow(
                    "自动互动领取",
                    "每天一次：行为 102 先互动，再领取 is_claimable=true 的亲密度",
                    cfg.petAutoClaimCloseness,
                ) { setFlag("petAutoClaimCloseness", it) },
            )
            addView(
                toggleRow(
                    "自动同步任务",
                    "每天请求一次任务刷新；不会猜测提交任务",
                    cfg.petAutoTask,
                ) { setFlag("petAutoTask", it) },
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
                tabButton("💞 亲密度", tab == "closeness") {
                    tab = "closeness"
                    refresh()
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = context.dp(8)
                },
            )
            addView(
                tabButton("🔥 任务", tab == "task") {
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

    private fun feedCard(cfg: SparkConfig, petState: JSONObject?): View =
        context.card().apply {
            addView(context.text("🍽 喂养", Tokens.T_TITLE, Tokens.INK, bold = true))
            val food = petState?.optJSONObject("food")
            if (food == null || food.optInt("food_id", 0) <= 0) {
                addView(
                    context.text("暂无食物缓存，请先点「刷新」。", 12f, Tokens.INK_DIM)
                        .apply { setPadding(0, context.dp(5), 0, 0) },
                )
            } else {
                val foodName = foodName(food)
                val label = food.optString("label")
                val price = food.optInt("price", -1)
                val stateText =
                    when {
                        price == 0 -> label.ifBlank { "当前可免费喂养" }
                        price > 0 -> "当前需 $price 火星，今日免费资格不可用"
                        else -> "价格未知，不会自动喂养"
                    }
                val closeness = food.optInt("closeness", -1)
                addView(
                    context.text(
                        "$foodName · $stateText · price=$price · 亲密度 ${if (closeness >= 0) "+$closeness" else "—"}",
                        12f,
                        if (price == 0) Tokens.INK_DIM else Tokens.DANGER,
                    ).apply { setPadding(0, context.dp(5), 0, 0) },
                )
            }
            addView(
                context.text(
                    "服务端把当日免费资格折算到顶层 price。只有 price=0 才调用 BatchFeed；price>0 会跳过，不会自动消耗火星。",
                    11.5f,
                    Tokens.INK_DIM,
                ).apply { setPadding(0, context.dp(6), 0, 0) },
            )
            addView(
                context.row().apply {
                    setPadding(0, context.dp(10), 0, 0)
                    addView(
                        context.miniButton("立即喂养", primary = true) {
                            requestFlag("petFeedRequested", "已请求宿主喂养精灵")
                        },
                    )
                },
            )
            if (cfg.petAutoFeed) {
                addView(
                    context.text("自动喂食已开启：每天首次回到抖音时执行一次。", 11.5f, Tokens.OK)
                        .apply { setPadding(0, context.dp(6), 0, 0) },
                )
            }
        }

    private fun closenessCard(cfg: SparkConfig, petState: JSONObject?): View =
        context.card().apply {
            addView(context.text("💞 亲密度", Tokens.T_TITLE, Tokens.INK, bold = true))
            val total = petState?.optInt("closeness", -1) ?: -1
            val current = petState?.optInt("levelCurrent", -1) ?: -1
            val target = petState?.optInt("levelTarget", -1) ?: -1
            addView(
                context.text(
                    "总亲密度 ${if (total >= 0) total else "—"} · 当前等级进度 ${if (current >= 0) current else "—"}/${if (target >= 0) target else "—"}",
                    12f,
                    Tokens.INK_DIM,
                ).apply { setPadding(0, context.dp(5), 0, 0) },
            )
            val behaviors = petState?.optJSONArray("behaviorCloseness")
            if (behaviors == null || behaviors.length() == 0) {
                addView(
                    context.text("暂无行为亲密度缓存，请先点「刷新」。", 12f, Tokens.INK_DIM)
                        .apply { setPadding(0, context.dp(8), 0, 0) },
                )
            } else {
                for (index in 0 until behaviors.length()) {
                    val item = behaviors.optJSONObject(index) ?: continue
                    if (index > 0) addView(context.divider())
                    addView(behaviorRow(item))
                }
            }
            addView(
                context.row().apply {
                    setPadding(0, context.dp(10), 0, 0)
                    addView(
                        context.miniButton("互动并领取", primary = true) {
                            requestFlag("petClosenessRequested", "已请求宿主互动并领取亲密度")
                        },
                    )
                },
            )
            addView(
                context.text(
                    "行为 102 仅在存在且不可领取时先调用 interact；随后只领取 is_claimable=true 的项，重复领取/不可领取会明确报错。",
                    11.5f,
                    Tokens.INK_DIM,
                ).apply { setPadding(0, context.dp(6), 0, 0) },
            )
            if (cfg.petAutoClaimCloseness) {
                addView(
                    context.text("自动互动领取已开启：每天执行一次。", 11.5f, Tokens.OK)
                        .apply { setPadding(0, context.dp(6), 0, 0) },
                )
            }
        }

    private fun behaviorRow(item: JSONObject): View =
        context.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(8), 0, context.dp(8))
            addView(
                context.column().apply {
                    addView(
                        context.text(
                            item.optString("behavior_name").ifBlank { "行为 ${item.optInt("behavior_id")}" },
                            13.5f,
                            Tokens.INK,
                            bold = true,
                        ),
                    )
                    addView(
                        context.text(
                            "behavior_id=${item.optInt("behavior_id")} · 奖励亲密度 +${item.optInt("amount")}",
                            11.5f,
                            Tokens.INK_DIM,
                        ).apply { setPadding(0, context.dp(2), 0, 0) },
                    )
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            when {
                item.optBoolean("is_claimable") ->
                    addView(context.badge("可领取", Tokens.OK, Tokens.OK_SOFT))
                item.optLong("reward_ts", 0L) > 0L ->
                    addView(context.badge("已领取", Tokens.MUTED, Tokens.MUTED_SOFT))
                else ->
                    addView(context.badge("未达成", Tokens.WARN, Tokens.WARN_SOFT))
            }
        }

    private fun taskCard(cfg: SparkConfig, petState: JSONObject?): View =
        context.card().apply {
            addView(context.text("🔥 任务", Tokens.T_TITLE, Tokens.INK, bold = true))
            val tasks = petState?.opt("tasks") as? JSONArray
            if (tasks == null || tasks.length() == 0) {
                addView(
                    context.text("暂无任务缓存。点「刷新任务」后由宿主事件回填。", 12f, Tokens.INK_DIM)
                        .apply { setPadding(0, context.dp(5), 0, 0) },
                )
            } else {
                for (index in 0 until tasks.length()) {
                    val task = tasks.optJSONObject(index) ?: continue
                    if (index > 0) addView(context.divider())
                    addView(taskRow(task))
                }
            }
            addView(
                context.row().apply {
                    setPadding(0, context.dp(10), 0, 0)
                    addView(
                        context.miniButton("刷新任务", primary = true) {
                            requestFlag("petRefreshRequested", "已请求宿主同步任务")
                        },
                    )
                },
            )
            addView(
                context.text(
                    "任务列表来自宿主事件 im_streak_achieve_data_update。任务提交需先 x.open，且 reward claim 的 source/source_id 语义尚未确认，当前不会自动完成或猜字段。",
                    11.5f,
                    Tokens.INK_DIM,
                ).apply { setPadding(0, context.dp(6), 0, 0) },
            )
            if (cfg.petAutoTask) {
                addView(
                    context.text("自动同步任务已开启：每天只请求刷新任务列表。", 11.5f, Tokens.OK)
                        .apply { setPadding(0, context.dp(6), 0, 0) },
                )
            }
        }

    private fun taskRow(task: JSONObject): View =
        context.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(8), 0, context.dp(8))
            addView(
                context.column().apply {
                    addView(context.text(taskTitle(task), 13.5f, Tokens.INK, bold = true))
                    val interaction = task.optJSONObject("button_config")?.optJSONObject("interaction")
                    val type = interaction?.optInt("type", 0) ?: 0
                    addView(
                        context.text(
                            "task_id=${task.optString("task_id")} · interaction=${interactionTypeName(type)}",
                            11.5f,
                            Tokens.INK_DIM,
                        ).apply { setPadding(0, context.dp(2), 0, 0) },
                    )
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(taskStatusBadge(task.optInt("status", 0)))
        }

    private fun taskTitle(task: JSONObject): String {
        val title = task.opt("title")
        val text =
            when (title) {
                is JSONObject -> title.optString("text").ifBlank { title.optString("content") }
                is String -> title
                else -> ""
            }
        return text.ifBlank { "任务 ${task.optString("task_id")}" }
    }

    private fun interactionTypeName(type: Int): String =
        when (type) {
            0 -> "Default"
            1 -> "Schema"
            2 -> "Fe"
            3 -> "Mix"
            4 -> "ClaimReward"
            5 -> "CloseAndOpenSchema"
            6 -> "FinishAndRemove"
            7 -> "DAY_PUBLISH"
            8 -> "InviteAndClose"
            9 -> "CALL_JSB"
            else -> "Unknown($type)"
        }

    private fun taskStatusBadge(status: Int): View =
        when (status) {
            1 -> context.badge("待完成", Tokens.WARN, Tokens.WARN_SOFT)
            2 -> context.badge("可领取", Tokens.OK, Tokens.OK_SOFT)
            3 -> context.badge("已完成", Tokens.MUTED, Tokens.MUTED_SOFT)
            else -> context.badge("未知", Tokens.MUTED, Tokens.MUTED_SOFT)
        }

    private fun renderPets(root: LinearLayout, pets: JSONArray) {
        root.addView(context.sectionLabel("精灵 · ${pets.length()}"))
        root.addView(
            context.card().apply {
                for (index in 0 until pets.length()) {
                    val pet = pets.optJSONObject(index) ?: continue
                    if (index > 0) addView(context.divider())
                    addView(petRow(pet))
                }
            },
        )
    }

    private fun petRow(pet: JSONObject): View =
        context.row().apply {
            setPadding(0, context.dp(9), 0, context.dp(9))
            gravity = Gravity.CENTER_VERTICAL
            addView(context.text("🐾", 17f, Tokens.INK))
            addView(
                context.column().apply {
                    setPadding(context.dp(10), 0, 0, 0)
                    addView(
                        context.text(
                            "${pet.optString("name").ifBlank { "未命名好友" }} · ${pet.optString("petName").ifBlank { "精灵" }}",
                            14f,
                            Tokens.INK,
                            bold = true,
                        ),
                    )
                    addView(
                        context.text(
                            "Lv.${pet.optInt("level")} · 火星 ${pet.optInt("totalSpark")} · 余额 ${pet.optInt("balanceSpark")} · 下级目标 ${pet.optInt("levelTargetSpark")}",
                            12f,
                            Tokens.INK_DIM,
                        ).apply { setPadding(0, context.dp(2), 0, 0) },
                    )
                    addView(
                        context.text(
                            "short=${pet.optString("conversationShortId")}",
                            10.5f,
                            Tokens.INK_FAINT,
                        ).apply { setPadding(0, context.dp(2), 0, 0) },
                    )
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
        }

    private fun footer(): View =
        context.text(
            "lite 版不包含本页；full 版由宿主进程通过 XBridge 网络依赖执行，不新增 dymcp 工具。",
            11.5f,
            Tokens.INK_FAINT,
        ).apply { setPadding(context.dp(4), context.dp(12), context.dp(4), 0) }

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

    private fun requestFlag(key: String, message: String) {
        val ok = ConfigClient.petUpdate(context, JSONObject().put(key, true))
        shell.say(if (ok) message else "写入精灵请求失败")
        shell.rebuild()
    }

    private fun setFlag(key: String, value: Boolean) {
        val ok = ConfigClient.petUpdate(context, JSONObject().put(key, value))
        if (!ok) shell.say("写入精灵配置失败")
        shell.rebuild()
    }

    private fun parseState(text: String): JSONObject? =
        if (text.isBlank()) null else runCatching { JSONObject(text) }.getOrNull()

    private fun foodName(food: JSONObject): String {
        val cfg = runCatching { JSONObject(food.optString("cfg")) }.getOrNull()
        return cfg?.optString("foodName").orEmpty().ifBlank {
            food.optString("food_name").ifBlank {
                food.optString("name").ifBlank { "未命名食物" }
            }
        }
    }
}
