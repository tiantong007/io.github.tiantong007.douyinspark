package com.tiantong.spark.app.ui.v2.screen

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.config.PetRunRecord
import com.tiantong.spark.app.config.PetDailyPlan
import com.tiantong.spark.app.config.PetBonusPlan
import com.tiantong.spark.app.config.PetBonusTrigger
import com.tiantong.spark.app.config.PetReceipts
import com.tiantong.spark.app.config.PetRewardProgress
import com.tiantong.spark.app.config.PetRewardStatus
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.provider.PetPageRequest
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.PetPage
import com.tiantong.spark.app.ui.v2.state.PetProgress
import com.tiantong.spark.R
import android.widget.FrameLayout
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import com.tiantong.spark.core.TimeFmt
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Date

class PetScreen(private val shell: Shell) : PetPage {
    private val context = shell.context
    private val state = shell.state
    private var rootView: LinearLayout? = null
    private var tab = 2
    private var owner = ""
    private var busy = ""
    private var feedback = ""
    private var foodId = 0
    private var foodsExpanded = false
    private val selected = linkedSetOf<Int>()

    override fun root(): View = rootView ?: context.column().also { rootView = it }
    override fun refresh() { rootView?.let(::fill) }

    private fun JSONArray?.items(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val cfg = state.config
        val data = runCatching { JSONObject(cfg.petStateJson) }.getOrElse { JSONObject() }
        val pets = data.optJSONArray("pets").items()
        val pet = pets.firstOrNull { it.optString("conversationShortId") == owner }
            ?: pets.firstOrNull { it.optString("conversationShortId") == data.optString("selectedConversationShortId") }
            ?: pets.firstOrNull()
        val id = pet?.optString("conversationShortId").orEmpty()
        if (id != owner) reset(id)
        val today = TimeFmt.fmt("yyyy-MM-dd")
        val progress = pets.associate { it.petId to PetProgress.read(data, it.petId, today) }
        val details = data.optJSONObject("closenessByPet")
        fun roster(close: () -> Unit) = context.column().apply {
            for (item in pets) {
                if (childCount > 0) addView(context.divider())
                addView(petRow(item, details?.optJSONObject(item.petId), progress.getValue(item.petId).fed).apply {
                    setOnClickListener { close(); choose(item) }
                })
            }
        }
        fun chooser() {
            val sheet = Sheet.open(shell.activity, "切换精灵") {}
            sheet.body.addView(roster { sheet.dismiss() })
        }
        root.addView(context.card(0).apply {
            setPadding(0, 0, 0, 0)
            clipToOutline = true
            if (pets.isNotEmpty()) {
                addView(dashboard(pets, progress, data))
                addView(context.divider())
            }
            addView(automation(cfg, pets))
        }, context.lp(MATCH, WRAP))
        val status = busy.ifBlank { feedback }.ifBlank { data.optString("error") }
        if (status.isNotEmpty()) root.hint(status.take(180))
        if (pet == null) {
            root.addView(context.emptyState(Tokens.Icon.PET, "还没有精灵缓存", "请打开抖音，再回到这里点右上角刷新。"))
            return
        }
        val detail = details?.optJSONObject(owner)
        root.addView(strip(pets), context.lp(MATCH, WRAP, top = 12))
        root.addView(context.row().apply {
            minimumHeight = context.dp(36)
            addView(context.text("${pet.friendName} · ${level(pet, detail)}", 14f, Tokens.INK, true).fitName(),
                context.lp(0, WRAP, 1f, right = 6))
            addView(context.text(info(pet, detail), 12f, Tokens.INK_DIM))
            addView(context.lineIcon(R.drawable.line_down, Tokens.INK_DIM), context.lp(15, 15, left = 6))
            setOnClickListener { chooser() }
        }, context.lp(MATCH, WRAP, top = 4, left = 4, right = 4))
        val behaviors = detail?.optJSONArray("behaviors").items()
        val foods = data.optJSONObject("foodsByPet")?.optJSONArray(owner).items()
        val daily = progress.getValue(owner)
        root.addView(context.card(0).apply {
            setPadding(context.dp(14), 0, context.dp(14), context.dp(14))
            addView(tabs())
            addView(context.divider())
            addView(when (tab) {
                1 -> closenessCard(pets, pet, detail, behaviors)
                2 -> taskCard(pet, behaviors, foods, daily.fed == true)
                3 -> sparkCard(pet, data)
                else -> feedCard(pets, pet, foods, daily.fed == true)
            }, context.lp(MATCH, WRAP, top = 10))
        }, context.lp(MATCH, WRAP, top = 7))
        root.addView(context.row().apply {
            addView(context.text("我的精灵  ${pets.size}", 15f, Tokens.INK, true), context.lp(0, WRAP, 1f))
            addView(context.nextAction("切换精灵") { chooser() }, context.lp(WRAP, WRAP))
        }, context.lp(MATCH, WRAP, top = 7, left = 3))
        root.addView(context.card(0).apply { addView(roster {}) }, context.lp(MATCH, WRAP))
    }

