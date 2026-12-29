package com.tiantong.spark.app.ui.v2.comp

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.tiantong.spark.app.ui.v2.theme.Tokens

class Sheet private constructor(
    private val dialog: Dialog,
    val body: LinearLayout,
    private val footer: LinearLayout,
    private val picker: Boolean,
) {

    fun dismiss() {
        runCatching { dialog.dismiss() }
    }

    fun footerButton(
        label: CharSequence,
        primary: Boolean = true,
        danger: Boolean = false,
        onClick: (Sheet) -> Unit,
    ): TextView {
        val ctx = body.context
        val button = if (primary) ctx.primaryButton(label) {} else ctx.ghostButton(label) {}
        if (danger) button.background = ctx.shape(Tokens.DANGER, Tokens.R_MD)
        button.setOnClickListener { onClick(this) }
        footer.visibility = View.VISIBLE
        val gap = if (footer.childCount == 0) 0 else 8
        val stretch = primary || picker
        if (picker) {
            button.minimumHeight = ctx.dp(40)
            button.setTypeface(button.typeface, android.graphics.Typeface.BOLD)
            button.textSize = 13f
        }
        footer.addView(button, ctx.lp(if (stretch) 0 else WRAP, WRAP, if (stretch) 1f else 0f, left = gap))
        return button
    }

    companion object {

        fun open(
            activity: Activity,
            title: CharSequence,
            subtitle: CharSequence = "",
            scrollBody: Boolean = true,
            picker: Boolean = false,
            editor: Boolean = false,
            build: (LinearLayout) -> Unit,
        ): Sheet {
            val dialog = Dialog(activity)
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

            val root = object : LinearLayout(activity) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val fraction = if (picker) 0.83f else 0.86f
                    val viewport = activity.window.decorView.rootWindowInsets?.let { insets ->
                        @Suppress("DEPRECATION")
                        (activity.window.decorView.height - insets.systemWindowInsetTop - insets.systemWindowInsetBottom)
                    }?.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
                    val limit = (viewport * fraction).toInt()
                    val available = MeasureSpec.getSize(heightMeasureSpec)
                    val height = if (available > 0) minOf(limit, available) else limit
                    super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
                }
            }.apply { orientation = LinearLayout.VERTICAL }
            root.background = activity.topRounded(Tokens.SURFACE, Tokens.R_SHEET).apply {
                if (editor) {
                    orientation = android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
                    colors = intArrayOf(0xFFFFE7D0.toInt(), 0xFFFFF9F2.toInt(), -1, -1)
                } else if (picker) {
                    orientation = android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM
                    colors = intArrayOf(0xFFFFF0E0.toInt(), 0xFFFFFCF8.toInt(), 0xFFFFFCF8.toInt(), 0xFFFFFCF8.toInt())
                }
            }

            root.addView(
                View(activity).apply { rounded(Tokens.SWITCH_OFF, Tokens.R_PILL) },
                activity.lp(38, 4, top = 8).also { it.gravity = Gravity.CENTER_HORIZONTAL },
            )

            val header = activity.row().apply {
                setPadding(activity.dp(18), activity.dp(12), activity.dp(10), activity.dp(4))
            }
            header.addView(
                activity.column().apply {
                    addView(activity.text(title, 17f, if (editor) 0xFF703217.toInt() else Tokens.INK, bold = true).apply {
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                    if (subtitle.isNotBlank()) {
                        addView(activity.text(subtitle, if (picker) 12f else Tokens.T_SUB, Tokens.INK_DIM), activity.lp(MATCH, WRAP, top = 3))
                    }
                },
                activity.lp(0, WRAP, 1f),
            )
            header.addView(
                activity.lineIcon(Tokens.Icon.CLOSE, Tokens.INK_DIM).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    contentDescription = "关闭"
                    pad(8)
                    background = activity.shape(if (editor) 0x88FFFFFF.toInt() else Tokens.SURFACE_SUNK, Tokens.R_PILL)
                    setOnClickListener { dialog.dismiss() }
                },
                activity.lp(32, 32, left = 8, right = 5),
            )
            root.addView(header, activity.lp(MATCH, WRAP, bottom = if (editor) 0 else 5))
            if (!picker && !editor) root.addView(activity.divider(), activity.lp(MATCH, 1, left = 16, right = 16))

            val inset = activity.dp(if (picker && activity.resources.configuration.screenWidthDp < 356) 12 else 16)
            val body = activity.column().apply {
                setPadding(inset, activity.dp(if (picker) 8 else 14), inset, activity.dp(if (picker) 0 else 18))
            }
            val content = if (scrollBody) ScrollView(activity).apply {
                addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
            } else body
            root.addView(content, activity.lp(MATCH, 0, 1f))

            val footer = activity.row().apply {
                visibility = View.GONE
                val side = activity.dp(if (picker) 16 else 14)
                setPadding(side, activity.dp(if (picker) 6 else 12), side, activity.dp(if (picker) 10 else 12))
            }
            root.addView(footer, activity.lp(MATCH, WRAP))

            build(body)

            dialog.setContentView(root)
            dialog.window?.let { window ->
                window.setBackgroundDrawableResource(android.R.color.transparent)
                window.setLayout(MATCH, WRAP)
                window.setGravity(Gravity.BOTTOM)
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setDimAmount(if (picker) 0.42f else 0.36f)
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                val attrs = window.attributes
                attrs.width = MATCH
                window.attributes = attrs
            }
            dialog.setOnShowListener {
                dialog.window?.setLayout(MATCH, WRAP)
            }
            runCatching { dialog.show() }
            return Sheet(dialog, body, footer, picker)
        }
    }
}

