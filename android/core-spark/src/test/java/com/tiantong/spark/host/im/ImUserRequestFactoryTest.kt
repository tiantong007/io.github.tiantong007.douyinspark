package com.tiantong.spark.host.im

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ImUserRequestFactoryTest {
    private enum class Scene {
        CACHE,
        CACHE_DB_NET,
    }

    private class BuilderRequest(
        val uid: String,
    ) {
        var source: String = ""
        var scene: Scene? = null

        class Builder {
            private var uid: String = ""
            private var source: String = ""
            private var scene: Scene? = null

            fun setUid(value: String): Builder {
                uid = value
                return this
            }

            fun setSource(value: String): Builder {
                source = value
                return this
            }

            fun setScene(value: Scene): Builder {
                scene = value
                return this
            }

            fun build(): BuilderRequest =
                BuilderRequest(uid).also {
                    it.source = source
                    it.scene = scene
                }
        }
    }

    private class LegacyRequest {
        var uid: String = ""
        var source: String = ""
        var scene: Scene? = null
    }

    @Test
    fun `builder request sets uid source and cache scene`() {
        val type = BuilderRequest::class.java
        val builderType =
            ImUserRequestFactory.builderType(
                type,
                type.classLoader ?: ClassLoader.getSystemClassLoader(),
            )

        val request = ImUserRequestFactory.buildWithBuilder(type, builderType, "uid-1")

        assertNotNull(request)
        request as BuilderRequest
        assertEquals("uid-1", request.uid)
        assertEquals("spark", request.source)
        assertEquals(Scene.CACHE_DB_NET, request.scene)
    }

    @Test
    fun `legacy request uses first string field and cache scene`() {
        val type = LegacyRequest::class.java
        val fields = ImUserRequestFactory.uidFields(type)
        val sceneField = ImUserRequestFactory.sceneField(type)

        val request = ImUserRequestFactory.buildLegacy(type, fields.first(), sceneField, "uid-2")

        assertNotNull(request)
        request as LegacyRequest
        assertEquals("uid-2", request.uid)
        assertEquals(Scene.CACHE_DB_NET, request.scene)
    }

    @Test
    fun `missing builder is reported as null instead of using a constructor guess`() {
        assertNull(ImUserRequestFactory.buildWithBuilder(LegacyRequest::class.java, null, "uid-3"))
    }
}
