# 抖音续火花cc · 抖音procc（douyinspark）

<p align="center">
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark"><img src="https://img.shields.io/badge/源码仓库-douyinspark-181717?logo=github" alt="源码仓库"></a>
  <a href="https://github.com/Xposed-Modules-Repo/io.github.tiantong007.douyinspark"><img src="https://img.shields.io/badge/A版-抖音续火花cc-2f81f7" alt="A版仓库"></a>
  <a href="https://github.com/Xposed-Modules-Repo/io.github.tiantong007.douyinpro"><img src="https://img.shields.io/badge/B版-抖音procc-d73a4a" alt="B版仓库"></a>
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/stargazers"><img src="https://img.shields.io/github/stars/tiantong007/io.github.tiantong007.douyinspark?style=social" alt="Star"></a>
  <a href="https://github.com/tiantong007/io.github.tiantong007.douyinspark/issues"><img src="https://img.shields.io/github/issues/tiantong007/io.github.tiantong007.douyinspark" alt="Issue"></a>
</p>

抖音「自动续火花」LSPosed 模块：给抖音判定今天还没互动的会话，自动发一条你自己写的私信，每会话每天最多一条。

| 版本 | 应用名 | 产物 | 内容 |
|---|---|---|---|
| **A 版（lite）** | 抖音续火花cc | `release/douyinspark.apk` | 只续火花 |
| **B 版（full / MCP 版）** | 抖音procc | `release/douyinpro.apk` | 续火花 + 105 个工具 + REST / MCP 接口 |

两包签名相同、包名独立，可同时安装；同装时 lite 自动让位。**只要续火花装 A 版；要工具和 MCP 接口装 B 版。**

<!-- version-anchor: v3.7.20 (307020) -->
**v3.7.20**（versionCode 307020）· Android 9+ / Root / LSPosed 2.x · 全 ABI 通用

## 界面预览

[在线原型 A 版](https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index.html) · [在线原型 B 版](https://tiantong007.github.io/io.github.tiantong007.douyinspark/ui/index-b.html)

<p align="center">
  <img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-status.png" width="230" alt="状态看板">
  <img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-drawer.png" width="230" alt="A版 侧边栏">
  <img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-drawer-b.png" width="230" alt="B版 侧边栏">
</p>

<p align="center"><sub>状态看板 · A 版侧边栏 · B 版侧边栏</sub></p>

<p align="center">
  <img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-media.png" width="230" alt="媒体明细">
  <img src="https://raw.githubusercontent.com/tiantong007/io.github.tiantong007.douyinspark/main/docs/ui/preview-relation.png" width="230" alt="关系变化">
</p>

<p align="center"><sub>媒体明细 · 关系变化（B 版）</sub></p>

## 安装

1. 装 APK（A 或 B），LSPosed 里启用并勾作用域「抖音」。
2. 强制停止抖音再打开；打开模块 App 一次，看「续火花设置 → 运行日志」有内容即接通。
3. 续火花设置 → 打开「自动续火花」→「唤醒权限」四项（精确闹钟 / 电池不限制 / 本应用自启动 / 抖音自启动）全部开启 →「测试唤醒」提示已拉起抖音即通。

覆盖安装不丢配置；换签名或卸载会丢。

## 怎么用

**看板**：第一行 `全部 / 已燃 / 待互动 / 待发 / 无火花` 和 `自动发送 / 不发送` 只是筛选。徽章是抖音真实状态（`已燃 / 待发 / 待互动 / N 天后消失 / 重燃中 / 无火花`）；名字下 `规则 / 固定发 / 固定不发` 是发送判定；红色 `未配文案` 表示没写文案，不会发送。**点某一行**进会话编辑写文案或改固定发；**行尾开关**是勾选手动发送。

**配文案（侧边栏 → 模板）**：内置 2 个模板可「用这个建模板」，我的模板可编辑 / 克隆 / 删除，也能批量克隆到会话。**每条会话必须写脚本或挂宏才会发**，只改模板正文不算。

**规则（续火花设置 → 续火花规则）**：选谁被自动续（待发 / 待重燃 / 门槛 / 最少天数 / 群聊 / 发送时段 / 间隔 / 失败上限 / 单条超时），默认有火花全续，可恢复默认；规则只决定发不发，不改徽章。续火花设置页顶部「自动续火花」是总开关。

**定时唤醒（续火花设置 → 续火花）**：打开「定时唤醒」，设唤醒时间和启动方式（自动 / 仅 root / 仅免 root），保持「调度兜底」开启。

**手动发 / 补发**：勾选会话 → 右下角「立即发送 N 个」→ 确认（不受自动名单限制）。设置里可开「补发重试」（时间 / 条数 / 间隔 / 轮数）和「任务收尾与运行」（回原应用 / 关抖音 / 留在抖音、静音）。

**确认成功**：续火花设置 → 运行日志看每轮发了谁、跳过谁、失败原因；自动发送每会话每天最多一条。

**B 版多出来的**：工具台（105 个工具）、调试（curl 示例）、媒体明细（先在抖音打开目标作品，回来点「采当前作品」直接后台读取，不切前台；读不到会提示）、关系变化（打开抖音自动采集，或点「立即采集」直接后台采集，不切前台；页面里可开每日自动采集，快照带编号和日期时间、可自选对比基准）。MCP：续火花设置 → MCP 服务 → 启用 MCP 服务，地址 `127.0.0.1:19320`（`/api`、`/mcp`，电脑先 `adb forward tcp:19320 tcp:19320`）。

**常见问题**：不自动发先看行内标签和运行日志（未配文案 / 固定不发 / 不在时段 / 被规则筛掉 / 总开关或唤醒权限没开）；重装后在 KernelSU / Magisk 重新授权并重跑唤醒权限自检。

## 从源码构建

```powershell
.\build.ps1 -Flavor lite     # → release\douyinspark.apk
.\build.ps1 -Flavor full     # → release\douyinpro.apk
```

## 许可

Apache-2.0，见 [LICENSE](LICENSE)。接口与工具见 [docs/接口契约.md](docs/接口契约.md)、[docs/工具目录.md](docs/工具目录.md)。致谢 [yfishyon/doumcp](https://github.com/yfishyon/doumcp)、[WorldMargin/SparkFlame](https://github.com/WorldMargin/SparkFlame)（Apache-2.0）。
