package com.tiantong.spark.app.ui.v2.theme

import com.tiantong.spark.R
import android.graphics.Typeface

object Tokens {

    val BG = 0xFFFAF8F5.toInt()
    val SURFACE = 0xFFFFFFFF.toInt()
    val SURFACE_SUNK = 0xFFF2F1EF.toInt()
    val WELL = 0xFFF8F7F5.toInt()
    val ACCENT_INK = 0xFFB33E19.toInt()
    val FINE_BORDER = 0x09242429
    val INK = 0xFF262422.toInt()
    val INK_DIM = 0xFF73716F.toInt()
    val INK_FAINT = 0xFFB9BEC8.toInt()
    val LINE = 0x10202736

    val ACCENT = 0xFFEE572A.toInt()
    val ACCENT_SOFT = 0x1AEE572A
    val BANNER_COLORS = intArrayOf(0xFFFFECD9.toInt(), 0xFFFFDDB9.toInt(), 0xFFFFBF82.toInt())
    val BANNER_INK = 0xFF652B13.toInt()
    val BANNER_SUB = 0xFF8B4D2E.toInt()
    val MINT = 0xFF10765B.toInt()
    val NEGATIVE = 0xFFBF413C.toInt()
    val OK = 0xFF12B886.toInt()
    val OK_SOFT = 0x1412B886
    val WARN = 0xFFF59E0B.toInt()
    val WARN_SOFT = 0x1AF59E0B
    val DANGER = 0xFFE5484D.toInt()
    val DANGER_SOFT = 0x14E5484D
    val INFO = 0xFF3B82F6.toInt()
    val INFO_SOFT = 0x143B82F6
    val ON_ACCENT = 0xFFFFFFFF.toInt()
    val CONTROL_INK = 0xFF4A4E58.toInt()
    val STATUS_OFF = 0xFF8A8F98.toInt()
    val CARD_BORDER = 0x12000000

    val STATUS_LABEL = 0x8F14161C.toInt()
    val STATUS_OK = 0xFF0E9F76.toInt()
    val STATUS_WAIT = 0xFFC27C00.toInt()
    val STATUS_ALERT = 0xFFD93A57.toInt()
    val MEDIA_START = 0xFF1B1D24.toInt()
    val MEDIA_END = 0xFF2B2F3A.toInt()
    val ON_MEDIA_DIM = 0x9EFFFFFF.toInt()
    val SEG_BG = 0xFFEBE9E5.toInt()
    val SWITCH_OFF = 0xFFDDE0E6.toInt()
    val CHEV = 0xFFC3C7CF.toInt()

    val EDITOR_BG = WELL
    val EDITOR_TEXT = 0xFF263346.toInt()
    val EDITOR_DIM = 0xFF6B7280.toInt()

    val MUTED = 0xFFA0A5B0.toInt()
    val MUTED_SOFT = 0x0D000000

    const val R_SM = 8
    const val R_MD = 12
    const val R_LG = 16
    const val R_XL = 20
    const val R_SHEET = 24
    const val R_PILL = 100

    const val T_TITLE = 19f
    const val T_SECTION = 16f
    const val T_BODY = 15f
    const val T_SUB = 13f
    const val T_TINY = 11f
    const val T_METRIC = 22f
    const val T_STATUS = 10f
    const val T_MONO = 13f
    const val SEARCH_HEIGHT = 40
    const val CARD_GAP = 10

    object Icon {
        val FIRE = R.drawable.line_flame
        val TEMPLATE = R.drawable.line_stacks
        val GEAR = R.drawable.line_tune
        val CHEVRON = R.drawable.line_chev
        val GRAPH = R.drawable.line_graph
        val CLONE = R.drawable.line_copy
        val VARS = R.drawable.line_code
        val PREVIEW = R.drawable.line_preview
        val BOOK = R.drawable.line_docs
        val SERVER = R.drawable.line_grid
        val INFO = R.drawable.line_info
        val CHECK = R.drawable.line_check
        val CLOSE = R.drawable.line_close
        val SEARCH = R.drawable.line_search
        val REFRESH = R.drawable.line_refresh
        val PLAY = R.drawable.line_play
        val COPY = R.drawable.line_copy
        val TRASH = R.drawable.line_trash
        val LINK = R.drawable.line_link
        val MENU = R.drawable.line_menu
        val SHIELD = R.drawable.line_shield
        val ROSTER = R.drawable.line_list
        val PET = R.drawable.line_pet
        val CLOCK = R.drawable.line_clock
        val CALENDAR = R.drawable.line_calendar
        val SWAP = R.drawable.line_swap
        val HEAL = R.drawable.line_heal
        val PEOPLE = R.drawable.line_people
        val WARNING = R.drawable.line_alert
        val BACK = R.drawable.line_back
        val MUTE = R.drawable.line_mute
        val MAIL = R.drawable.line_mail
        val SETTINGS = R.drawable.line_settings
        val SEND = R.drawable.line_send
        val OFF = R.drawable.line_flame_off
    }

    private var monoFace: Typeface? = null

    fun monoFont(): Typeface =
        monoFace ?: runCatching { Typeface.create("monospace", Typeface.NORMAL) }
            .getOrDefault(Typeface.MONOSPACE)
            .also { monoFace = it }
}
