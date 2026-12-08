package com.tiantong.spark.app.script

import com.tiantong.spark.app.config.model.TemplateVar

object TemplateVarPrelude {
    fun of(variables: List<TemplateVar>): String {
        val active = variables.filter { it.name.isNotBlank() }
        if (active.isEmpty()) return ""
        return buildString {
            appendLine("ctx.template = ctx.template || {};")
            appendLine("ctx.template.vars = ctx.template.vars || {};")
            for (v in active) {
                val key = escape(v.name)
                if (v.expr.isBlank()) {
                    appendLine("ctx.template.vars[\"$key\"] = null;")
                } else {
                    appendLine("try { ctx.template.vars[\"$key\"] = (function(){ return (")
                    appendLine(v.expr)
                    appendLine("); })(); } catch (e) { ctx.template.vars[\"$key\"] = null; }")
                }
            }
        }
    }

    private fun escape(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"")
}
