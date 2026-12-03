package com.tiantong.spark.app.script

import com.tiantong.spark.app.config.model.SandboxVar
import com.tiantong.spark.core.ModLog
import org.json.JSONObject
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.RhinoException
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined

class ScriptTimeoutException : RuntimeException("脚本执行超时（可能存在死循环）")

class EmptyResultException(
    message: String,
    val callbacks: List<Function>,
) : RuntimeException(message)

object SparkScriptEngine {
    private const val TIMEOUT_MS = 5_000L
    private const val OBSERVER_THRESHOLD = 100_000

    private const val SOURCE_NAME = "脚本"

    private const val SCRIPT_LINE_OFFSET = 4

    const val CTX = "ctx"

    const val RESULT_OBJ = "result"

    const val CALLBACK_FN = "registerCallback"

    const val SEND_SUCCEED = "Succeed"

    const val SEND_SKIPPED = "Skipped"

    const val SEND_FAILED = "Failed"

    const val FUNCTIONS_OBJ = "functions"

    const val BUILTIN_OBJ = "builtin"

    const val IO_OBJ = "io"

    const val VAR_OBJ = "template"

    const val MACRO_OBJ = "macro"

    const val SYSTEM_OBJ = "system"

    const val VAR_TEMPLATE = "template"

    const val VAR_PARENT_TEMPLATE = "parent_template"

    const val OWNER_TEMPLATE = "template:"

    const val OWNER_MACRO = "macro:"

    data class SandboxEnv(

        val data: Map<String, List<SandboxVar>>,

        val conversations: String,

        val mountTargets: String = "[]",

        val templateInfo: String = "{}",

        val macroNames: String = "{}",

        val info: String = "{}",

        val emojis: String = "[]",

        val emojiPushMode: String = "split",

        val preview: Boolean = false,
    ) {
        companion object {
            val EMPTY = SandboxEnv(emptyMap(), "[]")
        }
    }

    data class SendSegment(

        val kind: String,

        val text: String = "",

        val name: String = "",

        val id: String = "",

        val handle: String = "",
    )

    data class Rendered(
        val text: String,
        val sandboxWrites: List<SandboxVar>,
        val sandboxDeletes: List<SandboxVar>,

        val macroOps: List<MacroOp>,

        val callbacks: List<Function> = emptyList(),

        val segments: List<SendSegment> = emptyList(),
    )

    data class MacroOp(
        val kind: String,
        val name: String,
        val targetId: String,
        val inherit: Boolean,
    )

    private val denyJava = ClassShutter { false }

    private class TimeoutFactory(private val deadlineMs: Long) : ContextFactory() {
        override fun observeInstructionCount(
            cx: Context,
            instructionCount: Int,
        ) {
            if (System.currentTimeMillis() > deadlineMs) throw ScriptTimeoutException()
        }
    }

    fun render(
        script: String,
        values: Map<String, Any?>,
    ): String = previewText(renderFull(script, values, SandboxEnv.EMPTY.copy(preview = true), "", ""))

    fun render(
        script: String,
        values: Map<String, Any?>,
        env: SandboxEnv,
    ): String = previewText(renderFull(script, values, env.copy(preview = true), "", ""))

    fun renderSegments(
        script: String,
        values: Map<String, Any?>,
        env: SandboxEnv,
    ): Rendered = renderFull(script, values, env.copy(preview = true), "", "")

    private fun previewText(rendered: Rendered): String {
        if (rendered.segments.isEmpty()) return rendered.text
        val lines =
            rendered.segments.mapNotNull { segment ->
                when (segment.kind) {
                    "text" -> segment.text
                    "emoji" -> "[表情：" + segment.name + "]"
                    else -> null
                }
            }.filter { it.isNotBlank() }
        return if (lines.isEmpty()) rendered.text else lines.joinToString("\n")
    }

