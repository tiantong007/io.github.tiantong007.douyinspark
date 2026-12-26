# build.ps1 — 一键：编译 → zipalign → 签名 → 输出到 release\
#
# 用法:
#   .\build.ps1                    签 A 版(lite)  → release\douyinspark.apk
#   .\build.ps1 -Flavor full       签 B 版(full)  → release\douyinpro.apk
#   .\build.ps1 -Flavor full -CompileOnly   只做编译检查：不打包、不写 release\、不生成 .build.json
#   .\build.ps1 -Flavor full -TestOnly      只跑单元测试：不打包、不写 release\、不生成 .build.json
#   .\build.ps1 -Flavor full -NoDaemon      本次用一次性 Gradle 进程（旧行为，排障用）
#
# 默认复用常驻 Gradle 守护进程，省去每次冷启动；Kotlin 编译仍在进程内（见 android\gradle.properties）。
#
# 工程无 native 库，只出一个通用 APK（不再按 ABI 分包）。
# -Arm64Only 仅为兼容旧脚本保留，无实际作用。
# 本机专有配置（不入库）：keystore\local.env.ps1，示例：
#   $env:JAVA_HOME         = 'C:\path\to\jdk21'
#   $env:ANDROID_HOME      = 'C:\path\to\android-sdk'
#   $env:SPARK_KS_FILE     = 'C:\path\to\keystore\release.keystore'
#   $env:SPARK_KS_ALIAS    = 'release'
#   $env:SPARK_BUILD_TOOLS = '36.0.0'    # 可省略
#
# 签名口令（同样不入库，任选一种）:
#   1) 环境变量  SPARK_KS_PASS / SPARK_KEY_PASS
#   2) 文件      keystore\signing.txt —— 第一行 store 口令，第二行 key 口令
#
# 产物: release\douyinspark.apk / release\douyinpro.apk
#       另写同名 .build.json，记录 commit + 版本 + 源码指纹 + sha256，发版时用来确认包与当前源码一致
param(
    [switch]$Arm64Only,
    [switch]$SkipCheck,
    [switch]$CompileOnly,
    [switch]$TestOnly,
    [switch]$NoDaemon,
    [ValidateSet("lite","full")]
    [string]$Flavor = "lite"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path

# keystore\ 已被 .gitignore 排除，本机路径与口令都放这里
$localEnv = Join-Path $root "keystore\local.env.ps1"
if (Test-Path $localEnv) { . $localEnv }

if (-not $env:JAVA_HOME)    { throw "缺少 JAVA_HOME：设置环境变量，或在 keystore\local.env.ps1 里定义" }
if (-not $env:ANDROID_HOME) { throw "缺少 ANDROID_HOME：设置环境变量，或在 keystore\local.env.ps1 里定义" }

# 仅编译检查：只验证编译，不需要签名口令，不跑手册同步/版本校验，不产出安装包或构建记录
if ($CompileOnly) {
    $flavorCap = $Flavor.Substring(0,1).ToUpper() + $Flavor.Substring(1)
    $compileTask = ":app:compile${flavorCap}ReleaseKotlin"
    Write-Host "[编译检查] ${compileTask}（不打包、不写 release\）..." -ForegroundColor Cyan
    $compileArgs = @($compileTask, "--console=plain")
    if ($NoDaemon) { $compileArgs += "--no-daemon" }
    Push-Location "$root\android"
    & .\gradlew.bat @compileArgs
    $compileCode = $LASTEXITCODE
    Pop-Location
    if ($compileCode -ne 0) { throw "编译检查失败" }
    Write-Host "`n编译检查通过（未生成安装包）" -ForegroundColor Green
    exit 0
}

if ($TestOnly) {
    $testTasks =
        if ($Flavor -eq "full") {
            @(":core-spark:test", ":core-tools:test")
        } else {
            @(":core-spark:test")
        }
    Write-Host "[单元测试] $($testTasks -join ' ')（不打包、不写 release\）..." -ForegroundColor Cyan
    $testArgs = @($testTasks + @("--console=plain"))
    if ($NoDaemon) { $testArgs += "--no-daemon" }
    Push-Location "$root\android"
    & .\gradlew.bat @testArgs
    $testCode = $LASTEXITCODE
    Pop-Location
    if ($testCode -ne 0) { throw "单元测试失败" }
    Write-Host "`n单元测试通过（未生成安装包）" -ForegroundColor Green
    exit 0
}

$btVersion = if ($env:SPARK_BUILD_TOOLS) { $env:SPARK_BUILD_TOOLS } else { "36.0.0" }
$bt    = Join-Path $env:ANDROID_HOME "build-tools\$btVersion"
$ks    = if ($env:SPARK_KS_FILE)  { $env:SPARK_KS_FILE }  else { Join-Path $root "keystore\release.keystore" }
$alias = if ($env:SPARK_KS_ALIAS) { $env:SPARK_KS_ALIAS } else { "release" }

$store = $env:SPARK_KS_PASS
$key   = $env:SPARK_KEY_PASS
if (-not $store) {
    $f = Join-Path $root "keystore\signing.txt"
    if (Test-Path $f) {
        $lines = Get-Content $f | Where-Object { $_.Trim() -ne "" }
        $store = $lines[0].Trim()
        $key   = if ($lines.Count -gt 1) { $lines[1].Trim() } else { $store }
    }
}
if (-not $store) { throw "缺少签名口令：设置环境变量 SPARK_KS_PASS，或建 keystore\signing.txt（两行：store 口令 / key 口令）" }
if (-not $key)   { $key = $store }

if (-not (Test-Path $ks)) { throw "找不到 keystore: $ks（用 SPARK_KS_FILE 指定）" }

# 使用手册 = README 清洗版（不入库）；构建前同步 App 内 manual.md 与两个原型的 manualMd，避免漂移
$syncManual = Join-Path $root "tools\sync_manual.py"
if (Test-Path $syncManual) {
    & python $syncManual
    if ($LASTEXITCODE -ne 0) { throw "使用文档同步失败（tools\sync_manual.py）" }
}

# 构建前自检：版本号公式/锚点/是否已发过（tools\verify.py；-SkipCheck 可跳过）
$verify = Join-Path $root "tools\verify.py"
if (-not $SkipCheck -and (Test-Path $verify)) {
    Write-Host "[0/4] 版本校验..." -ForegroundColor Cyan
    & python $verify --stage prebuild
    if ($LASTEXITCODE -ne 0) { throw "构建前校验未通过，已中止。改完再构建，或用 -SkipCheck 跳过。" }
}

if ($Flavor -eq "full") {
    $needLite = Join-Path $root "tools\need_lite.py"
    if (Test-Path $needLite) {
        Write-Host "[lite] 检查 lite 是否需要重建..." -ForegroundColor DarkGray
        & python $needLite
    }
}

Write-Host "[1/4] 编译 (assemble${Flavor}Release)..." -ForegroundColor Cyan
$gradleArgs = @(":app:assemble${Flavor}Release", "--console=plain")
if ($NoDaemon) { $gradleArgs += "--no-daemon" }
Push-Location "$root\android"
& .\gradlew.bat @gradleArgs
$gradleCode = $LASTEXITCODE
Pop-Location
if ($gradleCode -ne 0) { throw "编译失败" }

$outDir = "$root\android\app\build\outputs\apk\$Flavor\release"

# 单包：splits 关闭后产物名不带 ABI，形如 app-lite-release-unsigned.apk
$unsigned = "$outDir\app-$Flavor-release-unsigned.apk"
if (-not (Test-Path $unsigned)) { throw "没找到产物：$unsigned" }
$aligned = "$root\.tmp\aligned.apk"
$signed  = if ($Flavor -eq "full") { "$root\release\douyinpro.apk" } else { "$root\release\douyinspark.apk" }
New-Item -ItemType Directory -Force "$root\.tmp" | Out-Null
New-Item -ItemType Directory -Force "$root\release" | Out-Null

Write-Host "[2/4] 对齐 ..." -ForegroundColor Cyan
& "$bt\zipalign.exe" -p -f 4 $unsigned $aligned

Write-Host "[3/4] 签名 ..." -ForegroundColor Cyan
& "$bt\apksigner.bat" sign --ks $ks --ks-pass "pass:$store" --key-pass "pass:$key" --out $signed $aligned

Write-Host "[4/4] 校验 ..." -ForegroundColor Cyan
& "$bt\apksigner.bat" verify --print-certs $signed | Select-Object -First 3
Get-Item $signed | Select-Object Name, Length

# 构建记录：发版时 verify.py --stage release 用它确认包与当前版本/源码一致
$fingerprint = Join-Path $root "tools\source_fingerprint.py"
if (-not (Test-Path $fingerprint)) { throw "缺少源码指纹脚本：$fingerprint" }
$sourceHash = (& python $fingerprint --flavor $Flavor | Out-String).Trim()
if ($LASTEXITCODE -ne 0 -or $sourceHash -notmatch '^[0-9a-f]{64}$') {
    throw "源码指纹计算失败（tools\source_fingerprint.py）"
}
$gradleFile = Join-Path $root "android\app\build.gradle.kts"
$gradleText = Get-Content -LiteralPath $gradleFile -Raw
$codeMatch = [regex]::Match($gradleText, 'sparkCode\s*=\s*(\d+)')
$nameMatch = [regex]::Match($gradleText, 'sparkName\s*=\s*"([^"]+)"')
if (-not $codeMatch.Success -or -not $nameMatch.Success) {
    throw "无法从 android\app\build.gradle.kts 读取 sparkCode / sparkName"
}
$meta = [ordered]@{
    commit      = (git -C $root rev-parse HEAD).Trim()
    flavor      = $Flavor
    versionCode = [int]$codeMatch.Groups[1].Value
    versionName = $nameMatch.Groups[1].Value
    sourceHash  = $sourceHash
    builtAt     = (Get-Date).ToString("o")
    sha256      = (Get-FileHash $signed -Algorithm SHA256).Hash.ToLower()
}
$json = $meta | ConvertTo-Json
[System.IO.File]::WriteAllText("$signed.build.json", $json, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "`n完成，产物在 $root\release\" -ForegroundColor Green