    override fun refreshPets() = send("refresh", "逐只刷新亲密度和赚火星")

    private fun dashboard(pets: List<JSONObject>, progress: Map<String, PetProgress>, data: JSONObject) = context.column().apply {
        val rewards = pets.associate { it.petId to PetRewardProgress.read(data, it.petId) }
        val small = resources.configuration.screenWidthDp < 360
        val size = if (small) 87 else 102
        setPadding(context.dp(if (small) 12 else 17), context.dp(10), context.dp(14), context.dp(17))
        background = context.gradient(0xFFFFF1E1.toInt(), 0xFFFFFBF6.toInt(), 0)
        val values = progress.values
        val groups = listOf(
            Triple("喂养", values.count { it.fed == true }, Tokens.ACCENT),
            Triple("互动", values.count { it.played == true }, 0xFFF4A339.toInt()),
            Triple("亲密度", rewards.values.count { it.closeness == PetRewardStatus.DONE }, 0xFF44AE89.toInt()),
        )
        val done = groups.sumOf { it.second }
        val total = pets.size * groups.size
        fun details() = showDetails(pets, progress, rewards)
        addView(context.row().apply {
            addView(context.text("今日任务", 17f, Tokens.INK, true), context.lp(0, WRAP, 1f))
            addView(context.nextAction("查看明细", 0xFF8B5034.toInt()) { details() }, context.lp(WRAP, WRAP))
        })
        addView(context.row().apply {
            addView(FrameLayout(context).apply {
                addView(PetMeter(context, done, total, Tokens.ACCENT, true), FrameLayout.LayoutParams(MATCH, MATCH))
                addView(context.column().apply {
                    gravity = Gravity.CENTER
                    addView(context.row().apply {
                        gravity = Gravity.CENTER
                        addView(context.text("$done", if (total >= 100 || small) 19f else 25f, Tokens.INK, true),
                            context.lp(WRAP, WRAP))
                        addView(context.text(" / $total", 11f, Tokens.INK_DIM), context.lp(WRAP, WRAP))
                    }, context.lp(MATCH, WRAP))
                    addView(context.text("已完成", 11f, 0xFF956042.toInt()).apply {
                        gravity = Gravity.CENTER
                        textAlignment = View.TEXT_ALIGNMENT_CENTER
                    }, context.lp(MATCH, WRAP))
                }, FrameLayout.LayoutParams(MATCH, MATCH))
                setOnClickListener { details() }
            }, context.lp(size, size, right = if (small) 12 else 22))
            addView(context.column().apply {
                for ((label, count, color) in groups) addView(context.row().apply {
                    addView(context.text(label, 12f, Tokens.INK), context.lp(43, WRAP))
                    addView(PetMeter(context, count, pets.size, color), context.lp(0, 6, 1f, right = 9))
                    addView(context.text("$count / ${pets.size}", 12f, Tokens.INK, true).apply {
                        gravity = Gravity.END
                        minWidth = context.dp(40)
                    })
                    setOnClickListener { details() }
                }, context.lp(MATCH, 33))
            }, context.lp(0, WRAP, 1f))
        })
        val fire = rewards.values.count { it.spark == PetRewardStatus.DONE }
        val waiting = rewards.values.count { it.closeness == PetRewardStatus.WAITING || it.spark == PetRewardStatus.WAITING }
        val unknown = rewards.values.count { it.spark == PetRewardStatus.UNKNOWN || it.spark == PetRewardStatus.PENDING }
        addView(context.text("互发火星 $fire/${pets.size}    等待互发 $waiting    火星待确认 $unknown",
            12f, Tokens.INK_DIM).apply { setOnClickListener { details() } }, context.lp(MATCH, WRAP, top = 8))
    }