    fun renderFull(
        script: String,
        values: Map<String, Any?>,
        env: SandboxEnv,
        templateName: String,
        parentTemplateName: String,
    ): Rendered {
        val factory = TimeoutFactory(System.currentTimeMillis() + TIMEOUT_MS)
        val cx = factory.enterContext()
        try {

            cx.optimizationLevel = -1
            cx.languageVersion = Context.VERSION_ES6
            cx.setClassShutter(denyJava)
            cx.instructionObserverThreshold = OBSERVER_THRESHOLD

            RhinoMessages.install()

            val scope = cx.initStandardObjects()
            val ctxObject = cx.newObject(scope)

            ScriptableObject.putProperty(ctxObject, FUNCTIONS_OBJ, cx.newObject(scope))

            val builtinObject = cx.newObject(scope)
            val ioObject = cx.newObject(scope)
            for ((key, value) in values) {
                val target = if (key in IO_KEYS) ioObject else builtinObject
                ScriptableObject.putProperty(target, key, Context.javaToJS(value, scope))
            }
            ScriptableObject.putProperty(ctxObject, BUILTIN_OBJ, builtinObject)
            ScriptableObject.putProperty(ctxObject, IO_OBJ, ioObject)

            val templateObject = cx.newObject(scope)
            ScriptableObject.putProperty(templateObject, VAR_TEMPLATE, templateName)
            ScriptableObject.putProperty(templateObject, VAR_PARENT_TEMPLATE, parentTemplateName)
            ScriptableObject.putProperty(ctxObject, VAR_OBJ, templateObject)
            ScriptableObject.putProperty(scope, CTX, ctxObject)

            val state = cx.newObject(scope)
            ScriptableObject.putProperty(state, "dataJson", sandboxJson(env))
            ScriptableObject.putProperty(state, "mountJson", env.mountTargets)
            ScriptableObject.putProperty(state, "tplJson", env.templateInfo)
            ScriptableObject.putProperty(state, "namesJson", env.macroNames)
            ScriptableObject.putProperty(state, "infoJson", env.info)
            ScriptableObject.putProperty(state, "emojisJson", env.emojis)
            ScriptableObject.putProperty(state, "emojiPushMode", env.emojiPushMode)
            ScriptableObject.putProperty(state, "preview", env.preview)
            ScriptableObject.putProperty(state, "convJson", env.conversations)
            ScriptableObject.putProperty(scope, SANDBOX_STATE_VAR, state)

            cx.evaluateString(scope, MACROS, "macros", 1, null)

            val program =
                "$CTX.$RESULT_OBJ = [];\n" +
                    "__sb.result0 = $CTX.$RESULT_OBJ;\n" +
                    "__sparkInitResult($CTX.$RESULT_OBJ);\n" +
                    "try {\n" +
                    script +
                    "\n} catch (__sparkErr) { if (!(__sparkErr && __sparkErr.__sparkStop)) throw __sparkErr; }\n" +
                    ";\n" +
                    "__sparkSyncResult();\n" +
                    "__sparkFinalize();"
            val result =
                try {
                    cx.evaluateString(scope, program, SOURCE_NAME, 1, null)
                } catch (rhino: RhinoException) {

                    val line = rhino.lineNumber() - SCRIPT_LINE_OFFSET

                    val where = if (line > 0) "第 $line 行出错" else "运行出错"
                    throw IllegalStateException("脚本$where：${rhino.details()}", rhino)
                }
            if (result == null || result == Scriptable.NOT_FOUND || result == Undefined.instance) {
                throw IllegalStateException("脚本没有给 ctx.result 赋值")
            }
            val changes = collectChanges(cx, scope)
            val callbacks = collectCallbacks(scope)
            val segments = parseSegments(Context.toString(result))
            val text = segments.filter { it.kind == "text" }.joinToString("\n") { it.text }.trim()

            if (text.isEmpty() && segments.none { it.kind == "emoji" }) {
                throw EmptyResultException("ctx.result 是空的（没有内容可发送）", callbacks)
            }
            return Rendered(
                text = text,
                sandboxWrites = changes.writes,
                sandboxDeletes = changes.deletes,
                macroOps = changes.ops,
                callbacks = callbacks,
                segments = segments,
            )
        } finally {
            Context.exit()
        }
    }

    private const val SANDBOX_STATE_VAR = "__sb"

    private fun sandboxJson(env: SandboxEnv): String {
        val root = JSONObject()
        env.data.forEach { (owner, vars) ->
            val scope = JSONObject()
            vars.forEach { variable ->
                runCatching { scope.put(variable.key, JSONObject(variable.value)) }
                    .recoverCatching { scope.put(variable.key, org.json.JSONTokener(variable.value).nextValue()) }
            }
            root.put(owner, scope)
        }
        return root.toString()
    }

