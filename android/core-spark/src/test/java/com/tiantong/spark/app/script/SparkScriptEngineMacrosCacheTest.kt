package com.tiantong.spark.app.script

import org.junit.Assert.assertEquals
import org.junit.Test

class SparkScriptEngineMacrosCacheTest {
    @Test
    fun `compiled macros reusable across scopes`() {
        val env = SparkScriptEngine.SandboxEnv(emptyMap(), "[]")
        val a = SparkScriptEngine.renderFull("ctx.result = ['one']", emptyMap(), env, "", "")
        val b = SparkScriptEngine.renderFull("ctx.result = ['two']", emptyMap(), env, "", "")
        val c = SparkScriptEngine.renderFull("ctx.result = [String(pick(['x']))]", emptyMap(), env, "", "")
        assertEquals("one", a.text)
        assertEquals("two", b.text)
        assertEquals("x", c.text)
        val again = SparkScriptEngine.renderFull("ctx.result = ['one']", emptyMap(), env, "", "")
        assertEquals(a.text, again.text)
    }
}
