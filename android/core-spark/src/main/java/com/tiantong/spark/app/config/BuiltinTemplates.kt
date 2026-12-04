package com.tiantong.spark.app.config

data class BuiltinTemplate(
    val id: String,
    val name: String,
    val desc: String,
    val body: String,
)

object BuiltinTemplates {

    val BLANK = BuiltinTemplate("blank", "空白模板", "不用模板，自己写", "")

    val SPARK_EMOJI = BuiltinTemplate(
        "spark_emoji",
        "续火花表情",
        "固定内容：互动表情「续火花」（火焰表情）",
        """ctx.result.push({ type: "emoji", name: "续火花" });""",
    )

    val GREETING = BuiltinTemplate(
        "greeting",
        "通用问候",
        "两句随机：提醒续火花 + 报火花天数",
        """var who = ctx.io.name || "朋友";
ctx.result.push(ctx.builtin.pick([
  who + "，今天也来续一下火花吧",
  "火花 " + ctx.io.days + " 天啦，" + who + " 别断～"
]));""",
    )

    val ALL = listOf(SPARK_EMOJI, GREETING)

    fun byId(id: String): BuiltinTemplate? = ALL.firstOrNull { it.id == id }
}
