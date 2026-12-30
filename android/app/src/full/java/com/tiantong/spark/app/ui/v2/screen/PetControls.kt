package com.tiantong.spark.app.ui.v2.screen

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.tiantong.spark.R
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.config.PetDailyPlan
import com.tiantong.spark.app.config.PetBonusPlan
import com.tiantong.spark.app.config.rewards
import android.app.TimePickerDialog
import com.tiantong.spark.app.ui.common.AvatarLoader
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import org.json.JSONObject

internal val JSONObject.petId: String get() = getString("conversationShortId")
internal val JSONObject.friendName: String get() = optString("name").ifBlank { optString("petName") }.ifBlank { "未命名好友" }

internal fun TextView.fitName() = apply {
    maxLines = 1
    ellipsize = android.text.TextUtils.TruncateAt.END
}

internal fun Shell.petAvatar(pet: JSONObject, size: Int): ImageView = ImageView(context).apply {
    val full = pet.optString("conversationFullId")
    val key = if (full.isBlank()) "" else state.config.snapshot(full)?.peerUid.orEmpty()
    AvatarLoader.load(context, this, key, pet.friendName, size)
}

internal fun Context.petCheck(
    label: String, caption: String, checked: Boolean, enabled: Boolean = true,
    avatar: View? = null, tap: () -> Unit,
): View = row().apply {
    isSelected = checked
    minimumHeight = context.dp(45)
    if (avatar != null) {
        setPadding(context.dp(7), context.dp(6), context.dp(7), context.dp(6))
        rounded(if (checked) Tokens.ACCENT_SOFT else Tokens.WELL, 12)
        addView(avatar, context.lp(28, 28, right = 7))
    }
    addView(context.text(label, 14f, Tokens.INK).fitName(), context.lp(0, WRAP, 1f, right = 5))
    if (caption.isNotEmpty()) addView(context.text(caption, 12f, Tokens.INK_DIM), context.lp(WRAP, WRAP, right = 10))
    addView(context.selectionDot(checked).apply {
        rounded(if (checked) Tokens.ACCENT else Tokens.SURFACE, 6, 1, if (checked) Tokens.ACCENT else Tokens.CHEV)
    }, context.lp(20, 20))
    isEnabled = enabled
    if (enabled) setOnClickListener { tap() }
}

