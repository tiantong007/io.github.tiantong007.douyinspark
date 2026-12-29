package com.tiantong.spark.app.ui.v2.comp

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import com.tiantong.spark.R
import android.widget.LinearLayout
import android.widget.TextView
import com.tiantong.spark.app.ui.v2.theme.Tokens

fun Context.lineIcon(resource: Int, color: Int = Tokens.INK): ImageView =
    ImageView(this).apply {
        setImageResource(resource)
        setColorFilter(color)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

fun View.paper(radius: Int = Tokens.R_XL) {
    rounded(Tokens.SURFACE, radius, 1, Tokens.FINE_BORDER)
    elevation = context.dpF(1.5f)
    if (android.os.Build.VERSION.SDK_INT >= 28) {
        outlineAmbientShadowColor = 0x33282420
        outlineSpotShadowColor = 0x33282420
    }
}

class AppBar(context: Context) : LinearLayout(context) {
    private val compact = resources.configuration.screenWidthDp < 360

    init {
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Tokens.BG)
        setPadding(context.dp(if (compact) 14 else 20), context.dp(if (compact) 8 else 12),
            context.dp(if (compact) 10 else 14), context.dp(if (compact) 4 else 8))
        minimumHeight = context.dp(if (compact) 54 else 62)
    }

    fun title(value: String, back: (() -> Unit)? = null, online: Boolean? = null) {
        removeAllViews()
        if (back != null) {
            action(R.drawable.line_left, "返回首页", back)
        }
        addView(context.text(value, if (resources.configuration.screenWidthDp < 360) 20f else 23f, Tokens.INK, bold = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            letterSpacing = -0.02f
        }, if (online == null) context.lp(0, WRAP, 1f, left = if (back == null) 0 else 4) else context.lp(WRAP, WRAP))
        if (online != null) {
            addView(View(context).apply {
                background = context.shape(if (online) 0xFF2BB780.toInt() else Tokens.MUTED, Tokens.R_PILL)
            }, context.lp(6, 6, left = if (compact) 6 else 9, right = 5))
            addView(context.text(if (online) "抖音在线" else "抖音离线", if (compact) 10f else 10.5f,
                if (online) 0xFF57766C.toInt() else Tokens.INK_DIM).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, context.lp(0, WRAP, 1f, right = 4))
        }
    }

    fun action(resource: Int, hint: String, onClick: () -> Unit) {
        val width = if (resources.configuration.screenWidthDp < 360) 35 else 39
        addView(context.lineIcon(resource).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = hint
            setPadding(context.dp((width - 20) / 2), 0, context.dp((width - 20) / 2), 0)
            background = context.getDrawable(android.R.drawable.list_selector_background)
            setOnClickListener { onClick() }
        }, context.lp(width, 42))
    }
}

fun Context.iconTap(
    glyph: Int,
    color: Int = Tokens.INK,
    size: Float = 19f,
    hint: String = "",
    onClick: () -> Unit,
): View =
    icon(glyph, size, color).apply {
        contentDescription = hint
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
    }

fun Context.primaryButton(label: CharSequence, enabled: Boolean = true, onClick: () -> Unit): TextView =
    text(label, 13.5f, Tokens.ON_ACCENT, bold = true).apply {
        gravity = Gravity.CENTER
        minimumHeight = dp(44)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        rounded(if (enabled) Tokens.ACCENT else Tokens.MUTED, Tokens.R_MD)
        isEnabled = enabled
        isClickable = enabled
        if (enabled) setOnClickListener { onClick() }
        layoutParams = lp(MATCH, WRAP, top = 12)
    }

fun Context.ghostButton(label: CharSequence, onClick: () -> Unit): TextView =
    text(label, 13.5f, Tokens.INK).apply {
        gravity = Gravity.CENTER
        minimumHeight = dp(44)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        rounded(Tokens.SURFACE_SUNK, Tokens.R_MD)
        isClickable = true
        setOnClickListener { onClick() }
    }

fun Context.miniButton(
    label: CharSequence,
    primary: Boolean = false,
    onClick: () -> Unit,
): TextView =
    text(label, 12.5f, if (primary) -1 else Tokens.INK, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(13), dp(8), dp(13), dp(8))
        rounded(if (primary) Tokens.ACCENT else Tokens.SEG_BG, 10)
        isClickable = true
        setOnClickListener { onClick() }
    }