    private fun showDetails(pets: List<JSONObject>, progress: Map<String, PetProgress>, rewards: Map<String, PetRewardProgress>) {
        val sheet = Sheet.open(shell.activity, "今日任务明细") {}
        with(sheet.body) {
            fun table(pet: JSONObject?) = context.row().apply {
                val item = pet?.let { progress.getValue(it.petId) }
                val muted = Tokens.INK_DIM
                addView(context.text(pet?.friendName ?: "选择精灵", 13f, Tokens.INK, true).fitName(),
                    context.lp(0, WRAP, 1f, right = 4))
                val fed = if (item != null) feedBadge(item.fed) else context.text("喂养", 12f, muted)
                addView(fed.apply { gravity = Gravity.CENTER }, context.lp(70, WRAP))
                val play = when {
                    item == null -> "互动"
                    item.played == true -> "已互动"
                    item.played == false -> "待互动"
                    else -> "未确认"
                }
                val claim = when {
                    item == null -> "待领"
                    item.waiting == null -> "未确认"
                    item.waiting == 0 -> "暂无可领"
                    else -> "${item.waiting} 项"
                }
                for (label in listOf(play, claim)) {
                    addView(context.text(label, 12f, muted).apply { gravity = Gravity.CENTER }, context.lp(58, WRAP))
                }
                minimumHeight = context.dp(45)
                if (pet != null) setOnClickListener { sheet.dismiss(); tab = 2; choose(pet) }
            }
            addView(table(null))
            for (pet in pets) {
                addView(context.divider())
                addView(table(pet))
                val reward = rewards.getValue(pet.petId)
                addView(context.text("点亮火花 · ${reward.closeness.label}    火星 · ${reward.spark.label}",
                    12f, Tokens.INK_DIM), context.lp(MATCH, WRAP, bottom = 8))
            }
            hint("待领列只统计当前可领取的亲密度。火星依赖抖音任务缓存，缺少最新记录时显示待确认。")
        }
    }

    private fun automation(cfg: SparkConfig, pets: List<JSONObject>) = context.row().apply {
        val plan = cfg.petDailyPlan
        val scope = if (plan.all) "全部精灵" else "指定 ${pets.count { it.petId in plan.ids }} 只"
        val caption = if (plan.enabled) "${plan.jobs.size} 项任务 · $scope" else "每日自动执行未开启"
        fun settings() = shell.openPetPlan(pets, owner, ::confirmOnce, ::confirmBonus)
        setPadding(context.dp(14), 0, context.dp(14), 0)
        addView(context.row().apply {
            minimumHeight = context.dp(66)
            addView(context.iconChip(R.drawable.line_play, Tokens.ACCENT_INK), context.lp(32, 32, right = 10))
            addView(context.column().apply {
                addView(context.text("自动完成任务", 14f, Tokens.INK, true))
                addView(context.text(caption, 12f, Tokens.INK_DIM))
                if (cfg.petBonus.active(plan)) {
                    val b = cfg.petBonus
                    val summary = buildList {
                        if (b.smart) add("智能补领")
                        if (b.nightly) {
                            val now = java.time.LocalTime.now().toSecondOfDay() / 60
                            add(when {
                                now < b.first -> "补领 " + PetBonusPlan.clock(b.first)
                                b.again && now < b.last -> "按需补查 " + PetBonusPlan.clock(b.last)
                                else -> "明日 " + PetBonusPlan.clock(b.first)
                            })
                        }
                    }
                    addView(context.text(summary.joinToString(" · "), 12f, Tokens.ACCENT_INK))
                }
            }, context.lp(0, WRAP, 1f))
            addView(context.lineIcon(R.drawable.line_chev, Tokens.INK_DIM), context.lp(15, 15, left = 6))
            setOnClickListener { settings() }
        }, context.lp(0, WRAP, 1f))
        addView(context.miniButton("运行记录") {
            shell.openPetHistory()
        }.apply {
            minimumHeight = context.dp(42)
            setTextColor(Tokens.ACCENT_INK)
            rounded(Tokens.ACCENT_SOFT, Tokens.R_MD)
        }, context.lp(WRAP, WRAP, left = 8))
    }

    private fun confirmBonus(plan: PetDailyPlan) {
        val day = PetReceipts.today()
        shell.activity.confirm("立即补领", "对 ${plan.ids.size} 只精灵${plan.jobNames()}。不会发消息、喂养或互动。", "确认补领") {
            send("bonus", "核对并补领奖励", JSONObject().put("plan", plan.toJson())
                .put("trigger", PetBonusTrigger.MANUAL.name).put("rewardDay", day))
        }
    }

    private fun confirmOnce(plan: PetDailyPlan) {
        val labels = plan.jobNames()
        shell.activity.confirm("立即执行", "本次对 ${plan.ids.size} 只精灵执行$labels。\n不消耗火星，不保存设置，也不占用每日自动执行次数。", "确认执行") {
            send("runOnce", "按所选任务执行", JSONObject().put("plan", plan.toJson()))
        }
    }