internal fun Shell.openPetPlan(
    pets: List<JSONObject>, current: String, runOnce: (PetDailyPlan) -> Unit, collect: (PetDailyPlan) -> Unit,
) {
    var bonus = state.config.petBonus
    val owner = state.config.roster.owner
    val plan = state.config.petDailyPlan
    var enabled = plan.enabled
    var all = plan.all
    val jobs = plan.jobs.toMutableSet()
    val ids = plan.ids.toMutableSet()
    if (ids.isEmpty() && current.isNotBlank()) ids.add(current)
    val sheet = Sheet.open(activity, "自动完成任务") {}
    val body = sheet.body
    sheet.footerButton("取消", primary = false) { it.dismiss() }
    val save = sheet.footerButton("保存设置") {
        val draft = PetDailyPlan(enabled, jobs, all, ids)
        val saved = if (enabled && jobs.any { it in PetBonusPlan.REWARDS }) bonus else bonus.copy(enabled = false)
        val patch = JSONObject().put("expectedOwner", owner).put("petDailyPlan", draft.toJson()).put("petBonus", saved.toJson())
        if (ConfigClient.petUpdate(context, patch)) {
            it.dismiss()
            rebuild()
            say(if (enabled) "设置已保存" else "自动完成任务已关闭")
        } else say("写入精灵配置失败")
    }
    fun draw() {
        val count = pets.count { it.petId in ids }
        val warning = when {
            jobs.isEmpty() -> "请至少选择一项任务"
            !all && count == 0 -> "请至少指定一只精灵"
            else -> ""
        }
        val rewards = jobs.any { it in PetBonusPlan.REWARDS }
        val problem = when {
            !enabled || !rewards || !bonus.enabled -> ""
            !bonus.smart && !bonus.nightly -> "请选择智能补领或定时补领"
            !bonus.valid -> "最后检查时间须晚于首次补领，且在同一天"
            else -> ""
        }
        save.isEnabled = !enabled || warning.isEmpty() && problem.isEmpty()
        save.alpha = if (save.isEnabled) 1f else 0.4f
        body.removeAllViews()
        body.addView(context.toggleRow("每日自动执行", "首次打开抖音时运行", enabled) {
            enabled = it
            draw()
        }.apply { setOnClickListener { getChildAt(childCount - 1).performClick() } })
        body.addView(context.column().apply {
            addView(context.sectionLabel("执行内容"))
            for ((key, label) in PetDailyPlan.labels) {
                val hint = when (key) {
                    "feed" -> "不使用付费食物"
                    "spark" -> "仅领取「赚火星」中已达成的奖励"
                    else -> ""
                }
                addView(context.petCheck(label, hint, key in jobs, true) {
                    if (!jobs.add(key)) jobs.remove(key)
                    draw()
                })
                addView(context.divider())
            }
            if (enabled && rewards) {
                addView(context.sectionLabel("奖励自动补领"))
                addView(context.toggleRow("开启补领", "只领取勾选的奖励，不发消息、不喂养、不互动", bonus.enabled) {
                    bonus = bonus.copy(enabled = it)
                    draw()
                })
                if (bonus.enabled) {
                    addView(context.petCheck("智能补领", "任务更新或回到抖音时检查", bonus.smart) {
                        bonus = bonus.copy(smart = !bonus.smart)
                        draw()
                    })
                    addView(context.petCheck("定时补领", "跟随唤醒方式，独立于自动发送时段", bonus.nightly) {
                        bonus = bonus.copy(nightly = !bonus.nightly)
                        draw()
                    })
                    fun clock(label: String, last: Boolean) {
                        val slot = bonus.slot(last)
                        addView(context.nextAction(label + "    " + PetBonusPlan.clock(slot), Tokens.ACCENT_INK) {
                            TimePickerDialog(activity, { _, hour, minute ->
                                val time = hour * 60 + minute
                                bonus = if (last) bonus.copy(last = time) else bonus.copy(first = time)
                                draw()
                            }, slot / 60, slot % 60, true).show()
                        }.apply { minimumHeight = context.dp(44) }, context.lp(MATCH, WRAP))
                    }
                    if (bonus.nightly) {
                        clock("补领时间", false)
                        addView(context.petCheck("最后检查", "只补查仍有待确认或待达成奖励的精灵", bonus.again) {
                            bonus = bonus.copy(again = !bonus.again)
                            draw()
                        })
                        if (bonus.again) clock("最后检查时间", true)
                        val alarms = context.getSystemService(android.app.AlarmManager::class.java)
                        if (android.os.Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) {
                            addView(context.formHint("未获精确闹钟权限，补领可能延迟。可前往定时与唤醒检查权限。"))
                        }
                    }
                    if (problem.isNotEmpty()) addView(context.text(problem, 13f, Tokens.DANGER, true))
                }
            }
            addView(context.sectionLabel("精灵范围"))
            val scope = context.chips(listOf("全部精灵", "指定精灵（$count）"), if (all) 0 else 1) {
                all = it == 0; draw()
            }
            addView(scope, context.lp(MATCH, WRAP, top = 6, bottom = 6))
            if (all || pets.isEmpty()) {
                val message = if (all) "包括当前 ${pets.size} 只及以后新增的精灵。" else "请先刷新精灵名单。"
                addView(context.formHint(message))
            } else {
                for (pair in pets.chunked(2)) addView(context.row().apply {
                    for (pet in pair) {
                        addView(context.petCheck(pet.friendName, "", pet.petId in ids, true, petAvatar(pet, 28)) {
                            if (!ids.add(pet.petId)) ids.remove(pet.petId)
                            draw()
                        }, context.lp(0, WRAP, 1f, left = 4, top = 5, right = 8))
                    }
                    if (pair.size == 1) addView(View(context), context.lp(0, 1, 1f))
                })
            }
        })
        if (warning.isNotEmpty()) body.addView(context.text(warning, 13f, Tokens.DANGER, true))
        body.addView(context.primaryButton("立即执行", warning.isEmpty() && pets.isNotEmpty()) {
            val once = PetDailyPlan(true, jobs, all, ids).once(pets.map { it.petId })
            sheet.dismiss()
            runOnce(once)
        }, context.lp(MATCH, WRAP, top = 8))
        if (rewards) body.addView(context.primaryButton("立即补领", warning.isEmpty() && pets.isNotEmpty()) {
            val once = PetDailyPlan(true, jobs, all, ids).once(pets.map { it.petId })
            sheet.dismiss()
            collect(requireNotNull(once.rewards()))
        }, context.lp(MATCH, WRAP, top = 6))
        body.addView(context.formHint("立即补领只领勾选的奖励。手动执行不保存设置，不占用每日自动执行次数。"))
    }
    draw()
}

