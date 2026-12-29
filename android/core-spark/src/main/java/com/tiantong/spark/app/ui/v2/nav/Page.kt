package com.tiantong.spark.app.ui.v2.nav

import android.view.View
import com.tiantong.spark.app.ui.v2.theme.Tokens
import java.util.concurrent.ConcurrentHashMap

enum class Page(val label: String, val glyph: Int) {
    HOME("今天", Tokens.Icon.FIRE),
    ROSTER("会话名单", Tokens.Icon.ROSTER),
    TEMPLATES("续火花模板", Tokens.Icon.TEMPLATE),
    SETTINGS("续火花设置", Tokens.Icon.GEAR),
    PET("精灵", Tokens.Icon.PET),
    MEDIA("媒体明细", Tokens.Icon.PLAY),
    RELATION("关系变化", Tokens.Icon.PEOPLE),
    TOOLS("工具台", Tokens.Icon.SERVER),
    DEBUG("调试", Tokens.Icon.VARS),
    DOCS("使用文档", Tokens.Icon.BOOK),
    ;

    val drawerLabel: String get() = if (this == HOME) "今日清单" else label

    companion object {

        @Volatile
        var toolsVisible: Boolean = false

        val main: List<Page>
            get() = entries.filter {
                if (it == DOCS) return@filter false
                if (it == PET) return@filter PageFactoryRegistry.isRegistered(PET)
                if (it == TOOLS || it == DEBUG || it == MEDIA || it == RELATION) return@filter toolsVisible
                true
            }
    }
}

object PageFactoryRegistry {
    private val factories = ConcurrentHashMap<Page, (Shell) -> PageView>()

    fun register(page: Page, factory: (Shell) -> PageView) {
        factories[page] = factory
    }

    fun isRegistered(page: Page): Boolean = factories.containsKey(page)

    fun create(page: Page, shell: Shell): PageView? = factories[page]?.invoke(shell)
}

interface PetPage : PageView {
    fun refreshPets()
}

interface PageView {

    fun root(): View

    fun refresh()

}

data class DrawerItem(
    val page: Page,
    val count: Int = 0,
)