    private fun strip(pets: List<JSONObject>) = context.hscroll().apply {
        setPadding(context.dp(3), context.dp(4), context.dp(3), context.dp(4))
        val width = ((resources.configuration.screenWidthDp - 38) * 0.155f).toInt().coerceIn(46, 72)
        val row = context.row()
        for (item in pets) {
            val active = item.petId == owner
            row.addView(context.column().apply {
                isSelected = active
                gravity = Gravity.CENTER
                addView(FrameLayout(context).apply {
                    if (active) rounded(Tokens.BG, 26, 2, Tokens.ACCENT)
                    addView(shell.petAvatar(item, 38), FrameLayout.LayoutParams(context.dp(38), context.dp(38), Gravity.CENTER))
                }, context.lp(46, 46))
                addView(context.text(item.friendName, 12f, if (active) Tokens.ACCENT_INK else Tokens.INK_DIM, active).fitName()
                    .apply { gravity = Gravity.CENTER }, context.lp(MATCH, WRAP, top = 3))
                setOnClickListener { choose(item) }
            }, context.lp(width, WRAP, right = 8))
        }
        addView(row)
        val index = pets.indexOfFirst { it.petId == owner }
        post { scrollTo((context.dp(width + 8) * index - this.width / 2 + context.dp(width / 2)).coerceAtLeast(0), 0) }
    }

    private fun tabs() = context.row().apply {
        for ((index, title) in listOf("喂养", "亲密度", "任务", "赚火星").withIndex()) {
            val active = index == tab
            addView(context.column().apply {
                isSelected = active
                gravity = Gravity.CENTER_HORIZONTAL
                addView(context.text(title, 14f, if (active) Tokens.ACCENT_INK else Tokens.INK_DIM, active).apply {
                    gravity = Gravity.CENTER
                }, context.lp(MATCH, 43))
                addView(View(context).apply { if (active) rounded(Tokens.ACCENT, 2) }, context.lp(24, 3))
                setOnClickListener { tab = index; refresh() }
            }, context.lp(0, WRAP, 1f))
        }
    }

    private fun reset(id: String) {
        owner = id
        selected.clear()
        foodId = 0
        foodsExpanded = false
        feedback = ""
    }

    private fun choose(pet: JSONObject, part: String = "") {
        if (busy.isNotEmpty()) return shell.say("请等待当前操作完成")
        reset(pet.getString("conversationShortId"))
        var parent = rootView?.parent
        while (parent != null && parent !is ScrollView) parent = parent.parent
        (parent as? ScrollView)?.scrollTo(0, 0)
        send("detail", "同步所选精灵", JSONObject().put("part", part))
    }

    private fun LinearLayout.hint(message: String) {
        addView(context.text(message, 12f, Tokens.INK_DIM), context.lp(MATCH, WRAP, top = 6))
    }

    private fun price(food: JSONObject): String = when {
        food.optBoolean("is_duoshan_exclusive") -> "多闪专属 · 抖音不可用"
        food.optInt("price", -1) > 0 -> "${food.getInt("price")} 火星"
        isFree(food) -> "免费"
        else -> "价格待确认"
    }

    private fun isFree(food: JSONObject) = food.optInt("price", -1) == 0 &&
        (!food.has("is_free") || food.optBoolean("is_free")) && !food.optBoolean("is_duoshan_exclusive")

    private fun foodText(food: JSONObject): String {
        val name = food.optString("food_name").ifBlank { "食物 ${food.optInt("food_id")}" }
        val gain = food.optInt("closeness", -1).takeIf { it >= 0 }?.let { "亲密度 +$it" } ?: "收益未知"
        return "$name · ${price(food)} · $gain"
    }

    private fun actions(first: String, enabled: Boolean, primary: () -> Unit, second: String,
                        secondEnabled: Boolean = true, secondary: () -> Unit) =
        context.row().apply {
            addView(context.primaryButton(first, enabled && busy.isBlank(), primary).apply {
                setPadding(context.dp(2), context.dp(8), context.dp(2), context.dp(8))
                if (!enabled) { rounded(Tokens.WELL, 13); setTextColor(Tokens.INK_DIM) }
            }, context.lp(0, WRAP, 1f, right = 8))
            addView(context.primaryButton(second, secondEnabled && busy.isBlank(), secondary).apply {
                setPadding(context.dp(2), context.dp(8), context.dp(2), context.dp(8))
                if (enabled && secondEnabled) { rounded(Tokens.ACCENT_SOFT, 13); setTextColor(Tokens.ACCENT_INK) }
            }, context.lp(0, WRAP, 1f))
        }