internal class PetMeter(context: Context, private val done: Int, private val total: Int, private val ink: Int,
    private val ring: Boolean = false) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        val fraction = if (total == 0) 0f else done.toFloat() / total
        paint.color = 0xFFF1E7DD.toInt()
        if (ring) {
            val center = width / 2f
            paint.strokeWidth = width * 0.082f
            val r = center * 0.87f
            canvas.drawCircle(center, center, r, paint)
            paint.color = ink
            if (done > 0) canvas.drawArc(center-r, center-r, center+r, center+r, -90f, 360f*fraction, false, paint)
        } else {
            val half = height / 2f
            paint.strokeWidth = height.toFloat()
            canvas.drawLine(half, half, width-half, half, paint)
            paint.color = ink
            if (done > 0) canvas.drawLine(half, half, half + (width-height)*fraction, half, paint)
        }
    }
}

internal class PetFoodIcon(context: Context, private val name: String) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        canvas.scale(width / 64f, height / 64f)
        fun shape(color: Long, x: Int, y: Int, w: Int, h: Int, radius: Float) {
            pen.color = color.toInt()
            canvas.drawRoundRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), radius, radius, pen)
        }
        if ("辣条" in name) {
            canvas.rotate(-14f, 32f, 32f)
            shape(0xFFE84729, 17, 7, 30, 50, 4f)
            shape(0xFFFF7040, 17, 13, 30, 36, 1f)
            shape(0xFFFFCF62, 17, 21, 30, 21, 2f)
            shape(0xFFB33316, 21, 10, 22, 2, 1f)
            shape(0xFFB33316, 21, 52, 22, 2, 1f)
            canvas.rotate(-22f, 32f, 32f)
            shape(0xFFDF341F, 21, 29, 21, 7, 4f)
            shape(0xFF478D38, 40, 28, 5, 3, 2f)
        } else if ("松饼" in name) {
            for (y in listOf(42f, 35f, 28f)) {
                pen.color = 0xFFA75B1E.toInt()
                canvas.drawOval(8f, y-9, 56f, y+10, pen)
                pen.color = 0xFFE89E42.toInt()
                canvas.drawOval(8f, y-11, 56f, y+7, pen)
            }
            pen.color = 0xFFFFCA6A.toInt()
            canvas.drawOval(8f, 14f, 56f, 35f, pen)
            canvas.rotate(-20f, 32f, 24f)
            shape(0xFFFFF5B0, 25, 20, 14, 9, 2f)
        } else if ("三明治" in name) {
            for ((i, color) in listOf(0xFFD88C45, 0xFFFFCE66, 0xFF7BAD48, 0xFFE45538, 0xFFFFD791).withIndex()) {
                val path = android.graphics.Path()
                val bottom = 54f - 5f*i
                path.moveTo(7f, bottom)
                path.lineTo(45f, bottom - 26f)
                path.lineTo(58f, bottom)
                path.close()
                pen.color = color.toInt()
                canvas.drawPath(path, pen)
            }
        } else {
            shape(0xFFED924D, 9, 28, 46, 23, 12f)
            shape(0xFFFFCC6F, 13, 17, 38, 20, 10f)
            shape(0xFFFFF0C1, 8, 28, 48, 6, 3f)
        }
    }
}
