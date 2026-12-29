package com.tiantong.spark.app.ui.v2.comp

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import com.tiantong.spark.R
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.ui.v2.theme.Tokens

internal class ConversationHeading(context: Context, snapshot: ConversationSnapshot) : LinearLayout(context) {
    private val nameView = context.text(snapshot.displayName, 14f, Tokens.INK, bold = true).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val suffix = context.row()

    init {
        gravity = Gravity.CENTER_VERTICAL
        addView(nameView, context.lp(WRAP, WRAP))
        if (snapshot.isGroup) {
            suffix.addView(context.text("群聊", 10f, Tokens.INK_DIM), context.lp(WRAP, WRAP, left = 5))
        }
        if (snapshot.currentSpark) {
            suffix.addView(context.lineIcon(R.drawable.spark_flame, 0xFFFF8C34.toInt()), context.lp(14, 14, left = 5))
            suffix.addView(context.text(snapshot.days.toString(), 11.5f, 0xFFE76820.toInt(), true).apply {
                contentDescription = "火花 ${snapshot.days} 天"
            }, context.lp(WRAP, WRAP, left = 2))
        } else if (snapshot.confirmed) {
            suffix.addView(context.lineIcon(R.drawable.line_flame_off, Tokens.STATUS_OFF).apply {
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
                contentDescription = "无火花"
            }, context.lp(15, 15, left = 5))
        }
        addView(suffix, context.lp(WRAP, WRAP))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        suffix.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val available = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
            else (MeasureSpec.getSize(widthMeasureSpec) - suffix.measuredWidth).coerceAtLeast(0)
        if (nameView.maxWidth != available) nameView.maxWidth = available
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
