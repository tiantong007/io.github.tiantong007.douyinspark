package com.tiantong.spark.app.ui.v2.theme

import android.content.Context
import android.graphics.Typeface

object Tokens {

    val BG = 0xFFF4F5F7.toInt()
    val SURFACE = 0xFFFFFFFF.toInt()
    val SURFACE_SUNK = 0xFFEDEFF3.toInt()
    val INK = 0xFF14161C.toInt()
    val INK_DIM = 0xFF8A8F9A.toInt()
    val INK_FAINT = 0xFFB9BEC8.toInt()
    val LINE = 0x14000000

    val ACCENT = 0xFFFE2C55.toInt()
    val ACCENT_SOFT = 0x14FE2C55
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
    val SEG_BG = 0xFFE7E9EE.toInt()
    val SWITCH_OFF = 0xFFDDE0E6.toInt()
    val CHEV = 0xFFC3C7CF.toInt()

    val EDITOR_BG = 0xFF17191F.toInt()
    val EDITOR_TEXT = 0xFFE4E6EB.toInt()
    val EDITOR_DIM = 0xFF6B7280.toInt().toInt()

    val MUTED = 0xFFA0A5B0.toInt()
    val MUTED_SOFT = 0x0D000000

    const val R_SM = 8
    const val R_MD = 12
    const val R_LG = 16
    const val R_XL = 20
    const val R_SHEET = 24
    const val R_PILL = 100

    const val T_TITLE = 19f
    const val T_SECTION = 13f
    const val T_BODY = 15f
    const val T_SUB = 13f
    const val T_TINY = 11f
    const val T_METRIC = 22f
    const val T_STATUS = 10f
    const val T_MONO = 13f
    const val CARD_GAP = 10

    object Icon {
        const val FIRE = "\ueaf2"
        const val TEMPLATE = "\ueaf0"
        const val GEAR = "\ueb51"
        const val CHEVRON = "\ueab6"
        const val GRAPH = "\ueb03"
        const val WAND = "\uebcf"
        const val CLONE = "\uea78"
        const val SELECT = "\ueb85"
        const val VARS = "\uebb8"
        const val PREVIEW = "\ueb2f"
        const val BOOK = "\ueaa4"
        const val SERVER = "\ueba2"
        const val INFO = "\uea74"
        const val CHECK = "\ueab2"
        const val CLOSE = "\uea76"
        const val SEARCH = "\uea6d"
        const val REFRESH = "\ueb37"
        const val PLAY = "\ueb2c"
        const val COPY = "\uebcc"
        const val TRASH = "\uea81"
        const val LINK = "\ueb15"
        const val MENU = "\ueb94"
        const val LOCK = "\uea75"
        const val SHIELD = "\uebe0"
    }

    private var iconFace: Typeface? = null

    fun iconFont(context: Context): Typeface =
        iconFace ?: runCatching { Typeface.createFromAsset(context.assets, "fonts/codicon.ttf") }
            .getOrDefault(Typeface.DEFAULT)
            .also { iconFace = it }

    private var monoFace: Typeface? = null

    fun monoFont(): Typeface =
        monoFace ?: runCatching { Typeface.create("monospace", Typeface.NORMAL) }
            .getOrDefault(Typeface.MONOSPACE)
            .also { monoFace = it }
}
