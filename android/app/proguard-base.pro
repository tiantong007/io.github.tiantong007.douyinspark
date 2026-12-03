-dontwarn io.github.libxposed.annotation.**
-adaptresourcefilecontents META-INF/xposed/java_init.list

# Xposed 入口类：由 framework 按类名反射实例化，不能被改名或裁掉
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}

-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, AnnotationDefault

# ---- Rhino 脚本引擎：release 必须整包保留 ----
# Rhino 大量使用反射与按类名查找，被 R8 重命名 / 裁剪后脚本执行会直接失败
# （症状：模板预览报「预览失败：<混淆后的类名>」）。
-keep class org.mozilla.javascript.** { *; }
-keepclassmembers class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**

# 脚本上下文 ctx.* 与引擎自身的类会被 JS 按名字访问
-keep class com.tiantong.spark.app.script.** { *; }
-keepclassmembers class com.tiantong.spark.app.script.** { *; }

# flavor 提供的实现由 Class.forName 按名字加载，改名就找不到
-keep class com.tiantong.spark.shell.CapabilitiesImpl { *; }
-keep class com.tiantong.spark.shell.FullFeatureImpl { *; }

# Rhino 内部有一条 JSON 转换路径引用 java.beans.*（Android 上没有这些类），
# R8 的 missing class 检查会因此中断构建；那条路径在 Android 上不会执行。
-dontwarn java.beans.**

# ---- :core-tools (doumcp MCP 工具层) ----
-dontwarn java.lang.management.**
-keep class com.tiantong.spark.tools.** { *; }
-keep class io.ktor.** { *; }
-keep class io.modelcontextprotocol.** { *; }
-keep class kotlinx.coroutines.** { *; }
-dontwarn io.ktor.**
-dontwarn io.modelcontextprotocol.**
-dontwarn kotlinx.coroutines.**
