package com.tiantong.spark.app.script

import com.tiantong.spark.app.config.model.TemplateVar

object TemplateVarPrelude {
    fun of(variables: List<TemplateVar>): String {
        if (variables.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("ctx.template = ctx.template || {};").append('\n')
        sb.append("ctx.template.vars = ctx.template.vars || {};").append('\n')
        for (v in variables) {
            if (v.name.isBlank()) continue
            val key = v.name.replace("\\", "\\\\").replace("\"", "\\\"")
            if (v.expr.isBlank()) {
                sb.append("ctx.template.vars[\"").append(key).append("\"] = null;").append('\n')
            } else {
                sb.append("try { ctx.template.vars[\"").append(key).append("\"] = (function(){ return (").append('\n')
                sb.append(v.expr)
                sb.append('\n').append("); })(); } catch (e) { ctx.template.vars[\"").append(key).append("\"] = null; }").append('\n')
            }
        }
        return sb.toString()
    }
}