    private fun collectChanges(
        cx: Context,
        scope: Scriptable,
    ): Changes {
        val probe =
            "JSON.stringify({w: $SANDBOX_STATE_VAR.writes, d: $SANDBOX_STATE_VAR.deletes, " +
                "o: $SANDBOX_STATE_VAR.ops})"
        val value =
            runCatching { cx.evaluateString(scope, probe, "sandbox", 1, null) }
                .getOrNull() ?: return Changes()
        val json = runCatching { JSONObject(Context.toString(value)) }.getOrNull() ?: return Changes()

        val writes =
            (0 until json.optJSONArray("w").orEmptyLength()).mapNotNull { index ->
                val item = json.optJSONArray("w")?.optJSONArray(index) ?: return@mapNotNull null
                val owner = item.optString(0)
                val key = item.optString(1)
                val raw = item.optString(2)
                if (owner.isBlank() || key.isBlank()) null else SandboxVar(owner, key, raw)
            }
        val deletes =
            (0 until json.optJSONArray("d").orEmptyLength()).mapNotNull { index ->
                val item = json.optJSONArray("d")?.optJSONArray(index) ?: return@mapNotNull null
                val owner = item.optString(0)
                val key = item.optString(1)
                if (owner.isBlank() || key.isBlank()) null else SandboxVar(owner, key, "")
            }
        val ops =
            (0 until json.optJSONArray("o").orEmptyLength()).mapNotNull { index ->
                val item = json.optJSONArray("o")?.optJSONArray(index) ?: return@mapNotNull null
                val kind = item.optString(0)
                val name = item.optString(1)
                val target = item.optString(2)
                val inherit = item.optBoolean(3, true)

                if (kind.isBlank() || (kind != "unmountAll" && name.isBlank())) null else MacroOp(kind, name, target, inherit)
            }
        return Changes(writes, deletes, ops)
    }

    private fun org.json.JSONArray?.orEmptyLength(): Int = this?.length() ?: 0

