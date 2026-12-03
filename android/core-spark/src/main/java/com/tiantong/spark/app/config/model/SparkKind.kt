package com.tiantong.spark.app.config.model

enum class SparkKind(
    val label: String,
) {

    LIT("已燃"),

    WAITING("待续"),

    RELIGHT_VANISH("待重燃·倒计时"),

    RELIGHT("重燃中"),

    LIGHTABLE("可点亮"),

    NONE("无火花"),
    ;

    companion object {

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
