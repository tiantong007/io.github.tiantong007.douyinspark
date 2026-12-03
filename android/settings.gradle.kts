pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
        mavenLocal {
            content {
                includeGroup("io.github.libxposed")
            }
        }
    }
    versionCatalogs {
        create("libs")
    }
}

rootProject.name = "DouyinSparkCC"

// 共享业务库：续火花引擎、配置、宿主 hook、界面组件
include(":core-spark")
// 工具层：MCP 工具 + 逆向调试，只有 B 版（full）依赖，A 版（lite）不编译进来
include(":core-tools")
// application 模块：lite=A 版只续火花；full=B 版带工具
include(":app")