fun Context.textAction(label: CharSequence, color: Int = Tokens.ACCENT, onClick: () -> Unit): TextView =
    text(label, 13f, color, bold = true).apply {
        setPadding(dp(8), dp(8), dp(8), dp(8))
        isClickable = true
        setOnClickListener { onClick() }
    }

fun Context.chips(
    labels: List<String>,
    selected: Int,
    onPick: (Int) -> Unit,
): LinearLayout =
    row().apply {
        layoutParams = lp(MATCH, WRAP, top = 16, bottom = 12)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        background = shape(Tokens.SEG_BG, 14)
        labels.forEachIndexed { index, label ->
            val on = index == selected
            addView(
                text(label, if (resources.configuration.screenWidthDp < 360) 11.5f else 12.5f,
                    if (on) Tokens.ACCENT_INK else Tokens.INK_DIM, bold = true).apply {
                    isSelected = on
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, dp(8))
                    if (on) {
                        background = shape(Tokens.SURFACE, 10)
                        elevation = dpF(1.5f)
                    }
                    isClickable = true
                    setOnClickListener { onPick(index) }
                },
                lp(0, WRAP, 1f),
            )
        }
    }

fun Context.tbtn(
    glyph: Int,
    label: CharSequence,
    fire: Boolean = false,
    primary: Boolean = false,
    small: Boolean = false,
    toolbar: Boolean = false,
    onClick: () -> Unit,
): LinearLayout =
    row().apply {
        val ink = when {
            primary -> Tokens.ON_ACCENT
            fire -> Tokens.ACCENT_INK
            toolbar -> 0xFF873512.toInt()
            else -> Tokens.CONTROL_INK
        }
        val fill = when {
            primary -> Tokens.ACCENT
            fire -> Tokens.ACCENT_SOFT
            toolbar -> 0xFFFFF3E7.toInt()
            else -> Tokens.SURFACE_SUNK
        }
        if (toolbar) orientation = LinearLayout.VERTICAL
        val inset = dp(if (toolbar) 6 else 10)
        minimumHeight = dp(if (toolbar) 62 else if (small) 32 else 40)
        setPadding(inset, dp(6), inset, dp(6))
        gravity = Gravity.CENTER
        background = shape(fill, if (small) 10 else if (toolbar) 11 else Tokens.R_MD)
        val side = if (toolbar) 19 else if (small) 14 else 16
        val size = if (toolbar) 12.5f else if (small) 12f else 13f
        addView(lineIcon(glyph, ink), if (toolbar) lp(side, side, bottom = 4) else lp(side, side, right = 4))
        addView(text(label, size, ink, bold = true))
        isClickable = true
        setOnClickListener { onClick() }
    }

fun Context.badge(label: CharSequence, color: Int, tint: Int): TextView =
    text(label, 10.5f, when (color) {
        Tokens.OK -> 0xFF087859.toInt()
        Tokens.WARN -> 0xFF995A07.toInt()
        Tokens.INFO -> 0xFF2963B4.toInt()
        Tokens.MUTED -> Tokens.INK_DIM
        Tokens.DANGER -> Tokens.STATUS_ALERT
        else -> color
    }, bold = true).apply {
        setPadding(dp(7), dp(2), dp(7), dp(2))
        rounded(tint, 6)
        gravity = Gravity.CENTER
    }

fun Context.emptyState(glyph: Int, title: String, hint: String = ""): LinearLayout =
    column().apply {
        gravity = Gravity.CENTER
        setPadding(dp(15), dp(24), dp(15), dp(24))
        layoutParams = lp(MATCH, WRAP)
        addView(lineIcon(glyph, if (glyph == Tokens.Icon.CHECK) Tokens.OK else Tokens.INK_DIM), lp(24, 24).also { it.gravity = Gravity.CENTER })
        addView(
            text(title, 14f, Tokens.INK, bold = true).apply { gravity = Gravity.CENTER },
            lp(WRAP, WRAP, top = 6).also { it.gravity = Gravity.CENTER },
        )
        if (hint.isNotBlank()) {
            addView(
                text(hint, Tokens.T_SUB, Tokens.INK_DIM).apply { gravity = Gravity.CENTER },
                lp(MATCH, WRAP, top = 6).also { it.gravity = Gravity.CENTER },
            )
        }
    }

