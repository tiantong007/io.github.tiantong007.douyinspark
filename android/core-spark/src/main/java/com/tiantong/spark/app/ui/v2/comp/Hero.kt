package com.tiantong.spark.app.ui.v2.comp

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import com.tiantong.spark.app.ui.v2.theme.Tokens

data class HeroMetric(val label: String, val value: String, val delta: Int? = null) {
    constructor(label: String, value: Int, delta: Int? = null) : this(label, value.toString(), delta)
}

class Hero(
    context: Context,
    art: Int,
    title: String,
    subtitle: String,
    status: String,
    active: Boolean,
    vararg metrics: HeroMetric,
) : LinearLayout(context) {
    init {
        val narrow = resources.configuration.screenWidthDp < 356
        val inset = if (narrow) 13 else 18
        orientation = VERTICAL
        layoutParams = context.lp(MATCH, WRAP)
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, Tokens.BANNER_COLORS).apply {
            cornerRadius = context.dpF(Tokens.R_XL.toFloat())
        }
        addView(context.row().apply {
            addView(context.column().apply {
                addView(context.row().apply {
                    addView(View(context).apply {
                        rounded(if (active) Tokens.MINT else Tokens.INK_DIM, Tokens.R_PILL)
                    }, context.lp(6, 6, right = 6))
                    addView(context.text(status, 11.5f, 0xFF88431F.toInt(), true))
                })
                addView(context.text(title, if (narrow) 20f else 23f, Tokens.BANNER_INK, true).apply {
                    letterSpacing = -0.025f
                }, context.lp(MATCH, WRAP, top = 5))
                addView(context.text(subtitle, 12f, Tokens.BANNER_SUB), context.lp(MATCH, WRAP, top = 3))
            }, context.lp(0, WRAP, 0.57f, left = inset, top = 10, bottom = 16))
            addView(ImageView(context).apply {
                setImageResource(art)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, context.lp(0, if (narrow) 110 else 119, 0.43f))
        })
        if (metrics.isNotEmpty()) addView(context.row().apply {
            background = context.shape(0xCFFFFDF7.toInt(), 14)
            setPadding(0, context.dp(12), 0, context.dp(12))
            metrics.forEachIndexed { index, item ->
                if (index > 0) addView(context.divider(), context.lp(1, 32))
                addView(context.column().apply {
                    gravity = Gravity.CENTER
                    val number = SpannableStringBuilder(item.value)
                    item.delta?.let { delta ->
                        val start = number.length
                        number.append(if (delta > 0) " +$delta" else " $delta")
                        val ink = if (delta < 0) Tokens.NEGATIVE else Tokens.MINT
                        number.setSpan(ForegroundColorSpan(ink), start, number.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        number.setSpan(RelativeSizeSpan(0.62f), start, number.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    addView(context.text(number, 19f, 0xFF53230E.toInt(), true).apply {
                        gravity = Gravity.CENTER
                        fontFeatureSettings = "tnum"
                        includeFontPadding = false
                        setAutoSizeTextTypeUniformWithConfiguration(11, 19, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                        maxLines = 2
                    }, context.lp(MATCH, WRAP, left = 3, right = 3))
                    addView(context.text(item.label, 12f, 0xFF80563E.toInt()), context.lp(WRAP, WRAP, top = 2))
                }, context.lp(0, WRAP, 1f))
            }
        }, context.lp(MATCH, WRAP, left = 10, right = 10, bottom = 10))
    }
}
