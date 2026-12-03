package com.tiantong.spark.app.config

data class BuiltinTemplate(
    val id: String,
    val name: String,
    val desc: String,
    val body: String,
)

object BuiltinTemplates {

    val BLANK =
        BuiltinTemplate(
            id = "blank",
            name = "空白模板",
            desc = "不用模板，自己写",
            body = "",
        )

    val SPARK_EMOJI =
        BuiltinTemplate(
            id = "spark_emoji",
            name = "续火花表情",
            desc = "固定内容：互动表情「续火花」（火焰表情）",
            body = """ctx.result.push({ type: "emoji", name: "续火花" });""",
        )

    val GREETING =
        BuiltinTemplate(
            id = "greeting",
            name = "通用问候",
            desc = "两句随机：提醒续火花 + 报火花天数",
            body =
                """var who = ctx.io.name || "朋友";
ctx.result.push(ctx.builtin.pick([
  who + "，今天也来续一下火花吧",
  "火花 " + ctx.io.days + " 天啦，" + who + " 别断～"
]));""",
        )

    val ALL = listOf(SPARK_EMOJI, GREETING)

    fun byId(id: String): BuiltinTemplate? = ALL.firstOrNull { it.id == id }
}