fun Context.note(value: CharSequence, color: Int = Tokens.WARN, tint: Int = Tokens.WARN_SOFT): LinearLayout =
    row().apply {
        setPadding(dp(14), dp(11), dp(14), dp(11))
        rounded(tint, 10)
        layoutParams = lp(MATCH, WRAP, top = 12)
        addView(View(context).apply { setBackgroundColor(color) }, lp(3, MATCH).also { it.rightMargin = dp(10) })
        addView(text(value, Tokens.T_SUB, Tokens.INK).apply { setLineSpacing(dpF(3f), 1f) }, lp(0, WRAP, 1f))
    }

fun Context.sectionLabel(value: CharSequence): TextView =
    text(value, Tokens.T_SECTION, Tokens.INK, bold = true).apply {
        setPadding(dp(2), dp(17), dp(2), dp(9))
        layoutParams = lp(MATCH, WRAP)
    }

fun Context.sectionHeader(title: String, count: String = "", action: View? = null): LinearLayout =
    row().apply {
        layoutParams = lp(MATCH, WRAP, top = 17, bottom = 9)
        minimumHeight = dp(26)
        setPadding(dp(2), 0, dp(2), 0)
        addView(text(title, Tokens.T_SECTION, Tokens.INK, true))
        addView(text(count, 12f, Tokens.INK_DIM), lp(0, WRAP, 1f, left = 7))
        if (action != null) addView(action)
    }

fun Context.panel(vertical: Int = 0): LinearLayout =
    column().apply {
        val inset = dp(if (resources.configuration.screenWidthDp < 356) 11 else 15)
        setPadding(inset, dp(vertical), inset, dp(vertical))
        paper()
    }

fun Context.tileIcon(glyph: Int, tone: Int = 0, inset: Int = 8): ImageView {
    val (ink, fill) = when (tone % 5) {
        1 -> 0xFF36659D.toInt() to 0xFFEDF3FF.toInt()
        2 -> Tokens.MINT to 0xFFE7F6EF.toInt()
        3 -> 0xFF7651A7.toInt() to 0xFFF2EDFF.toInt()
        4 -> 0xFF976023.toInt() to 0xFFFFF2D9.toInt()
        else -> Tokens.ACCENT_INK to Tokens.ACCENT_SOFT
    }
    return lineIcon(glyph, ink).apply {
        pad(inset)
        background = shape(fill, if (inset < 8) 9 else 11)
    }
}

fun Context.detailText(title: String, subtitle: String = "", singleLine: Boolean = false): LinearLayout =
    column().apply {
        addView(text(title, 14f, Tokens.INK, true))
        if (subtitle.isNotBlank()) addView(text(subtitle, 12f, Tokens.INK_DIM), lp(MATCH, WRAP, top = 2))
        if (singleLine) for (i in 0 until childCount) {
            (getChildAt(i) as TextView).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        }
    }

fun Context.card(pad: Int = 15): LinearLayout =
    column().apply {
        setPadding(dp(16), dp(pad), dp(16), dp(pad))
        paper(Tokens.R_LG)
        layoutParams = lp(MATCH, WRAP, top = Tokens.CARD_GAP)
    }

fun iconChipColor(glyph: Int): Int =
    when (glyph) {
        Tokens.Icon.FIRE, Tokens.Icon.REFRESH, Tokens.Icon.PLAY -> Tokens.ACCENT
        Tokens.Icon.SHIELD, Tokens.Icon.CHECK, Tokens.Icon.CALENDAR, Tokens.Icon.BACK -> Tokens.OK
        Tokens.Icon.BOOK, Tokens.Icon.LINK, Tokens.Icon.SERVER, Tokens.Icon.TEMPLATE, Tokens.Icon.CLOCK, Tokens.Icon.MAIL, Tokens.Icon.INFO -> Tokens.INFO
        Tokens.Icon.TRASH, Tokens.Icon.CLOSE, Tokens.Icon.WARNING, Tokens.Icon.MUTE, Tokens.Icon.HEAL -> Tokens.DANGER
        Tokens.Icon.SEND, Tokens.Icon.SWAP -> Tokens.WARN
        else -> Tokens.INK_DIM
    }

