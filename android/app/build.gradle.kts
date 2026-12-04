import java.util.Properties

plugins {
    alias(libs.plugins.agp.app)
}

/**
 * application 模块 —— 只装壳：入口类、设置页注入器、图标、字符串、清单。
 *
 * 业务全部在 `:core-spark`；`edition` flavor 区分 lite（无工具层）与 full（带 `:core-tools`）。
 * 两个 flavor 共用 applicationId，只能装一个。
 *
 * 打包：`./gradlew :app:assembleRelease`
 */

// 签名信息读取自根目录 release-signing.properties（不入库），缺失时不签名
val releaseSigning =
    rootProject.file("release-signing.properties").takeIf { it.exists() }?.let { props ->
        Properties().apply { props.inputStream().use { load(it) } }
    }

android {
    namespace = "com.tiantong.spark.shell"
    buildToolsVersion = "36.0.0"
    compileSdk = 36

    if (releaseSigning != null) {
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(releaseSigning.getProperty("storeFile"))
                storePassword = releaseSigning.getProperty("storePassword")
                keyAlias = releaseSigning.getProperty("keyAlias")
                keyPassword = releaseSigning.getProperty("keyPassword")
            }
        }
    }

    defaultConfig {
        // 应用 id 与版本号唯一真源：发版只改下面两行 sparkCode / sparkName
        applicationId = "io.github.tiantong007.douyinspark"
        // versionCode = MAJOR*100000 + MINOR*1000 + PATCH，见 AGENTS.md 版本号段
        // 调试构建（build.ps1 -Dbg N）经 -PsparkDbg 覆盖，不写文件、不占正式序列：
        // 号段取正式号*1000+N，versionName 带 -dbg.N 后缀，发布守卫据此拒绝上线。
        val sparkCode = 305015
        val sparkName = "v3.5.15"
        val sparkDbg = (project.findProperty("sparkDbg") as String?)?.toIntOrNull()
        versionCode = if (sparkDbg != null) sparkCode * 1000 + sparkDbg else sparkCode
        versionName = if (sparkDbg != null) "$sparkName-dbg.$sparkDbg" else sparkName
        minSdk = 28
        targetSdk = 36
    }

    // 两种产品形态：
    //   standalone —— 只服务续火花，Provider 仅允许本模块 / 抖音 / root
    //   bridge     —— 额外允许 adb shell 与 AutoJs6 只读，供 dy.js 等外部脚本取数据
    // 两者 applicationId 相同，不能同时安装；按需选一个出包。
    flavorDimensions += "edition"
    productFlavors {
        // A 版：只续火花，给别人用，无工具层、无外部接口
        create("lite") {
            dimension = "edition"
            manifestPlaceholders["bridgeEnabled"] = "false"
            manifestPlaceholders["appLabel"] = "抖音续火花cc"
            buildConfigField("boolean", "HAS_TOOLS", "false")
        }
        // B 版：自用全功能，带工具层 + 只读 Provider 接口
        create("full") {
            dimension = "edition"
            versionNameSuffix = "-full"
            manifestPlaceholders["bridgeEnabled"] = "true"
            manifestPlaceholders["appLabel"] = "抖音续火花cc·全功能"
            buildConfigField("boolean", "HAS_TOOLS", "true")
        }
    }

    // 不按 ABI 分包：工程无 native 库，纯 Java/Kotlin，一个 APK 通吃所有设备。
    // 之前开 splits.abi 会产出两份 MD5 相同的包（armeabi-v7a 是假的），已关闭。
    splits {
        abi {
            isEnable = false
            reset()
            isUniversalApk = false
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles("proguard-base.pro")
            signingConfig = releaseSigning?.let { signingConfigs["release"] }
        }
        debug {
            // 调试包与发布包同一签名（覆盖安装不丢登录态，便于真机联调）
            signingConfig = releaseSigning?.let { signingConfigs["release"] }
        }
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
        abortOnError = true
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(project(":core-spark"))
    "fullImplementation"(project(":core-tools"))
    compileOnly(libs.libxposed.api)

}