    private fun feedCard(pets: List<JSONObject>, pet: JSONObject, foods: List<JSONObject>, fed: Boolean): View = context.column().apply {
        val valid = foods.filter { isFree(it) || (it.optInt("price") > 0 && !it.optBoolean("is_duoshan_exclusive")) }
        val chosen = valid.firstOrNull { it.optInt("food_id") == foodId } ?: valid.firstOrNull(::isFree)
        val amount = chosen?.optInt("price") ?: 0
        val balance = pet.optInt("balanceSpark", -1)
        fun name(food: JSONObject) = food.optString("food_name").ifBlank { "食物 ${food.optInt("food_id")}" }
        fun gain(food: JSONObject) = food.optInt("closeness", -1).takeIf { it >= 0 }?.let { "+$it" } ?: "—"
        if (foods.isEmpty()) {
            hint("尚未获取这只精灵的食物和价格。")
            addView(context.miniButton("加载食物") { choose(pet) }, context.lp(WRAP, WRAP, top = 8))
        } else if (!foodsExpanded && chosen != null) {
            addView(context.row().apply {
                addView(PetFoodIcon(context, name(chosen)), context.lp(48, 48, right = 8))
                addView(context.column().apply {
                    addView(context.text(name(chosen) + " · " + price(chosen), 14f, Tokens.INK, true))
                    addView(context.text("亲密度 ${gain(chosen)}", 12f, Tokens.INK_DIM))
                }, context.lp(0, WRAP, 1f))
                addView(context.text("更换食物", 12f, Tokens.INK_DIM))
                addView(context.lineIcon(R.drawable.line_down, Tokens.INK_DIM), context.lp(14, 14, left = 4))
                setOnClickListener { foodsExpanded = true; refresh() }
            })
        } else {
            for (group in valid.chunked(3)) addView(context.row().apply {
                for (food in group) addView(context.column().apply {
                    val active = food === chosen
                    isSelected = active
                    gravity = Gravity.CENTER
                    setPadding(0, context.dp(6), 0, context.dp(8))
                    rounded(if (active) Tokens.ACCENT_SOFT else Tokens.WELL, 14, if (active) 1 else 0, Tokens.ACCENT)
                    addView(FrameLayout(context).apply {
                        addView(PetFoodIcon(context, name(food)), FrameLayout.LayoutParams(context.dp(46), context.dp(46), Gravity.CENTER))
                        if (active) addView(context.selectionDot(true), FrameLayout.LayoutParams(context.dp(16), context.dp(16), Gravity.END))
                    }, context.lp(MATCH, 46))
                    addView(context.text(name(food), 13f, Tokens.INK, true).fitName())
                    addView(context.text("${price(food)} · ${gain(food)}", 11f, Tokens.INK_DIM))
                    setOnClickListener { foodId = food.getInt("food_id"); foodsExpanded = false; refresh() }
                }, context.lp(0, WRAP, 1f, left = 3, right = 3))
                repeat(3 - group.size) { addView(View(context), context.lp(0, 1, 1f, left = 3, right = 3)) }
            }, context.lp(MATCH, WRAP, top = 6))
            for (food in foods - valid.toSet()) hint(foodText(food))
            if (chosen != null) addView(context.textAction("收起食物") { foodsExpanded = false; refresh() })
            else hint("没有免费食物，付费食物需手动选择。")
        }
        val unavailable = when {
            chosen == null -> "请选择食物"
            amount > 0 && balance < 0 -> "余额待确认"
            amount > 0 && balance < amount -> "余额不足"
            amount == 0 && fed -> "今日已喂养"
            else -> null
        }
        if (chosen != null && amount == 0) hint("批量喂养只用免费${name(chosen)}，自动跳过需要付费的精灵。")
        addView(actions(unavailable ?: if (amount > 0) "支付 $amount 火星喂养" else "喂养当前精灵",
            unavailable == null, { chosen?.let { confirmFeed(pet, it) } }, "批量喂养", chosen != null) {
            chosen?.let { confirmBatch(pets, it) }
        }, context.lp(MATCH, WRAP, top = 12))
    }

    private fun confirmBatch(pets: List<JSONObject>, food: JSONObject) {
        val ids = pets.map { it.petId }.distinct()
        val before = owner
        val unit = food.getInt("price")
        val limit = ids.size * unit.toLong()
        val terms = if (unit == 0) "跳过需要付费的精灵，不消耗火星。"
            else "每只 $unit 火星，最多 $limit 火星。逐只核对余额，价格变化则跳过。"
        shell.activity.confirm("批量喂养", "${foodText(food)}\n仅限当前名单的 ${ids.size} 只，每只最多一次。已喂养或没有该食物的精灵会跳过。\n$terms",
            if (unit == 0) "确认喂养" else "最多支付 $limit 火星", danger = unit > 0) {
            if (before == owner) send("batchFeed", "逐只核价并喂养", JSONObject()
                .put("owners", JSONArray(ids)).put("foodId", food.getInt("food_id")).put("price", unit)
                .put("maxCost", limit).put("confirmed", unit > 0))
        }
    }