    fun notifySendResult(
        callbacks: List<Function>,
        conversationId: String,
        result: String,
        reason: String = "",
        segmentsJson: String = "",
    ): Rendered {
        if (callbacks.isEmpty()) return Rendered("", emptyList(), emptyList(), emptyList())
        val scope = callbacks.first().parentScope ?: return Rendered("", emptyList(), emptyList(), emptyList())
        val factory = TimeoutFactory(System.currentTimeMillis() + TIMEOUT_MS)
        val cx = factory.enterContext()
        try {
            cx.optimizationLevel = -1
            cx.languageVersion = Context.VERSION_ES6
            cx.setClassShutter(denyJava)
            cx.instructionObserverThreshold = OBSERVER_THRESHOLD
            val argument = cx.newObject(scope)
            ScriptableObject.putProperty(argument, "id", conversationId)
            ScriptableObject.putProperty(argument, "result", result)
            if (reason.isNotBlank()) ScriptableObject.putProperty(argument, "reason", reason)

            if (segmentsJson.isNotBlank()) {
                runCatching {
                    val status = cx.newObject(scope)
                    val array = org.json.JSONArray(segmentsJson)
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val entry = cx.newObject(scope)
                        ScriptableObject.putProperty(entry, "handle", item.optString("handle"))
                        ScriptableObject.putProperty(entry, "kind", item.optString("kind"))
                        ScriptableObject.putProperty(entry, "ok", item.optBoolean("ok"))
                        ScriptableObject.putProperty(entry, "name", item.optString("name"))
                        ScriptableObject.putProperty(entry, "reason", item.optString("reason"))
                        ScriptableObject.putProperty(status, item.optString("handle"), entry)
                    }
                    val state = ScriptableObject.getProperty(scope, "__sb")
                    if (state is Scriptable) ScriptableObject.putProperty(state, "segmentStatus", status)
                    ScriptableObject.putProperty(argument, "segments", array)
                }.onFailure { ModLog.w("分段结果注入失败", it) }
            }
            callbacks.forEach { callback ->
                runCatching { callback.call(cx, scope, scope, arrayOf<Any>(argument)) }
                    .onFailure { ModLog.w("会话结果回调执行失败", it) }
            }
            val changes = collectChanges(cx, scope)
            return Rendered("", changes.writes, changes.deletes, changes.ops)
        } finally {
            Context.exit()
        }
    }

    private fun collectCallbacks(scope: Scriptable): List<Function> {
        val state = ScriptableObject.getProperty(scope, SANDBOX_STATE_VAR) as? Scriptable ?: return emptyList()
        val array = ScriptableObject.getProperty(state, "callbacks") as? Scriptable ?: return emptyList()
        val length = (ScriptableObject.getProperty(array, "length") as? Number)?.toInt() ?: 0
        return (0 until length).mapNotNull { index ->
            ScriptableObject.getProperty(array, index) as? Function
        }
    }

    private data class Changes(
        val writes: List<SandboxVar> = emptyList(),
        val deletes: List<SandboxVar> = emptyList(),
        val ops: List<MacroOp> = emptyList(),
    )

    private fun flatten(result: Any?): String {
        val scriptable = result as? Scriptable
        if (scriptable != null && scriptable.className == "Array") {
            val length = ScriptableObject.getProperty(scriptable, "length")?.let { Context.toNumber(it).toInt() } ?: 0
            return (0 until length).joinToString("\n") { index ->
                Context.toString(ScriptableObject.getProperty(scriptable, index))
            }
        }
        return Context.toString(result)
    }

    private fun parseSegments(json: String): List<SendSegment> =
        runCatching {
            val array = org.json.JSONArray(json)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val kind = item.optString("kind")
                if (kind.isEmpty()) return@mapNotNull null
                SendSegment(
                    kind = kind,
                    text = item.optString("text"),
                    name = item.optString("name"),
                    id = item.optString("id"),
                    handle = item.optString("handle"),
                )
            }
        }.getOrDefault(emptyList())

    data class Doc(
        val name: String,
        val params: String,
        val desc: String,

        val scope: String = BUILTIN_OBJ,
    )

    val VARIABLES: List<Doc> =
        listOf(
            Doc("date", "", "当天日期 yyyy-MM-dd", BUILTIN_OBJ),
            Doc("time", "", "当前时间 HH:mm", BUILTIN_OBJ),
            Doc("weekday", "", "星期几", BUILTIN_OBJ),
            Doc("timestamp", "", "当前毫秒时间戳", BUILTIN_OBJ),
            Doc("id", "", "会话 ID（与会话对象的 id 一致）", IO_OBJ),
            Doc("nickname", "", "对方昵称", IO_OBJ),
            Doc("remark", "", "备注名（可能为空）", IO_OBJ),
            Doc("name", "", "显示名（备注优先，其次昵称）", IO_OBJ),
            Doc("days", "", "已连续聊天天数", IO_OBJ),
            Doc("state", "", "火花状态码", IO_OBJ),
            Doc("stateText", "", "火花状态文本", IO_OBJ),
            Doc("peerUid", "", "对方 UID", IO_OBJ),
        )

    private val IO_KEYS: Set<String> = VARIABLES.filter { it.scope == IO_OBJ }.map { it.name }.toSet()

    private val MACROS =
        """
        // 从数组里随机取一个
        function pick(list){ if (!list || list.length === 0) return ""; return list[Math.floor(Math.random() * list.length)]; }
        // 两位补零
        function pad(n){ n = Math.trunc(n); return (n < 10 ? "0" : "") + n; }
        // 重复字符串 n 次
        function repeat(s, n){ var out = ""; for (var i = 0; i < n; i++) out += s; return out; }
        // [a, b) 随机整数
        function random(a, b){ if (b === undefined){ b = a; a = 0; } return Math.floor(a + Math.random() * (b - a)); }
        // 洗牌（返回新数组）
        function shuffle(list){ var arr = list.slice(); for (var i = arr.length - 1; i > 0; i--){ var j = Math.floor(Math.random() * (i + 1)); var t = arr[i]; arr[i] = arr[j]; arr[j] = t; } return arr; }
        // 距离目标日期还有几天（正=未来，0=今天，负=已过）。target 可为 "2027-01-01" 或毫秒时间戳
        function countdown(target){ var t = (typeof target === "number") ? target : new Date(target).getTime(); var now = new Date(); now.setHours(0,0,0,0); return Math.round((t - now.getTime()) / 86400000); }
        // 下一个元旦（1 月 1 日）的日期字符串
        function nextNewYear(){ var now = new Date(); var y = now.getFullYear(); var target = new Date(y, 0, 1); if (target.getTime() < now.getTime()) target = new Date(y + 1, 0, 1); return target.getFullYear() + "-" + ("0" + (target.getMonth() + 1)).slice(-2) + "-" + ("0" + target.getDate()).slice(-2); }
        // 距离下一个元旦还有几天
        function untilNewYear(){ return countdown(new Date(nextNewYear()).getTime()); }
        // 按模式格式化日期，支持 yyyy / MM / dd / HH / mm / ss
        function formatDate(date, pattern){ var d = (date === undefined) ? new Date() : ((typeof date === "number") ? new Date(date) : new Date(date)); var map = { yyyy: d.getFullYear(), MM: ("0" + (d.getMonth() + 1)).slice(-2), dd: ("0" + d.getDate()).slice(-2), HH: ("0" + d.getHours()).slice(-2), mm: ("0" + d.getMinutes()).slice(-2), ss: ("0" + d.getSeconds()).slice(-2) }; return pattern.replace(/yyyy|MM|dd|HH|mm|ss/g, function(k){ return map[k]; }); }
        // 内置函数统一挂到 ctx.builtin 上（脚本里用 ctx.builtin.pick(...) 调用）
        ctx.builtin.pick = pick; ctx.builtin.pad = pad; ctx.builtin.repeat = repeat; ctx.builtin.random = random;
        ctx.builtin.shuffle = shuffle; ctx.builtin.countdown = countdown; ctx.builtin.nextNewYear = nextNewYear;
        ctx.builtin.untilNewYear = untilNewYear; ctx.builtin.formatDate = formatDate;

        // 沙盒 / 系统接口的展开：Kotlin 侧塞进来的是 JSON 文本
        __sb.data = (__sb.dataJson && __sb.dataJson.length > 1) ? JSON.parse(__sb.dataJson) : {};
        __sb.mounts = (__sb.mountJson && __sb.mountJson.length > 1) ? JSON.parse(__sb.mountJson) : [];
        __sb.tpl = (__sb.tplJson && __sb.tplJson.length > 1) ? JSON.parse(__sb.tplJson) : { thisid: "", parent: { id: "", childs: [] } };
        ctx.template = ctx.template || {};
        ctx.template.template = __sb.tpl.template || { id: "", name: "" };
        ctx.template.parent = __sb.tpl.parent || { id: "", name: "", childs: [] };
        __sb.convs = (__sb.convJson && __sb.convJson.length > 1) ? JSON.parse(__sb.convJson) : [];
        __sb.writes = []; __sb.deletes = []; __sb.ops = []; __sb.owner = ""; __sb.callbacks = [];

        // 沙盒变量：**只给宏用**，归属就是宏自己（模板里 ctx.macro 是 undefined）。
        // 每个宏执行前，程序里会插一句 __sandboxOwner("macro:<宏 id>")
        function __makeSandbox(owner){
          var api = {
            getvar: function(name){
              var own = __sb.data[owner];
              return (own && Object.prototype.hasOwnProperty.call(own, String(name))) ? own[String(name)] : undefined;
            },
            setvar: function(name, value){
              name = String(name);
              var own = __sb.data[owner];
              if (!own) { own = {}; __sb.data[owner] = own; }
              own[name] = value;
              __sb.writes.push([owner, name, JSON.stringify(value === undefined ? null : value)]);
            },
            deletevar: function(name){
              name = String(name);
              var own = __sb.data[owner];
              if (own && Object.prototype.hasOwnProperty.call(own, name)) {
                delete own[name];
                __sb.deletes.push([owner, name]);
                return true;
              }
              return false;
            }
          };
          return api;
        }
        // ctx.macro 始终存在（否则宏定义脚本里赋值就报 undefined），但只有宏段能用
        ctx.macro = {
          getvar: function(name){ return __requireMacro().getvar(name); },
          setvar: function(name, value){ return __requireMacro().setvar(name, value); },
          deletevar: function(name){ return __requireMacro().deletevar(name); },
        };
        function __requireMacro(){
          if (String(__sb.owner).indexOf("macro:") !== 0) {
            throw new Error("ctx.macro 的读写只能在宏脚本里用");
          }
          var owner = __sb.owner;
          var own = __sb.data[owner];
          if (!own) { own = {}; __sb.data[owner] = own; }
          return {
            getvar: function(name){ name = String(name); return Object.prototype.hasOwnProperty.call(own, name) ? own[name] : undefined; },
            setvar: function(name, value){ if (__sb.preview) return; name = String(name); own[name] = value; __sb.writes.push([owner, name, JSON.stringify(value === undefined ? null : value)]); },
            deletevar: function(name){ if (__sb.preview) return false; name = String(name); if (Object.prototype.hasOwnProperty.call(own, name)) { delete own[name]; __sb.deletes.push([owner, name]); return true; } return false; }
          };
        }
        __sb.names = (__sb.namesJson && __sb.namesJson.length > 1) ? JSON.parse(__sb.namesJson) : {};
        __sb.preview = __sb.preview === true;
        function __sandboxOwner(owner){
          __sb.owner = owner;
          var isMacro = String(owner).indexOf("macro:") === 0;
          __sb.macroId = isMacro ? String(owner).substring(6) : "";
          ctx.macro.id = __sb.macroId;
          ctx.macro.name = isMacro ? (__sb.names[__sb.macroId] || "") : "";
        }

        // 结果列表：宏执行前、程序结束时各同步一次（脚本可能把列表换成了字符串或新数组）。
        function __sparkSyncResult(){
          var initial = __sb.result0, api = ctx.result, chosen;
          if (api !== initial && api !== undefined && api !== null) chosen = api;
          else chosen = api;
          if (typeof chosen === "string") chosen = [chosen];
          if (Object.prototype.toString.call(chosen) !== "[object Array]") chosen = [chosen];
          ctx.result = chosen;
          __sb.result0 = chosen;
        }

        // ---- 分段发送：ctx.commit / submit / exit / segment，表情对象 push ----
        var __sparkSegs = [], __sparkFront = [], __sparkLast = [];
        var __sparkExited = false;

        // ctx.result.push 换成会认表情对象的版本：push({type:"emoji", name:"续火花"})
        function __sparkInitResult(list){
          list.push = function(x){
            if (x && typeof x === "object" && (x.type === "emoji")){ __sparkEmoji(x); return this.length; }
            return Array.prototype.push.call(this, x);
          };
        }

        function __sparkTextOf(){
          var arr = ctx.result;
          if (typeof arr === "string") arr = [arr];
          if (Object.prototype.toString.call(arr) !== "[object Array]") arr = [arr];
          return arr ? arr.join("\n").trim() : "";
        }

        function __sparkClearResult(){
          ctx.result = [];
          __sparkInitResult(ctx.result);
          __sb.result0 = ctx.result;
        }

        // 追加文本段：脚本 commit 几段就发几段（不再有段数上限）
        function __sparkAddText(text){
          if (!text) return null;
          var seg = { kind: "text", text: text };
          __sparkSegs.push(seg);
          return seg;
        }

        function __sparkCommitText(){
          var text = __sparkTextOf();
          __sparkClearResult();
          return __sparkAddText(text);
        }

        function __sparkEmoji(st){
          var item = { kind: "emoji", name: String(st.name || ""), id: st.id ? String(st.id) : "" };
          var mode = __sb.emojiPushMode || "split";
          if (mode === "appendLast"){ __sparkLast.push(item); return; }
          if (mode === "prependFirst"){ __sparkFront.push(item); return; }
          if (mode === "emojiOnly"){ __sparkSegs.push(item); return; }
          __sparkCommitText();
          __sparkSegs.push(item);
        }

        // ctx.commit()：把当前 ctx.result 收成一段，返回 {handle, index}
        ctx.commit = function(){
          var seg = __sparkCommitText();
          // handle 与最终编号一致（__sparkFinalize 按位置重编 seg-1..N）；没有内容可收时给空串
          return { handle: seg ? ("seg-" + __sparkSegs.length) : "", index: __sparkSegs.length };
        };

        // ctx.submit()：收尾并结束脚本（后面的代码不再执行）
        ctx.submit = function(){
          __sparkCommitText();
          throw { __sparkStop: true, __sparkKind: "submit" };
        };

        // ctx.exit()：放弃这一轮，什么都不发
        ctx.exit = function(){
          __sparkExited = true;
          __sparkSegs = []; __sparkFront = []; __sparkLast = [];
          __sparkClearResult();
          throw { __sparkStop: true, __sparkKind: "exit" };
        };

        // ctx.segment(handle)：查某段结果（发送后宿主回填，发送前一律 pending）
        ctx.segment = function(handle){
          var table = __sb.segmentStatus || {};
          return table[handle] || { handle: handle, status: "pending" };
        };

        function __sparkFinalize(){
          if (__sparkExited) return "[]";
          __sparkCommitText();
          var out = [].concat(__sparkFront, __sparkSegs, __sparkLast);
          for (var i = 0; i < out.length; i++){ out[i].handle = "seg-" + (i + 1); }
          __sparkFront = []; __sparkLast = [];
          return JSON.stringify(out);
        }

        // 表情目录：ctx.emoji.list() / ctx.emoji.get(name) / 全局 emoji(name)
        __sb.emojis = (__sb.emojisJson && __sb.emojisJson.length > 2) ? JSON.parse(__sb.emojisJson) : [];
        function __emojiOf(name){
          var list = __sb.emojis || [];
          for (var i = 0; i < list.length; i++){
            if (String(list[i].name) === String(name)) {
              return { type: "emoji", name: list[i].name, static: list[i].static, animate: list[i].animate };
            }
          }
          return null;
        }
        function emoji(name){ return __emojiOf(name); }
        ctx.emoji = {
          /** 全部表情：`[{name, static, animate}]`；可传函数自行筛选。 */
          list: function(filter){
            var list = (__sb.emojis || []).slice();
            if (typeof filter === "function") return list.filter(function(it){ return filter(it); });
            return list;
          },
          /** 按名字精确取一个表情对象，找不到返回 null。 */
          get: function(name){ return __emojiOf(name); }
        };
        // 系统接口：会话列表 + 宏挂载
        // target 可以是：不传（当前会话）/ { conversation: "id" } / { template: "id", inherit: true|false }
        function __targetOf(target){
          if (!target) return ["", true];
          if (typeof target === "string") return [String(target), true];
          if (target.conversation) return [String(target.conversation), true];
          if (target.template) return [String(target.template), !(target.inherit === false)];
          return ["", true];
        }
        __sb.info = (__sb.infoJson && __sb.infoJson.length > 1) ? JSON.parse(__sb.infoJson) : {};
        function __requireMacroId(id){
          var table = (__sb.info && __sb.info.macros) ? __sb.info.macros : null;
          if (!table) return;
          if (!table[String(id)]) {
            throw new Error("找不到这个宏 id：" + String(id) + "（这里要传宏的 id，不是名字）");
          }
        }
        function __lookup(kind, id){
          var table = __sb.info[kind] || {};
          var hit = table[String(id)];
          return hit || null;
        }
        // 会话筛选：参数可以是函数（逐项判断），也可以是对象
        //（每个键都要相等；值是数组表示「其中之一」；值是函数表示自定义判断）
        // 标签功能已移除：item.tags 恒为空数组，filter.tags 一律忽略（老脚本不报错）
        function __matchConversation(item, filter){
          if (!filter) return true;
          for (var key in filter){
            if (!Object.prototype.hasOwnProperty.call(filter, key)) continue;
            if (key === "tags") continue;
            var want = filter[key];
            if (typeof want === "function"){ if (!want(item)) return false; continue; }
            var actual = item[key];
            if (Object.prototype.toString.call(want) === "[object Array]"){
              if (want.indexOf(actual) < 0) return false;
            } else if (actual !== want){
              return false;
            }
          }
          return true;
        }
        ctx.system = {
          getAllConversation: function(filter){
            if (typeof filter === "function") return __sb.convs.filter(filter);
            return __sb.convs.filter(function(item){ return __matchConversation(item, filter); });
          },
          getConversation: function(id){ return __lookup("conversations", id); },
          getTemplate: function(id){ return __lookup("templates", id); },
          getMacro: function(id){ return __lookup("macros", id); },
          getMacros: function(){
            var table = __sb.info.macros || {};
            var out = [];
            for (var k in table) { if (Object.prototype.hasOwnProperty.call(table, k)) out.push(table[k]); }
            return out;
          },
          mountMacro: function(id, target){
            if (__sb.preview) return;
            __requireMacroId(id);
            var t = __targetOf(target);
            __sb.ops.push(["mount", String(id), t[0], t[1]]);
          },
          unmountMacro: function(id, target){
            if (__sb.preview) return;
            __requireMacroId(id);
            var t = __targetOf(target);
            __sb.ops.push(["unmount", String(id), t[0], t[1]]);
          },
          unmountAll: function(target){
            if (__sb.preview) return;
            var t = __targetOf(target);
            __sb.ops.push(["unmountAll", "", t[0], t[1]]);
          }
        };

        // 会话结果回调：脚本注册，宿主在「这个会话发送结束」后调用，参数 {id, result, reason}
        function __registCallback(fn){
          if (typeof fn !== "function") throw new Error("ctx.registerCallback 需要一个函数");
          if (__sb.preview) return;
          __sb.callbacks.push(fn);
        }
        ctx.registerCallback = __registCallback;
        """.trimIndent()
}
