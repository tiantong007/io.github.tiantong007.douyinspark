# ADR 0002：lite / full 双包改为独立 applicationId（路线 B）

- 状态：已采纳（2026-12-09）
- 关联：ADR 0001 §11（历史决策「A/B 双包同 applicationId，只能装一个」）——本 ADR 取代其包名部分，ADR 0001 作为历史记录保留不改。

## 背景
需求：让 **lite 与 full 各自拥有一个 LSPosed 商店条目、各自独立自动更新**。
Xposed-Modules-Repo 的硬约束（其官方 README）：**每个商店仓根目录只放 5 个发行文件，且一个商店仓只对应一个 applicationId**。原方案两包共用 `io.github.tiantong007.douyinspark`，因此只能占一个商店条目。

## 决策
两个 flavor 各配独立 applicationId：
- lite：`io.github.tiantong007.douyinspark`（沿用 base 包，现有商店仓继续服务 lite；存量用户无感）
- full：`io.github.tiantong007.douyinpro`（新建商店仓 `Xposed-Modules-Repo/io.github.tiantong007.douyinpro`）

`applicationId` 在 `app/build.gradle.kts` 的 `productFlavors` 内分别配置，与代码 `namespace` 无关（SparkFlame 即活例：namespace=`com.worldmargin.autospark`、applicationId=`io.github.worldmargin.sparkflame`）。契约约定「商店仓名 = applicationId」。

## 代价与对策
- **可同时安装**（两 applicationId）→ 有「双注入 / 双向抖音重复发续火花」风险。对策：`hookApplicationAttach` 首进程守卫——当自身是 lite 且检测到 full 包已安装时，lite 跳过调度（installRefreshReceiver/scheduleOnAppStart/startDayWatcher），日志提示「lite 版让位」，把续火花让给 full。
- 不能覆盖安装、配置不共享 → 配置走 App 内导出/导入。
- 发布链双轨 → `publish.py` 按 flavor 推两个镜像仓；`sync-mirror.py` 参数化 `--flavor full|lite`、`--remote xposed|xposed-lite`。

## 运行期包名的实现要点
`applicationId` 编译期无法在运行时直接取（无 BuildConfig 该字段的注入点，且模块运行在宿主进程）。做法：`libxposed` 的 `moduleApplicationInfo.packageName` → `SparkerEntry.onModuleLoaded(module, process, modulePackage)` → 写入 `ModuleIdentity.packageName`（`@Volatile`，缺省 base 包名）。原先散落的 `MODULE_PACKAGE` 常量（SparkTuning / SettingsInjector）、`HostProbe` / `SettingsInjector` / `ConfigContract.install` 的硬编码全部改读 `ModuleIdentity.packageName`。

## 后果 / 运维前提
- 需新建 `Xposed-Modules-Repo/io.github.tiantong007.douyinpro` 仓并加 git remote `xposed-pro`、首推。
- 发布顺序不变：先提交 main → 构建 → 打 tag → publish（双仓）。