    private fun confirmFeed(pet: JSONObject, food: JSONObject) {
        val amount = food.getInt("price")
        val paid = amount > 0
        val before = owner
        shell.activity.confirm("确认喂养", "${petTitle(pet)}\n${foodText(food)}\n仅喂养这一只。价格变化将取消。",
            if (paid) "支付 $amount 火星" else "免费喂养", danger = paid) {
            if (before == owner) send("feed", "核对价格并喂养", JSONObject().put("foodId", food.getInt("food_id"))
                .put("price", amount).put("confirmed", paid))
        }
    }

    private fun closenessCard(pets: List<JSONObject>, pet: JSONObject, detail: JSONObject?, rows: List<JSONObject>): View =
        context.column().apply {
            val count = rows.count { it.optBoolean("is_claimable") }
            addView(context.row().apply {
                addView(context.text("可领取 $count 项", Tokens.T_TITLE, Tokens.INK, true), context.lp(0, WRAP, 1f))
                addView(context.text("亲密度 ${closeness(pet, detail)}", 13f, Tokens.INK_DIM))
            })
            hint("这里只领取已达成的奖励。需要互动或免费喂养，请到「任务」。")
            if (rows.isEmpty()) hint("暂无这只精灵的明细，请刷新。")
            for (row in rows) {
                addView(behaviorRow(row))
                addView(context.divider())
            }
            addView(actions("领取当前", count > 0, {
                shell.activity.confirm("领取亲密度", "仅领取 ${pet.friendName} 已达成的奖励。", "确认领取") {
                    if (pet.petId == owner) send("claim", "领取当前精灵奖励")
                }
            }, "全部领取") {
                val owners = JSONArray(pets.map { it.petId })
                shell.activity.confirm("全部领取", "逐只核对这 ${pets.size} 只精灵，只领取已达成的亲密度，不做互动、不喂养。", "确认领取") {
                    send("claimAll", "逐只核对并领取", JSONObject().put("owners", owners))
                }
            }, context.lp(MATCH, WRAP, top = 12))
        }

