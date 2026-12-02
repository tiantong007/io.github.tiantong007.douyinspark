package com.tiantong.spark.app.config.model

/**
 * 抖音火焰状态分类。只做「状态 → 分类」的纯映射，不参与“要不要续”的规则判定，
 * 也不改变真实状态展示。字符串常量集中在这里，避免 `"可点亮"` 之类的字面量散落各处。
 */
enum class SparkKind(
    val label: String,
) {
    /** 今天已互动，火焰亮着。 */
    LIT("已燃"),

    /** 今天还没互动，火焰变灰，今天必须发。 */
    WAITING("待续"),

    /** 待重燃且还在恢复窗口内，带「N 天后消失」文案。 */
    RELIGHT_VANISH("待重燃·倒计时"),

    /** 待重燃、恢复中（重燃中 x/y）。 */
    RELIGHT("重燃中"),

    /** 没有火焰，但可以重新点亮。 */
    LIGHTABLE("可点亮"),

    /** 没有火焰，也不能点亮。 */
    NONE("无火花"),
    ;

    companion object {
        /** 抖音「可点亮」文案常量。 */
        const val TEXT_LIGHTABLE = "可点亮"

        fun of(
            hasSpark: Boolean,
            state: Int,
            stateText: String,
            expireText: String = "",
        ): SparkKind =
            when {
                !hasSpark && stateText.contains(TEXT_LIGHTABLE) -> LIGHTABLE
                !hasSpark -> NONE
                state == 1 -> LIT
                state == 3 && expireText.isNotBlank() -> RELIGHT_VANISH
                state == 3 -> RELIGHT
                else -> WAITING
            }
    }
}