fun Context.iconChip(glyph: Int, color: Int = iconChipColor(glyph)): ImageView =
    lineIcon(glyph, color).apply {
        setPadding(dp(6), dp(6), dp(6), dp(6))
        background = shape((color and 0x00FFFFFF) or 0x16000000, 9)
    }

internal data class SettingTitle(val value: String)

fun Context.settingRow(
    glyph: Int,
    title: CharSequence,
    subtitle: CharSequence = "",
    value: CharSequence = "",
    color: Int = Tokens.INK,
    glyphColor: Int = Tokens.INK_DIM,
    enabled: Boolean = true,
    indent: Int = 0,
    onClick: (() -> Unit)? = null,
): LinearLayout =
    row().apply {
        gravity = Gravity.CENTER_VERTICAL
        tag = SettingTitle(title.toString())
        alpha = if (enabled) 1f else 0.38f
        setPadding(dp(indent), dp(11), dp(4), dp(11))
        layoutParams = lp(MATCH, WRAP)
        if (glyph != 0) {
            val fg = if (glyphColor == Tokens.INK_DIM) iconChipColor(glyph) else glyphColor
            addView(iconChip(glyph, color = fg), lp(28, 28).also { it.rightMargin = dp(10) })
        }
        addView(
            column().apply {
                addView(text(title, Tokens.T_BODY, color))
                if (subtitle.isNotBlank()) {
                    addView(text(subtitle, Tokens.T_SUB, Tokens.INK_DIM), lp(MATCH, WRAP, top = 3))
                }
            },
            lp(0, WRAP, 1f),
        )
        if (value.isNotBlank()) addView(text(value, Tokens.T_SUB, Tokens.INK_DIM), lp(WRAP, WRAP).also { it.leftMargin = dp(8) })
        if (onClick != null && enabled) {
            addView(lineIcon(R.drawable.line_chev, Tokens.INK_FAINT), lp(15, 15).also { it.leftMargin = dp(6) })
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

fun Context.selectionDot(checked: Boolean): ImageView =
    lineIcon(R.drawable.line_check, if (checked) Tokens.ON_ACCENT else android.graphics.Color.TRANSPARENT).apply {
        isSelected = checked
        setPadding(dp(3), dp(3), dp(3), dp(3))
        rounded(if (checked) Tokens.ACCENT else Tokens.SURFACE, Tokens.R_PILL, 1,
            if (checked) Tokens.ACCENT else Tokens.CHEV)
    }

fun Context.choiceRow(label: CharSequence, checked: Boolean, onClick: () -> Unit): LinearLayout =
    row().apply {
        isSelected = checked
        minimumHeight = dp(48)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = shape(if (checked) Tokens.ACCENT_SOFT else Tokens.WELL, Tokens.R_MD)
        addView(text(label, 14f, if (checked) Tokens.ACCENT_INK else Tokens.INK, checked), lp(0, WRAP, 1f, right = 8))
        addView(selectionDot(checked), lp(20, 20))
        setOnClickListener { onClick() }
        layoutParams = lp(MATCH, WRAP, top = 6)
    }

fun Context.nextAction(label: String, color: Int = Tokens.ACCENT_INK, onClick: () -> Unit) =
    row().apply {
        gravity = Gravity.CENTER
        minimumHeight = dp(40)
        addView(text(label, 13f, color, bold = true))
        addView(lineIcon(R.drawable.line_chev, color), lp(14, 14, left = 4))
        setOnClickListener { onClick() }
    }

fun View.scrollPageTo(anchor: View? = null) {
    post {
        val scroll = parent as? android.widget.ScrollView ?: return@post
        val bounds = android.graphics.Rect()
        if (anchor != null && anchor.isAttachedToWindow) {
            anchor.getDrawingRect(bounds)
            scroll.offsetDescendantRectToMyCoords(anchor, bounds)
        }
        scroll.smoothScrollTo(0, bounds.top)
    }
}

private val stickerPattern = Regex("""type:\s*['"]emoji|STICKER:""")
private val textPattern = Regex("""push\(\s*["']|builtin\.pick""")

internal fun isStickerTemplate(program: String): Boolean =
    stickerPattern.containsMatchIn(program) && !textPattern.containsMatchIn(program)
