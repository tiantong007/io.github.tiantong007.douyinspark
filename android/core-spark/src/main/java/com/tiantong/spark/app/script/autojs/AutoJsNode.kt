package com.tiantong.spark.app.script.autojs

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * [AccessibilityNodeInfo] 的脚本侧包装，对应 Auto.js 的 `UiObject`。
 *
 * dy.js 里只用到很小一部分能力（`dy.js:3564` 的 `遍历(root)`）：
 * `childCount` / `child(i)` / `text()` / `desc()` / `bounds()` / `className()`。
 * 其余按需补。
 *
 * 注意：包装不持有节点引用做缓存——Auto.js 的 UiObject 语义是「每次访问都取新快照」，
 * 这里保持同样语义，避免拿到已经 recycle 的节点。
 */
class AutoJsNode(private val node: AccessibilityNodeInfo?) {

    val childCount: Int
        get() = node?.childCount ?: 0

    fun child(i: Int): AutoJsNode? = runCatching { node?.getChild(i) }.getOrNull()?.let { AutoJsNode(it) }

    fun parent(): AutoJsNode? = runCatching { node?.parent }.getOrNull()?.let { AutoJsNode(it) }

    fun text(): String = node?.text?.toString().orEmpty()

    fun desc(): String = node?.contentDescription?.toString().orEmpty()

    fun id(): String = node?.viewIdResourceName.orEmpty()

    fun className(): String = node?.className?.toString().orEmpty()

    fun packageName(): String = node?.packageName?.toString().orEmpty()

    fun clickable(): Boolean = node?.isClickable ?: false

    fun visible(): Boolean = node?.isVisibleToUser ?: false

    fun click(): Boolean =
        runCatching { node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrNull() ?: false

    fun longClick(): Boolean =
        runCatching { node?.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) }.getOrNull() ?: false

    fun scrollForward(): Boolean =
        runCatching { node?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) }.getOrNull() ?: false

    fun scrollBackward(): Boolean =
        runCatching { node?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) }.getOrNull() ?: false

    /** Auto.js 的 `bounds()` 返回 `[left,top][right,bottom]`。 */
    fun bounds(): String {
        val n = node ?: return "[0,0][0,0]"
        val r = Rect()
        n.getBoundsInScreen(r)
        return "[${r.left},${r.top}][${r.right},${r.bottom}]"
    }

    fun boundsLeft(): Int = boundsRect().left

    fun boundsTop(): Int = boundsRect().top

    fun boundsRight(): Int = boundsRect().right

    fun boundsBottom(): Int = boundsRect().bottom

    private fun boundsRect(): Rect {
        val r = Rect()
        node?.getBoundsInScreen(r)
        return r
    }

    /** 供调试：整棵子树的文本摘要（限深度，避免超大列表卡死）。 */
    fun dump(maxDepth: Int = 6): String {
        val sb = StringBuilder()
        dumpInto(sb, this, 0, maxDepth)
        return sb.toString()
    }

    private fun dumpInto(sb: StringBuilder, n: AutoJsNode, depth: Int, maxDepth: Int) {
        if (depth > maxDepth) return
        val pad = "  ".repeat(depth)
        sb.append(pad).append(n.className()).append(" ").append(n.id())
            .append(" [").append(n.text()).append(']')
            .append(" desc=").append(n.desc())
            .append(" b=").append(n.bounds())
            .append('\n')
        for (i in 0 until n.childCount) {
            n.child(i)?.let { dumpInto(sb, it, depth + 1, maxDepth) }
        }
    }
}
