package com.tiantong.spark

import android.app.Activity
import com.tiantong.spark.app.ui.v2.comp.Sheet
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.ghostButton
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.tip
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.tiantong.spark.host.bridge.manualSendInPlace
import com.tiantong.spark.host.bridge.ModuleIdentity
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.app.ui.v2.SparkActivity
import java.lang.reflect.Method

object SettingsInjector {
    private const val SETTING_ACTIVITY = "com.ss.android.ugc.aweme.setting.ui.DouYinSettingNewVersionActivity"
    private const val COMMON_ITEM_VIEW = "com.bytedance.ies.dmt.ui.common.views.CommonItemView"
    private const val MODULE_ENTRY_TAG = "douyinsparkcc_settings_entry"
    private const val DEFAULT_ICON_SIZE_DP = 48

    fun targetCreateMethod(classLoader: ClassLoader): Method? {
        val activityClass =
            runCatching {
                Class.forName(SETTING_ACTIVITY, false, classLoader)
            }.getOrNull() ?: return null
        return activityClass.declaredMethods.firstOrNull {
            it.name == "onCreate" && it.parameterCount == 1 &&
                it.parameterTypes[0] == android.os.Bundle::class.java
        }
    }

    fun injectEntry(activity: Activity) {
        val itemViewClass =
            runCatching {
                Class.forName(COMMON_ITEM_VIEW, false, activity.classLoader)
            }.getOrNull() ?: return

        val contentView = activity.findViewById<View>(android.R.id.content) ?: return
        val template = findAllViews(contentView, itemViewClass).firstOrNull() ?: return
        val parent = template.parent as? ViewGroup ?: return
        if (findModuleEntry(parent) != null) return

        val entry =
            itemViewClass
                .getDeclaredConstructor(Context::class.java)
                .newInstance(activity) as View
        entry.tag = MODULE_ENTRY_TAG

        cloneVisualState(template, entry)
        setLeftText(entry, "续火花")
        setModuleIcon(entry, activity)

        attachClick(entry) { showEntryMenu(activity) }
        parent.addView(entry, parent.indexOfChild(template))
    }

    private fun showEntryMenu(activity: Activity) {
        runCatching {
            lateinit var menu: Sheet
            menu = Sheet.open(activity, "续火花") { body ->
                body.addView(activity.ghostButton("立即续火花（就地发送）") {
                    menu.dismiss()
                    activity.tip("已开始续火花…")
                    manualSendInPlace(activity)
                }, activity.lp(MATCH, WRAP, top = 6))
                body.addView(activity.ghostButton("打开管理界面") {
                    menu.dismiss()
                    openSettings(activity)
                }, activity.lp(MATCH, WRAP, top = 8))
            }
        }.onFailure { ModLog.w("入口菜单弹出失败: $it") }
    }

    private fun attachClick(
        view: View,
        action: () -> Unit,
    ) {
        view.isClickable = true
        view.setOnClickListener { action() }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                attachClick(view.getChildAt(index), action)
            }
        }
    }

    private fun findModuleEntry(parent: ViewGroup): View? {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (child.tag == MODULE_ENTRY_TAG) return child
        }
        return null
    }

    private fun cloneVisualState(
        template: View,
        entry: View,
    ) {
        template.layoutParams?.let { lp ->
            entry.layoutParams =
                when (lp) {
                    is ViewGroup.MarginLayoutParams -> ViewGroup.MarginLayoutParams(lp)
                    else -> ViewGroup.LayoutParams(lp)
                }
        }
        template.background
            ?.constantState
            ?.newDrawable()
            ?.let { entry.background = it }

        val templateRight = rightIconView(template) ?: return
        val entryRight = rightIconView(entry) ?: return
        templateRight.drawable?.constantState?.newDrawable()?.let {
            entryRight.setImageDrawable(it)
        }
    }

    private fun setLeftText(
        entry: View,
        text: String,
    ) {
        runCatching {
            entry.javaClass.getMethod("setLeftText", CharSequence::class.java).invoke(entry, text)
        }
    }

    private fun setModuleIcon(
        entry: View,
        context: Context,
    ) {
        runCatching {
            val icon =
                leftIconView(entry) ?: run {
                    ModLog.w("图标：未找到左图标 view")
                    return
                }
            val moduleRes = context.packageManager.getResourcesForApplication(ModuleIdentity.packageName)
            val drawable = moduleRes.getDrawable(R.drawable.ic_spark, null)
            icon.setImageBitmap(drawableToBitmap(drawable, context))
            icon.visibility = View.VISIBLE
        }.onFailure { ModLog.w("图标：设置失败 $it") }
    }

    private fun drawableToBitmap(
        drawable: Drawable,
        context: Context,
    ): Bitmap {
        val fallback = (DEFAULT_ICON_SIZE_DP * context.resources.displayMetrics.density).toInt()
        val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: fallback
        val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: fallback
        val size = maxOf(width, height)
        val left = (size - width) / 2
        val top = (size - height) / 2
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
            drawable.setBounds(left, top, left + width, top + height)
            drawable.draw(Canvas(bitmap))
        }
    }

    private fun leftIconView(item: View): ImageView? = iconView(item, "getIvwLeft")

    private fun rightIconView(item: View): ImageView? = iconView(item, "getIvwRight")

    private fun iconView(
        item: View,
        accessor: String,
    ): ImageView? =
        runCatching {
            item.javaClass.getMethod(accessor).invoke(item) as? ImageView
        }.getOrNull()

    private fun openSettings(activity: Activity) {
        runCatching {
            val intent =
                Intent()
                    .setClassName(ModuleIdentity.packageName, SparkActivity::class.java.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(intent)
        }.onFailure { ModLog.w("打开续火花界面失败: $it") }
    }

    private fun findAllViews(
        root: View,
        targetClass: Class<*>,
    ): List<View> {
        val result = mutableListOf<View>()
        if (targetClass.isInstance(root)) {
            result.add(root)
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                result.addAll(findAllViews(root.getChildAt(i), targetClass))
            }
        }
        return result
    }
}
