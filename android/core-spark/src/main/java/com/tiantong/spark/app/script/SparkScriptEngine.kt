package com.tiantong.spark.app.script

import com.tiantong.spark.app.config.model.SandboxVar
import com.tiantong.spark.core.ModLog
import org.json.JSONArray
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

    private const val STATE_VAR = "__rt"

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

    private val javaBlocked = ClassShutter { false }

    private class DeadlineFactory(private val deadlineMs: Long) : ContextFactory() {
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
    ): String = toPreview(renderFull(script, values, SandboxEnv.EMPTY.copy(preview = true), "", ""))

    fun render(
        script: String,
        values: Map<String, Any?>,
        env: SandboxEnv,
    ): String = toPreview(renderFull(script, values, env.copy(preview = true), "", ""))

    fun renderSegments(
        script: String,
        values: Map<String, Any?>,
        env: SandboxEnv,
    ): Rendered = renderFull(script, values, env.copy(preview = true), "", "")

    private fun toPreview(rendered: Rendered): String {
        if (rendered.segments.isEmpty()) return rendered.text
        val parts = ArrayList<String>(rendered.segments.size)
        for (segment in rendered.segments) {
            when (segment.kind) {
                "text" -> parts.add(segment.text)
                "emoji" -> parts.add("[表情：" + segment.name + "]")
            }
        }
        val body = parts.filter { it.isNotBlank() }
        return if (body.isEmpty()) rendered.text else body.joinToString("\n")
    }

    fun renderFull(
        script: String,
        values: Map<String, Any?>,
        env: SandboxEnv,
        templateName: String,
        parentTemplateName: String,
    ): Rendered {
        val factory = DeadlineFactory(System.currentTimeMillis() + TIMEOUT_MS)
        val cx = factory.enterContext()
        try {

            cx.optimizationLevel = -1
            cx.languageVersion = Context.VERSION_ES6
            cx.setClassShutter(javaBlocked)
            cx.instructionObserverThreshold = OBSERVER_THRESHOLD

            RhinoMessages.install()

            val scope = cx.initStandardObjects()
            val ctxObject = cx.newObject(scope)
            ScriptableObject.putProperty(ctxObject, FUNCTIONS_OBJ, cx.newObject(scope))

            val builtinObject = cx.newObject(scope)
            val ioObject = cx.newObject(scope)
            for ((key, value) in values) {
                val bucket = if (key in IO_KEYS) ioObject else builtinObject
                ScriptableObject.putProperty(bucket, key, Context.javaToJS(value, scope))
            }
            ScriptableObject.putProperty(ctxObject, BUILTIN_OBJ, builtinObject)
            ScriptableObject.putProperty(ctxObject, IO_OBJ, ioObject)

            val templateObject = cx.newObject(scope)
            ScriptableObject.putProperty(templateObject, VAR_TEMPLATE, templateName)
            ScriptableObject.putProperty(templateObject, VAR_PARENT_TEMPLATE, parentTemplateName)
            ScriptableObject.putProperty(ctxObject, VAR_OBJ, templateObject)
            ScriptableObject.putProperty(scope, CTX, ctxObject)

            val state = cx.newObject(scope)
            ScriptableObject.putProperty(state, "dataJson", encodeSandbox(env))
            ScriptableObject.putProperty(state, "mountJson", env.mountTargets)
            ScriptableObject.putProperty(state, "tplJson", env.templateInfo)
            ScriptableObject.putProperty(state, "namesJson", env.macroNames)
            ScriptableObject.putProperty(state, "infoJson", env.info)
            ScriptableObject.putProperty(state, "emojisJson", env.emojis)
            ScriptableObject.putProperty(state, "emojiPushMode", env.emojiPushMode)
            ScriptableObject.putProperty(state, "preview", env.preview)
            ScriptableObject.putProperty(state, "convJson", env.conversations)
            ScriptableObject.putProperty(scope, STATE_VAR, state)

            cx.evaluateString(scope, MACROS, "macros", 1, null)

            val program =
                "$CTX.$RESULT_OBJ = [];\n" +
                    "$STATE_VAR.result0 = $CTX.$RESULT_OBJ;\n" +
                    "__rtInitResult($CTX.$RESULT_OBJ);\n" +
                    "try {\n" +
                    script +
                    "\n} catch (__rtErr) { if (!(__rtErr && __rtErr.__rtStop)) throw __rtErr; }\n" +
                    ";\n" +
                    "__rtSyncResult();\n" +
                    "__rtFinalize();"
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
            val mutations = readMutations(cx, scope)
            val callbacks = callbacksOf(scope)
            val segments = decodeSegments(Context.toString(result))
            val text = segments.filter { it.kind == "text" }.joinToString("\n") { it.text }.trim()

            if (text.isEmpty() && segments.none { it.kind == "emoji" }) {
                throw EmptyResultException("ctx.result 是空的（没有内容可发送）", callbacks)
            }
            return Rendered(
                text = text,
                sandboxWrites = mutations.writes,
                sandboxDeletes = mutations.deletes,
                macroOps = mutations.ops,
                callbacks = callbacks,
                segments = segments,
            )
        } finally {
            Context.exit()
        }
    }

    private fun encodeSandbox(env: SandboxEnv): String {
        val owners = JSONObject()
        for ((owner, vars) in env.data) {
            val bucket = JSONObject()
            for (variable in vars) {
                val parsed =
                    try {
                        JSONObject(variable.value)
                    } catch (t: Throwable) {
                        org.json.JSONTokener(variable.value).nextValue()
                    }
                bucket.put(variable.key, parsed)
            }
            owners.put(owner, bucket)
        }
        return owners.toString()
    }

    private fun readMutations(
        cx: Context,
        scope: Scriptable,
    ): Mutation {
        val probe =
            "JSON.stringify({w: $STATE_VAR.writes, d: $STATE_VAR.deletes, o: $STATE_VAR.ops})"
        val raw = runCatching { cx.evaluateString(scope, probe, "sandbox", 1, null) }.getOrNull()
            ?: return Mutation()
        val json = runCatching { JSONObject(Context.toString(raw)) }.getOrNull() ?: return Mutation()

        val writes =
            arrayRows(json, "w").mapNotNull { row ->
                val owner = row.optString(0)
                val key = row.optString(1)
                if (owner.isBlank() || key.isBlank()) null else SandboxVar(owner, key, row.optString(2))
            }
        val deletes =
            arrayRows(json, "d").mapNotNull { row ->
                val owner = row.optString(0)
                val key = row.optString(1)
                if (owner.isBlank() || key.isBlank()) null else SandboxVar(owner, key, "")
            }
        val ops =
            arrayRows(json, "o").mapNotNull { row ->
                val kind = row.optString(0)
                val name = row.optString(1)
                if (kind.isBlank() || (kind != "unmountAll" && name.isBlank())) {
                    null
                } else {
                    MacroOp(kind, name, row.optString(2), row.optBoolean(3, true))
                }
            }
        return Mutation(writes, deletes, ops)
    }

    private fun arrayRows(
        json: JSONObject,
        key: String,
    ): List<JSONArray> {
        val array = json.optJSONArray(key) ?: return emptyList()
        val rows = ArrayList<JSONArray>(array.length())
        for (i in 0 until array.length()) array.optJSONArray(i)?.let { rows.add(it) }
        return rows
    }

    fun notifySendResult(
        callbacks: List<Function>,
        conversationId: String,
        result: String,
        reason: String = "",
        segmentsJson: String = "",
    ): Rendered {
        if (callbacks.isEmpty()) return Rendered("", emptyList(), emptyList(), emptyList())
        val scope = callbacks.first().parentScope ?: return Rendered("", emptyList(), emptyList(), emptyList())
        val cx = DeadlineFactory(System.currentTimeMillis() + TIMEOUT_MS).enterContext()
        try {
            cx.optimizationLevel = -1
            cx.languageVersion = Context.VERSION_ES6
            cx.setClassShutter(javaBlocked)
            cx.instructionObserverThreshold = OBSERVER_THRESHOLD

            val argument = cx.newObject(scope)
            ScriptableObject.putProperty(argument, "id", conversationId)
            ScriptableObject.putProperty(argument, "result", result)
            if (reason.isNotBlank()) ScriptableObject.putProperty(argument, "reason", reason)

            if (segmentsJson.isNotBlank()) {
                fillSegmentStatus(cx, scope, argument, segmentsJson)
            }

            for (callback in callbacks) {
                runCatching { callback.call(cx, scope, scope, arrayOf<Any>(argument)) }
                    .onFailure { ModLog.w("会话结果回调执行失败", it) }
            }
            val mutations = readMutations(cx, scope)
            return Rendered("", mutations.writes, mutations.deletes, mutations.ops)
        } finally {
            Context.exit()
        }
    }

    private fun fillSegmentStatus(
        cx: Context,
        scope: Scriptable,
        argument: Scriptable,
        segmentsJson: String,
    ) {
        try {
            val status = cx.newObject(scope)
            val array = org.json.JSONArray(segmentsJson)
            var i = 0
            while (i < array.length()) {
                val item = array.optJSONObject(i)
                if (item != null) {
                    val entry = cx.newObject(scope)
                    ScriptableObject.putProperty(entry, "handle", item.optString("handle"))
                    ScriptableObject.putProperty(entry, "kind", item.optString("kind"))
                    ScriptableObject.putProperty(entry, "ok", item.optBoolean("ok"))
                    ScriptableObject.putProperty(entry, "name", item.optString("name"))
                    ScriptableObject.putProperty(entry, "reason", item.optString("reason"))
                    ScriptableObject.putProperty(status, item.optString("handle"), entry)
                }
                i++
            }
            val state = ScriptableObject.getProperty(scope, STATE_VAR)
            if (state is Scriptable) ScriptableObject.putProperty(state, "segmentStatus", status)
            ScriptableObject.putProperty(argument, "segments", array)
        } catch (t: Throwable) {
            ModLog.w("分段结果注入失败", t)
        }
    }

    private fun callbacksOf(scope: Scriptable): List<Function> {
        val state = ScriptableObject.getProperty(scope, STATE_VAR) as? Scriptable ?: return emptyList()
        val array = ScriptableObject.getProperty(state, "callbacks") as? Scriptable ?: return emptyList()
        val length = (ScriptableObject.getProperty(array, "length") as? Number)?.toInt() ?: 0
        val result = ArrayList<Function>(length)
        for (index in 0 until length) {
            (ScriptableObject.getProperty(array, index) as? Function)?.let { result.add(it) }
        }
        return result
    }

    private data class Mutation(
        val writes: List<SandboxVar> = emptyList(),
        val deletes: List<SandboxVar> = emptyList(),
        val ops: List<MacroOp> = emptyList(),
    )

    private fun decodeSegments(json: String): List<SendSegment> {
        val array =
            try {
                org.json.JSONArray(json)
            } catch (t: Throwable) {
                return emptyList()
            }
        val segments = ArrayList<SendSegment>()
        var i = 0
        while (i < array.length()) {
            val item = array.optJSONObject(i)
            val kind = item?.optString("kind").orEmpty()
            if (kind.isNotEmpty()) {
                segments.add(
                    SendSegment(
                        kind = kind,
                        text = item.optString("text"),
                        name = item.optString("name"),
                        id = item.optString("id"),
                        handle = item.optString("handle"),
                    ),
                )
            }
            i++
        }
        return segments
    }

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
        function pick(list){ if (!list || list.length === 0) return ""; return list[Math.floor(Math.random() * list.length)]; }
        function pad(n){ n = Math.trunc(n); return (n < 10 ? "0" : "") + n; }
        function repeat(s, n){ var acc = ""; for (var i = 0; i < n; i++) acc += s; return acc; }
        function random(a, b){ if (b === undefined){ b = a; a = 0; } return Math.floor(a + Math.random() * (b - a)); }
        function shuffle(list){ var arr = list.slice(); for (var i = arr.length - 1; i > 0; i--){ var j = Math.floor(Math.random() * (i + 1)); var t = arr[i]; arr[i] = arr[j]; arr[j] = t; } return arr; }
        function countdown(target){ var t = (typeof target === "number") ? target : new Date(target).getTime(); var now = new Date(); now.setHours(0,0,0,0); return Math.round((t - now.getTime()) / 86400000); }
        function nextNewYear(){ var now = new Date(); var y = now.getFullYear(); var target = new Date(y, 0, 1); if (target.getTime() < now.getTime()) target = new Date(y + 1, 0, 1); return target.getFullYear() + "-" + ("0" + (target.getMonth() + 1)).slice(-2) + "-" + ("0" + target.getDate()).slice(-2); }
        function untilNewYear(){ return countdown(new Date(nextNewYear()).getTime()); }
        function formatDate(date, pattern){ var d = (date === undefined) ? new Date() : ((typeof date === "number") ? new Date(date) : new Date(date)); var map = { yyyy: d.getFullYear(), MM: ("0" + (d.getMonth() + 1)).slice(-2), dd: ("0" + d.getDate()).slice(-2), HH: ("0" + d.getHours()).slice(-2), mm: ("0" + d.getMinutes()).slice(-2), ss: ("0" + d.getSeconds()).slice(-2) }; return pattern.replace(/yyyy|MM|dd|HH|mm|ss/g, function(k){ return map[k]; }); }
        ctx.builtin.pick = pick; ctx.builtin.pad = pad; ctx.builtin.repeat = repeat; ctx.builtin.random = random;
        ctx.builtin.shuffle = shuffle; ctx.builtin.countdown = countdown; ctx.builtin.nextNewYear = nextNewYear;
        ctx.builtin.untilNewYear = untilNewYear; ctx.builtin.formatDate = formatDate;

        __rt.data = (__rt.dataJson && __rt.dataJson.length > 1) ? JSON.parse(__rt.dataJson) : {};
        __rt.mounts = (__rt.mountJson && __rt.mountJson.length > 1) ? JSON.parse(__rt.mountJson) : [];
        __rt.tpl = (__rt.tplJson && __rt.tplJson.length > 1) ? JSON.parse(__rt.tplJson) : { thisid: "", parent: { id: "", childs: [] } };
        ctx.template = ctx.template || {};
        ctx.template.template = __rt.tpl.template || { id: "", name: "" };
        ctx.template.parent = __rt.tpl.parent || { id: "", name: "", childs: [] };
        __rt.convs = (__rt.convJson && __rt.convJson.length > 1) ? JSON.parse(__rt.convJson) : [];
        __rt.writes = []; __rt.deletes = []; __rt.ops = []; __rt.owner = ""; __rt.callbacks = [];

        function __rtMacroApi(){
          if (String(__rt.owner).indexOf("macro:") !== 0) {
            throw new Error("ctx.macro 的读写只能在宏脚本里用");
          }
          var owner = __rt.owner;
          var own = __rt.data[owner];
          if (!own) { own = {}; __rt.data[owner] = own; }
          return {
            getvar: function(name){ name = String(name); return Object.prototype.hasOwnProperty.call(own, name) ? own[name] : undefined; },
            setvar: function(name, value){ if (__rt.preview) return; name = String(name); own[name] = value; __rt.writes.push([owner, name, JSON.stringify(value === undefined ? null : value)]); },
            deletevar: function(name){ if (__rt.preview) return false; name = String(name); if (Object.prototype.hasOwnProperty.call(own, name)) { delete own[name]; __rt.deletes.push([owner, name]); return true; } return false; }
          };
        }
        ctx.macro = {
          getvar: function(name){ return __rtMacroApi().getvar(name); },
          setvar: function(name, value){ return __rtMacroApi().setvar(name, value); },
          deletevar: function(name){ return __rtMacroApi().deletevar(name); },
        };
        __rt.names = (__rt.namesJson && __rt.namesJson.length > 1) ? JSON.parse(__rt.namesJson) : {};
        __rt.preview = __rt.preview === true;
        function __rtChooseOwner(owner){
          __rt.owner = owner;
          var isMacro = String(owner).indexOf("macro:") === 0;
          __rt.macroId = isMacro ? String(owner).substring(6) : "";
          ctx.macro.id = __rt.macroId;
          ctx.macro.name = isMacro ? (__rt.names[__rt.macroId] || "") : "";
        }

        function __rtSyncResult(){
          var chosen = ctx.result;
          if (typeof chosen === "string") chosen = [chosen];
          if (Object.prototype.toString.call(chosen) !== "[object Array]") chosen = [chosen];
          ctx.result = chosen;
          __rt.result0 = chosen;
        }

        var __rtSegments = [], __rtHead = [], __rtTail = [];
        var __rtStopped = false;

        function __rtInitResult(list){
          list.push = function(x){
            if (x && typeof x === "object" && (x.type === "emoji")){ __rtEmoji(x); return this.length; }
            return Array.prototype.push.call(this, x);
          };
        }

        function __rtResultText(){
          var arr = ctx.result;
          if (typeof arr === "string") arr = [arr];
          if (Object.prototype.toString.call(arr) !== "[object Array]") arr = [arr];
          return arr ? arr.join("\n").trim() : "";
        }

        function __rtResetResult(){
          ctx.result = [];
          __rtInitResult(ctx.result);
          __rt.result0 = ctx.result;
        }

        function __rtAppendText(text){
          if (!text) return null;
          var seg = { kind: "text", text: text };
          __rtSegments.push(seg);
          return seg;
        }

        function __rtFlushText(){
          var text = __rtResultText();
          __rtResetResult();
          return __rtAppendText(text);
        }

        function __rtEmoji(st){
          var item = { kind: "emoji", name: String(st.name || ""), id: st.id ? String(st.id) : "" };
          var mode = __rt.emojiPushMode || "split";
          if (mode === "appendLast"){ __rtTail.push(item); return; }
          if (mode === "prependFirst"){ __rtHead.push(item); return; }
          if (mode === "emojiOnly"){ __rtSegments.push(item); return; }
          __rtFlushText();
          __rtSegments.push(item);
        }

        ctx.commit = function(){
          var seg = __rtFlushText();
          return { handle: seg ? ("seg-" + __rtSegments.length) : "", index: __rtSegments.length };
        };

        ctx.submit = function(){
          __rtFlushText();
          throw { __rtStop: true, __rtKind: "submit" };
        };

        ctx.exit = function(){
          __rtStopped = true;
          __rtSegments = []; __rtHead = []; __rtTail = [];
          __rtResetResult();
          throw { __rtStop: true, __rtKind: "exit" };
        };

        ctx.segment = function(handle){
          var table = __rt.segmentStatus || {};
          return table[handle] || { handle: handle, status: "pending" };
        };

        function __rtFinalize(){
          if (__rtStopped) return "[]";
          __rtFlushText();
          var out = [].concat(__rtHead, __rtSegments, __rtTail);
          for (var i = 0; i < out.length; i++){ out[i].handle = "seg-" + (i + 1); }
          __rtHead = []; __rtTail = [];
          return JSON.stringify(out);
        }

        __rt.emojis = (__rt.emojisJson && __rt.emojisJson.length > 2) ? JSON.parse(__rt.emojisJson) : [];
        function __rtEmojiByName(name){
          var list = __rt.emojis || [];
          for (var i = 0; i < list.length; i++){
            if (String(list[i].name) === String(name)) {
              return { type: "emoji", name: list[i].name, static: list[i].static, animate: list[i].animate };
            }
          }
          return null;
        }
        function emoji(name){ return __rtEmojiByName(name); }
        ctx.emoji = {
          /** 全部表情：`[{name, static, animate}]`；可传函数自行筛选。 */
          list: function(filter){
            var list = (__rt.emojis || []).slice();
            if (typeof filter === "function") return list.filter(function(it){ return filter(it); });
            return list;
          },
          /** 按名字精确取一个表情对象，找不到返回 null。 */
          get: function(name){ return __rtEmojiByName(name); }
        };

        function __rtTarget(target){
          if (!target) return ["", true];
          if (typeof target === "string") return [String(target), true];
          if (target.conversation) return [String(target.conversation), true];
          if (target.template) return [String(target.template), !(target.inherit === false)];
          return ["", true];
        }
        __rt.info = (__rt.infoJson && __rt.infoJson.length > 1) ? JSON.parse(__rt.infoJson) : {};
        function __rtCheckMacroId(id){
          var table = (__rt.info && __rt.info.macros) ? __rt.info.macros : null;
          if (!table) return;
          if (!table[String(id)]) {
            throw new Error("找不到这个宏 id：" + String(id) + "（这里要传宏的 id，不是名字）");
          }
        }
        function __rtLookup(kind, id){
          var table = __rt.info[kind] || {};
          var hit = table[String(id)];
          return hit || null;
        }
        function __rtMatchConv(item, filter){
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
            if (typeof filter === "function") return __rt.convs.filter(filter);
            return __rt.convs.filter(function(item){ return __rtMatchConv(item, filter); });
          },
          getConversation: function(id){ return __rtLookup("conversations", id); },
          getTemplate: function(id){ return __rtLookup("templates", id); },
          getMacro: function(id){ return __rtLookup("macros", id); },
          getMacros: function(){
            var table = __rt.info.macros || {};
            var out = [];
            for (var k in table) { if (Object.prototype.hasOwnProperty.call(table, k)) out.push(table[k]); }
            return out;
          },
          mountMacro: function(id, target){
            if (__rt.preview) return;
            __rtCheckMacroId(id);
            var t = __rtTarget(target);
            __rt.ops.push(["mount", String(id), t[0], t[1]]);
          },
          unmountMacro: function(id, target){
            if (__rt.preview) return;
            __rtCheckMacroId(id);
            var t = __rtTarget(target);
            __rt.ops.push(["unmount", String(id), t[0], t[1]]);
          },
          unmountAll: function(target){
            if (__rt.preview) return;
            var t = __rtTarget(target);
            __rt.ops.push(["unmountAll", "", t[0], t[1]]);
          }
        };

        function __rtRegisterCallback(fn){
          if (typeof fn !== "function") throw new Error("ctx.registerCallback 需要一个函数");
          if (__rt.preview) return;
          __rt.callbacks.push(fn);
        }
        ctx.registerCallback = __rtRegisterCallback;
        """.trimIndent()
}
