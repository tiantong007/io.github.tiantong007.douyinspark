apply(plugin = "base")

tasks.register("Delete", Delete::class) {
    delete(rootProject.layout.buildDirectory)
}

// 注释 lint：禁止 Kotlin 注释，棘轮只允许下降（见 tools/lint_comments.py）
tasks.register<Exec>("lintNoComments") {
    group = "verification"
    description = "禁止在 Kotlin 源码中写注释（棘轮：只减不增）"
    workingDir = rootProject.projectDir.parentFile
    commandLine("python", "tools/lint_comments.py")
}

tasks.named("check") { dependsOn("lintNoComments") }
