package com.tiantong.spark.app.script

import com.tiantong.spark.app.config.model.TemplateVar

object TemplateVarPrelude {
    fun of(variables: List<TemplateVar>): String {
        if (variables.isEmpty()) return ""
        val builder = StringBuilder("ctx.template = ctx.template || {};\nctx.template.vars = ctx.template.vars || {};\n")
        variables.forEach { variable ->
            if (variable.name.isBlank()) return@forEach
            val key = variable.name.replace("\\", "\\\\").replace("\"", "\\\"")

            if (variable.expr.isBlank()) {
                builder.append("ctx.template.vars[\"").append(key).append("\"] = null;\n")
                return@forEach
            }
            builder.append("try { ctx.template.vars[\"").append(key).append("\"] = (function(){ return (\n")
            builder.append(variable.expr)
            builder.append("\n); })(); } catch (e) { ctx.template.vars[\"").append(key).append("\"] = null; }\n")
        }
        return builder.toString()
    }
}
