package com.tiantong.spark.app.ui.v2.comp

import android.content.Context
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import com.tiantong.spark.R
import android.util.TypedValue
import android.widget.EditText
import android.widget.LinearLayout
import com.tiantong.spark.app.ui.v2.theme.Tokens

fun Context.searchField(
    prompt: String,
    initial: String = "",
    fill: Int = Tokens.SURFACE_SUNK,
    onChange: (String) -> Unit,
): LinearLayout =
    row().apply search@{
        background = shape(fill, 13)
        setPadding(dp(12), 0, dp(8), 0)
        addView(lineIcon(R.drawable.line_search, Tokens.INK_DIM), lp(18, 18, right = 8))
        val clear = lineIcon(R.drawable.line_close, Tokens.INK_DIM).apply {
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = "清空搜索"
            setPadding(dp(8), dp(8), dp(8), dp(8))
            visibility = if (initial.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        }
        addView(EditText(this@searchField).apply {
            clear.setOnClickListener { text.clear() }
            hint = prompt
            setText(initial)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            textSize = 13f
            setTextColor(Tokens.INK)
            setHintTextColor(Tokens.INK_DIM)
            background = null
            setPadding(0, 0, 0, 0)
            setOnFocusChangeListener { _, focused ->
                this@search.background = shape(fill, 13).apply {
                    if (focused) setStroke(dp(1), Tokens.ACCENT)
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    clear.visibility = if (s.isNullOrEmpty()) android.view.View.GONE else android.view.View.VISIBLE
                    onChange(s.toString())
                }
            })
        }, lp(0, Tokens.SEARCH_HEIGHT, 1f))
        addView(clear, lp(32, 32))
    }

fun Context.field(
    hint: CharSequence = "",
    value: String = "",
    numeric: Boolean = false,
    password: Boolean = false,
): EditText =
    EditText(this).apply {
        this.hint = hint
        setText(value)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.T_BODY)
        setTextColor(Tokens.INK)
        setHintTextColor(Tokens.INK_FAINT)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        rounded(Tokens.SURFACE_SUNK, Tokens.R_MD)
        setOnFocusChangeListener { _, focused ->
            rounded(Tokens.SURFACE_SUNK, Tokens.R_MD, if (focused) 1 else 0, Tokens.ACCENT)
        }
        backgroundTintList = null
        if (numeric) inputType = InputType.TYPE_CLASS_NUMBER
        if (password) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        layoutParams = lp(MATCH, WRAP, top = 6)
    }

fun Context.scriptField(
    value: String = "",
    hint: CharSequence = "在这里写脚本…",
    minLines: Int = 5,
): EditText =
    EditText(this).apply {
        this.hint = hint
        setText(value)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(Tokens.EDITOR_TEXT)
        setHintTextColor(Tokens.EDITOR_DIM)
        typeface = Tokens.monoFont()
        gravity = android.view.Gravity.TOP or android.view.Gravity.START
        setPadding(dp(15), dp(15), dp(15), dp(15))
        setLineSpacing(0f, 1.5f)
        rounded(Tokens.SURFACE, 14, 1, 0xFFEFD9C8.toInt())
        setOnFocusChangeListener { _, focused ->
            rounded(Tokens.SURFACE, 14, 1, if (focused) Tokens.ACCENT else 0xFFEFD9C8.toInt())
        }
        backgroundTintList = null
        this.minLines = minLines
        this.minHeight = dp(163)
        setHorizontallyScrolling(false)
        isSingleLine = false
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        layoutParams = lp(MATCH, WRAP, top = 8)
    }

fun Context.selectRow(
    label: CharSequence,
    value: CharSequence,
    onClick: () -> Unit,
): LinearLayout =
    row().apply {
        setPadding(0, dp(9), 0, dp(9))
        layoutParams = lp(MATCH, WRAP)
        addView(text(label, 13.5f, Tokens.INK), lp(0, WRAP, 1f))
        addView(text(value, 12.5f, Tokens.INK_DIM), lp(WRAP, WRAP, right = 6))
        addView(lineIcon(R.drawable.line_chev, Tokens.CHEV), lp(14, 14))
        isClickable = true
        setOnClickListener { onClick() }
    }

fun Context.toggleRow(
    label: CharSequence,
    hint: CharSequence = "",
    checked: Boolean,
    glyph: Int = 0,
    glyphColor: Int = Tokens.INK_DIM,
    enabled: Boolean = true,
    indent: Int = 0,
    onChange: (Boolean) -> Unit,
): LinearLayout =
    row().apply {
        tag = SettingTitle(label.toString())
        alpha = if (enabled) 1f else 0.38f
        setPadding(dp(indent), dp(10), 0, dp(10))
        layoutParams = lp(MATCH, WRAP)
        gravity = android.view.Gravity.CENTER_VERTICAL
        if (glyph != 0) {
            val fg = if (glyphColor == Tokens.INK_DIM) iconChipColor(glyph) else glyphColor
            addView(iconChip(glyph, color = fg), lp(28, 28).also { it.rightMargin = dp(10) })
        }
        addView(
            column().apply {
                addView(text(label, 14f, Tokens.INK))
                if (hint.isNotBlank()) {
                    addView(text(hint, 11.5f, Tokens.INK_DIM), lp(MATCH, WRAP, top = 3))
                }
            },
            lp(0, WRAP, 1f),
        )
        addView(switchChip(checked, onChange, enabled), lp(44, 26, left = 8))
    }

fun Context.stepperRow(
    label: CharSequence,
    hint: CharSequence,
    options: List<String>,
    selected: Int,
    onPick: (Int) -> Unit,
): LinearLayout =
    row().apply {
        setPadding(0, dp(10), 0, dp(10))
        layoutParams = lp(MATCH, WRAP)
        gravity = android.view.Gravity.CENTER_VERTICAL
        addView(
            column().apply {
                addView(text(label, 14f, Tokens.INK))
                if (hint.isNotBlank()) addView(text(hint, 11.5f, Tokens.INK_DIM), lp(MATCH, WRAP, top = 3))
            },
            lp(0, WRAP, 1f),
        )
        addView(
            row().apply {
                options.forEachIndexed { index, label2 ->
                    val on = index == selected
                    addView(
                        text(label2, 12f, if (on) Tokens.ON_ACCENT else Tokens.INK_DIM, bold = on).apply {
                            setPadding(dp(11), dp(6), dp(11), dp(6))
                            rounded(if (on) Tokens.ACCENT else Tokens.SURFACE_SUNK, Tokens.R_PILL)
                            isClickable = true
                            setOnClickListener { onPick(index) }
                        },
                        lp(WRAP, WRAP, left = 6),
                    )
                }
            },
            lp(WRAP, WRAP),
        )
    }