fun Context.tip(message: CharSequence, long: Boolean = false) {
    runCatching { Toast.makeText(this, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show() }
}

fun Activity.confirm(
    title: CharSequence,
    message: CharSequence,
    positive: CharSequence = "确定",
    negative: CharSequence = "取消",
    danger: Boolean = false,
    onOk: () -> Unit,
) {
    val sheet = Sheet.open(this, title) { body ->
        body.addView(note(message, if (danger) Tokens.DANGER else Tokens.ACCENT,
            if (danger) Tokens.DANGER_SOFT else Tokens.WELL))
    }
    sheet.footerButton(negative, false) { it.dismiss() }
    sheet.footerButton(positive, danger = danger) { it.dismiss(); onOk() }
}

fun Activity.pick(title: String, items: List<String>, selected: Int = -1, onPick: (Int) -> Unit) {
    if (items.isEmpty()) return
    lateinit var sheet: Sheet
    sheet = Sheet.open(this, title) { body ->
        items.forEachIndexed { index, label ->
            body.addView(choiceRow(label, index == selected) {
                sheet.dismiss()
                onPick(index)
            })
        }
    }
    sheet.footerButton("取消", false) { it.dismiss() }
}

fun Activity.prompt(
    title: String, hint: String, initial: String = "", numeric: Boolean = false,
    action: String = "保存", validate: (String) -> String? = { if (it.isEmpty()) "请填写内容" else null },
    onSave: (String) -> Unit,
) {
    val input = field(hint, initial, numeric).apply {
        setSingleLine()
        setSelection(text.length)
        contentDescription = title
    }
    val error = text("", 12f, Tokens.DANGER).apply { visibility = View.GONE }
    val sheet = Sheet.open(this, title, hint) { body ->
        body.addView(input)
        body.addView(error, lp(MATCH, WRAP, top = 6))
    }
    sheet.footerButton("取消", false) { it.dismiss() }
    val save = sheet.footerButton(action) {
        val value = input.text.toString().trim()
        val warning = validate(value)
        if (warning != null) {
            error.text = warning
            error.visibility = View.VISIBLE
            input.requestFocus()
        } else {
            it.dismiss()
            onSave(value)
        }
    }
    input.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
    input.setOnEditorActionListener { _, id, _ ->
        id == android.view.inputmethod.EditorInfo.IME_ACTION_DONE && save.performClick()
    }
}

fun Context.formHint(value: CharSequence): TextView =
    text(value, Tokens.T_TINY, Tokens.INK_DIM).apply {
        setLineSpacing(dpF(2f), 1f)
        layoutParams = lp(MATCH, WRAP, top = 6)
    }
