plugins {
    alias(libs.plugins.agp.library)
}

/**
 * 工具层（只在 B 版「自用全功能」里编译进去，A 版不依赖本模块）。
 *
 * 全部代码来自 doumcp（MCP 工具 + 逆向调试），包名统一改到 `com.tiantong.spark.tools`。
 * 续火花业务在 `:core-spark`，本模块不反向依赖它，保持 A 版可整体剥离。
 */
android {
    namespace = "com.tiantong.spark.tools"
    buildToolsVersion = "36.0.0"
    compileSdk = 36

    defaultConfig {
        minSdk = 28
        buildConfigField("String", "VERSION_NAME", "\"v3.4.14\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        resources {
            merges += "META-INF/xposed/*"
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":core-spark"))
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    // Xposed API 仅注入进程内可见，compileOnly 不进 APK
    compileOnly(libs.libxposed.api)
    implementation(libs.mcp.sdk.server)
    implementation(libs.ktor.server.cio)
    implementation(libs.dexkit)
    implementation(libs.fastkv)
}