    private fun behaviorRow(item: JSONObject): View =
        context.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, context.dp(8), 0, context.dp(8))
            minimumHeight = context.dp(45)
            val label = item.optString("behavior_name").ifBlank { "行为 ${item.optInt("behavior_id")}" }
            val reward = item.optInt("amount", -1).takeIf { it >= 0 }?.let { " · +$it" }.orEmpty()
            addView(context.text(label + reward, 13.5f, Tokens.INK), context.lp(0, WRAP, 1f, right = 6))
            when {
                item.optBoolean("is_claimable") ->
                    addView(context.miniButton("领取", true) {
                        val before = owner
                        shell.activity.confirm("领取亲密度", "只领取此项奖励 · $label$reward", "确认领取") {
                            if (before == owner) send("claim", "领取此项",
                                JSONObject().put("behaviors", JSONArray().put(item.getInt("behavior_id"))))
                        }
                    })
                item.optLong("reward_ts", 0L) > 0L ->
                    addView(context.badge("已领取", Tokens.MUTED, Tokens.MUTED_SOFT))
                else ->
                    addView(context.badge("未达成", Tokens.WARN, Tokens.WARN_SOFT))
            }
        }
    private fun taskCard(pet: JSONObject, rows: List<JSONObject>, foods: List<JSONObject>, fed: Boolean): View =
        context.column().apply {
            addView(context.row().apply {
                addView(context.text("完成任务赚亲密度", Tokens.T_TITLE, Tokens.INK, true), context.lp(0, WRAP, 1f))
                addView(context.textAction("刷新任务", Tokens.ACCENT_INK) { choose(pet, "task") })
            })
            val free = foods.firstOrNull(::isFree)
            val choices = linkedMapOf<Int, String>()
            var group: Boolean? = null
            for (row in rows.sortedBy { it.optBoolean("is_claimable") }) {
                val id = row.optInt("behavior_id")
                val name = row.optString("behavior_name").ifBlank { "行为 $id" }
                val reward = row.optInt("amount", -1).takeIf { it >= 0 }?.let { " +$it" }.orEmpty()
                val action = when {
                    row.optBoolean("is_claimable") -> "领取$reward"
                    row.optLong("reward_ts") > 0L -> null
                    id == 102 -> "互动并领取$reward"
                    id == 103 && free != null && !fed -> "免费喂养并领取"
                    else -> null
                }
                if (id <= 0 || action == null || id in choices) continue
                val ready = row.optBoolean("is_claimable")
                if (group != ready) {
                    group = ready
                    addView(context.sectionLabel(if (ready) "已达成 · 可多选领取" else "先完成再领取"))
                }
                choices[id] = "$name · $action"
                addView(context.petCheck(name, action, id in selected) {
                    if (!selected.add(id)) selected.remove(id)
                    refresh()
                })
                addView(context.divider())
            }
            selected.retainAll(choices.keys)
            if (choices.isEmpty()) hint(if (rows.isEmpty()) "尚无任务明细，请刷新任务。" else "暂无可执行的任务")
            else addView(context.primaryButton("一键完成所选（${selected.size}）", selected.isNotEmpty() && busy.isBlank()) {
                val items = selected.toList()
                val params = JSONObject().put("behaviors", JSONArray(items))
                params.put("allowInteract", 102 in items && rows.any { it.optInt("behavior_id") == 102 && !it.optBoolean("is_claimable") })
                val feed = 103 in items && rows.any { it.optInt("behavior_id") == 103 && !it.optBoolean("is_claimable") }
                if (feed && free != null) params.put("freeFoodId", free.getInt("food_id"))
                val text = items.joinToString("\n") { choices.getValue(it) } +
                    if (feed && free != null) "\n${foodText(free)}" else ""
                shell.activity.confirm(petTitle(pet), text, "确认执行") {
                    if (owner == pet.optString("conversationShortId")) send("selected", "执行所选任务", params)
                }
            }, context.lp(MATCH, WRAP, top = 10))
            hint("这里只执行勾选项。全部领取请到「亲密度」，聊天、换装请在抖音完成。")
        }

    private fun sparkCard(pet: JSONObject, data: JSONObject): View =
        context.column().apply {
            val snapshot = data.optJSONObject("tasksByPet")?.optJSONObject(owner)
            val tasks = snapshot?.optJSONArray("items").items().filter { it.has("sparkReward") }
            addView(context.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(context.text("火星余额  ${metric(pet, "balanceSpark")}", Tokens.T_TITLE, Tokens.INK, true),
                    context.lp(0, WRAP, 1f))
                addView(context.textAction("刷新火星", Tokens.ACCENT_INK) { send("detail", "同步火星任务", JSONObject().put("part", "spark")) })
            })
            val claimable = tasks.filter { it.optInt("task_status") == 2 && !it.isNull("task_id") }
                .map { it.getString("task_id") }.filter { it.isNotBlank() }.distinct()
            val label = if (claimable.isEmpty()) "一键领取火星" else "一键领取火星（${claimable.size}）"
            addView(context.primaryButton(label, claimable.isNotEmpty() && busy.isBlank()) {
                val before = owner
                shell.activity.confirm("一键领取火星", "仅领取 ${pet.friendName} 当前可领的 ${claimable.size} 项火星奖励。不会执行其他任务或领取亲密度。", "确认领取") {
                    if (before == owner) send("claimSpark", "核对并领取火星", JSONObject().put("taskIds", JSONArray(claimable)))
                }
            }, context.lp(MATCH, WRAP, top = 8, bottom = 6))
            if (tasks.isEmpty()) {
                hint("暂无火星任务，请在抖音打开这只精灵的「赚火星」后再刷新。")
            } else {
                hint("只领取当前精灵已达成的火星奖励。未完成的任务请前往抖音。")
                for (task in tasks) {
                    addView(context.divider(), context.lp(MATCH, 1, top = 10, bottom = 10))
                    val total = task.optInt("total_times")
                    val progress = if (total > 0) "  ·  ${task.optInt("current_times")}/$total" else ""
                    addView(context.row().apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(context.column().apply {
                            addView(context.text(task.optString("label"), 13.5f, Tokens.INK, true))
                            addView(context.text("火星 +${task.getInt("sparkReward")}$progress", 12f, Tokens.INK_DIM))
                        }, context.lp(0, WRAP, 1f, right = 8))
                        addView(taskStatusBadge(task.optInt("task_status")))
                    })
                }
            }
        }

    private fun taskStatusBadge(status: Int): View =
        when (status) {
            1 -> context.badge("待完成", Tokens.WARN, Tokens.WARN_SOFT)
            2 -> context.badge("可领取", Tokens.OK, Tokens.OK_SOFT)
            3 -> context.badge("已领取", Tokens.MUTED, Tokens.MUTED_SOFT)
            else -> context.badge("未知", Tokens.MUTED, Tokens.MUTED_SOFT)
        }
    private fun closeness(pet: JSONObject, detail: JSONObject?): String {
        if (detail != null && !detail.isNull("total")) return metric(detail, "total")
        val full = pet.optString("conversationFullId")
        return state.config.snapshots.firstOrNull { full.isNotBlank() && it.conversationId == full && it.petElf }
            ?.petCloseness?.takeIf { it > 0 }?.toString() ?: "—"
    }

    private fun level(pet: JSONObject, detail: JSONObject?): String =
        (detail?.optInt("level_num", -1)?.takeIf { it > 0 } ?: pet.optInt("level")).takeIf { it > 0 }?.let { "Lv.$it" } ?: "—"

    private fun metric(data: JSONObject?, key: String): String =
        data?.optInt(key, -1)?.takeIf { it >= 0 }?.toString() ?: "—"

    private fun petTitle(pet: JSONObject): String =
        "${pet.optString("name").ifBlank { "未命名好友" }} · ${pet.optString("petName").ifBlank { "精灵" }}"

    private fun info(pet: JSONObject, detail: JSONObject?) =
        "亲密度 ${closeness(pet, detail)}    火星 ${metric(pet, "balanceSpark")}"

    private fun feedBadge(fed: Boolean?) = when (fed) {
        true -> context.badge("已喂养", Tokens.OK, Tokens.OK_SOFT)
        false -> context.badge("喂养失败", Tokens.DANGER, Tokens.DANGER_SOFT)
        null -> context.badge("未确认", Tokens.MUTED, Tokens.MUTED_SOFT)
    }

    private fun petRow(pet: JSONObject, detail: JSONObject?, fed: Boolean?) = context.row().apply {
        val active = pet.petId == owner
        isSelected = active
        setPadding(0, context.dp(12), 0, context.dp(12))
        addView(shell.petAvatar(pet, 38), context.lp(38, 38, right = 10))
        addView(context.column().apply {
            addView(context.text("${pet.friendName} · ${level(pet, detail)}", 14f, Tokens.INK, true).fitName())
            addView(context.text(info(pet, detail), 12f, Tokens.INK_DIM))
        }, context.lp(0, WRAP, 1f, right = 4))
        addView(feedBadge(fed))
        addView(context.lineIcon(if (active) R.drawable.line_check else R.drawable.line_chev,
            if (active) Tokens.ACCENT else Tokens.INK_DIM), context.lp(16, 16, left = 6))
    }

    private fun send(action: String, label: String, request: JSONObject = JSONObject()) {
        if (busy.isNotEmpty()) return shell.say("请等待当前操作完成")
        busy = "$label…"
        feedback = ""
        val account = state.config.roster.owner
        request.put("action", action).put("owner", owner).put("expectedOwner", account)
        val run = PetRunRecord.start(request, PetRunRecord.Source.MANUAL)
        request.put("runId", run.id).put("runAt", run.at)
        refresh()
        Thread {
            val ticket = PetPageRequest.issue(request.toString())
            var acknowledged = false
            var uncertain = false
            val result = try {
                val conn = URL("http://127.0.0.1:19320/internal/pet/$ticket").openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 2000
                    conn.readTimeout = 90000
                    conn.instanceFollowRedirects = false
                    conn.doOutput = true
                    conn.setFixedLengthStreamingMode(0)
                    conn.outputStream.use { }
                    if (conn.responseCode != 200) "精灵服务未就绪，请重启抖音"
                    else {
                        val reply = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                        acknowledged = reply.has("lastResult")
                        reply.optString("lastResult").ifBlank { reply.optString("error") }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (_: java.net.ConnectException) {
                "请先打开抖音并启用工具服务，再回到这里刷新"
            } catch (_: Exception) {
                uncertain = true
                "结果未确认，请刷新核对，勿重复提交"
            } finally {
                PetPageRequest.take(ticket)
            }
            if (!acknowledged) {
                val record = if (uncertain) run.copy(detail = result) else run.finish(result, true, false)
                ConfigClient.petUpdate(context, JSONObject().put("expectedOwner", account).put("petRun", record.toJson()))
            }
            shell.activity.runOnUiThread {
                busy = ""
                if (shell.activity.isDestroyed || shell.activity.isFinishing) return@runOnUiThread
                if (action == "selected") selected.clear()
                if (action == "feed" || action == "batchFeed") { foodId = 0; foodsExpanded = false }
                feedback = result
                shell.rebuild()
                shell.say(result)
            }
        }.apply { name = "dyspark-pet-page"; isDaemon = true }.start()
    }
}
