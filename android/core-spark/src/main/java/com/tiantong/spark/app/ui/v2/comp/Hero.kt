package com.tiantong.spark.app.ui.v2.comp

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.tiantong.spark.app.ui.v2.theme.Tokens

data class HeroMetric(val label: String, val value: String, val color: Int = Tokens.INK) {
    constructor(label: String, value: Int, color: Int = Tokens.INK) : this(label, value.toString(), color)
}

class Hero(context: Context, title: String, status: String, statusColor: Int) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        layoutParams = context.lp(MATCH, WRAP, top = Tokens.CARD_GAP)
        setPadding(context.dp(14), context.dp(14), context.dp(14), context.dp(12))
        rounded(Tokens.SURFACE, Tokens.R_XL)
        elevation = context.dpF(2f)
        val rgb = statusColor and 0x00FFFFFF
        addView(context.row().apply {
            addView(View(context).apply {
                rounded(statusColor, Tokens.R_PILL, 3, rgb or 0x29000000)
            }, context.lp(12, 12, right = 3))
            addView(context.text(title, Tokens.T_TINY, Tokens.STATUS_LABEL), context.lp(0, WRAP, 1f, right = 8))
            addView(context.text(status, Tokens.T_STATUS, statusColor, bold = true).apply {
                setPadding(context.dp(7), context.dp(2), context.dp(7), context.dp(2))
                rounded(rgb or 0x1A000000, Tokens.R_PILL)
            })
        })
    }

    fun metrics(vararg items: HeroMetric, columns: Int = items.size, stacked: Boolean = false) {
        if (childCount > 1) addView(context.divider(), context.lp(MATCH, 1, top = 10))
        addView(MetricGrid(context, items, columns, stacked), context.lp(MATCH, WRAP, top = 10))
    }

    fun note(value: String) {
        addView(context.text(value, Tokens.T_TINY, Tokens.STATUS_LABEL), context.lp(MATCH, WRAP, top = 5))
    }

    fun footer(left: Pair<String, String>, right: Pair<String, String>) {
        addView(context.divider(), context.lp(MATCH, 1, top = 9))
        addView(context.row().apply {
            addView(footerText(left), context.lp(WRAP, WRAP, right = 8))
            addView(footerText(right).apply { gravity = Gravity.END }, context.lp(0, WRAP, 1f))
        }, context.lp(MATCH, WRAP, top = 8))
    }

    private fun footerText(item: Pair<String, String>) =
        context.text(SpannableStringBuilder(item.first + " ").apply {
            val start = length
            append(item.second)
            setSpan(StyleSpan(Typeface.BOLD), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(Tokens.INK), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }, Tokens.T_TINY, Tokens.STATUS_LABEL)
}

private class MetricGrid(
    context: Context,
    items: Array<out HeroMetric>,
    private val columns: Int,
    stacked: Boolean,
) : LinearLayout(context) {
    private val cells = mutableListOf<LinearLayout>()
    private val gap = if (columns == 4) 4 else 8
    private val forceStack = stacked || (columns == 4 && items.any { it.value.length >= 3 })
    private var widest = 0f

    init {
        orientation = VERTICAL
        items.asList().chunked(columns).forEachIndexed { index, metrics ->
            val line = context.row()
            metrics.forEachIndexed { column, metric ->
                val number = context.text(metric.value, Tokens.T_METRIC, metric.color, bold = true).apply {
                    includeFontPadding = false
                    fontFeatureSettings = "tnum"
                    letterSpacing = -0.018f
                }
                val color = if (metric.color == Tokens.STATUS_ALERT) metric.color else Tokens.STATUS_LABEL
                val label = context.text(metric.label, Tokens.T_TINY, color)
                widest = maxOf(widest, number.paint.measureText(metric.value) + label.paint.measureText(metric.label) + context.dp(4))
                val cell = context.row().apply {
                    gravity = Gravity.START or Gravity.BOTTOM
                    addView(number)
                    addView(label)
                }
                cells += cell
                line.addView(cell, context.lp(0, WRAP, 1f, left = if (column == 0) 0 else gap))
            }
            addView(line, context.lp(MATCH, WRAP, top = if (index == 0) 0 else 6))
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = View.MeasureSpec.getSize(widthMeasureSpec)
        val cellWidth = (width - context.dp(gap) * (columns - 1)) / columns
        val stack = forceStack || cellWidth < widest || (columns == 4 && width < context.dp(320))
        cells.forEach { cell ->
            cell.orientation = if (stack) VERTICAL else HORIZONTAL
            cell.getChildAt(1).setPadding(if (stack) 0 else context.dp(3), if (stack) context.dp(3) else 0, 0, 0)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
