package com.tiantong.spark.app.ui.v2.nav

import android.view.View
import com.tiantong.spark.app.ui.v2.theme.Tokens

enum class Page(val label: String, val glyph: String) {
    HOME("状态看板", Tokens.Icon.FIRE),
    TEMPLATES("续火花模板", Tokens.Icon.TEMPLATE),
    SETTINGS("续火花设置", Tokens.Icon.GEAR),
    PET("精灵", Tokens.Icon.FIRE),
    MEDIA("媒体明细", Tokens.Icon.PLAY),
    RELATION("关系变化", Tokens.Icon.LINK),
    TOOLS("工具台", Tokens.Icon.SERVER),
    DEBUG("调试", Tokens.Icon.GRAPH),
    DOCS("使用文档", Tokens.Icon.BOOK),
    ;

    val drawerLabel: String get() = if (this == HOME) "状态看板" else label

    companion object {

        @Volatile
        var toolsVisible: Boolean = false

        val main: List<Page>
            get() = entries.filter {
                if (it == DOCS) return@filter false
                if (it == TOOLS || it == DEBUG || it == MEDIA || it == RELATION || it == PET) return@filter toolsVisible
                true
            }
    }
}

interface PageView {

    fun root(): View

    fun refresh()

}

data class DrawerItem(
    val page: Page,
    val count: Int = 0,
)
