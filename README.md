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
| **B 版（full / MCP 版）** | 抖音procc | `release/douyinpro.apk` | 续火花 + 精灵 + 媒体明细 + 关系变化 + 105 个工具 + REST / MCP |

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

## 功能

**续火花（A / B 版）**
- 自动续火花
- 状态看板与筛选
- 模板与文案
- 手动发送
- 定时唤醒
- 续火花规则
- 补发重试
- 运行日志
- 系统诊断
- 唤醒权限检查
- 任务收尾与静音

**精灵（B 版）**
- 精灵列表与刷新
- 火星、亲密度、等级
- 免费自动喂养
- 自动互动领取
- 任务同步
- 精灵工具 6 个

**媒体明细（B 版）**
- 采集当前作品
- 视频 / 音频 / 图文信息
- 链接复制
- 本地记录管理

**关系变化（B 版）**
- 立即采集
- 每日自动采集
- 快照对比
- 关注 / 粉丝 / 互关变化

**工具与接口（B 版）**
- 105 个工具
- 工具台
- 调试页
- REST：`127.0.0.1:19320/api`
- MCP：`127.0.0.1:19320/mcp`
- Provider 只读接口

## 工具分类

私信 11 · 账号 9 · 视频 6 · 搜索 2 · 评论 6 · 互动 3 · 发布 3 · 数据库 4 · 通知 2 · 精灵 6 · 续火花 10 · 配置 2 · 数据 5 · 系统 3 · 逆向调试 33

完整列表见 [docs/工具目录.md](docs/工具目录.md)。

## 安装

1. 安装 APK。
2. LSPosed 启用模块并勾选「抖音」。
3. 强制停止抖音后重新打开。
4. 打开模块 App，确认运行日志已接通。
5. 打开自动续火花并完成唤醒权限检查。

## 连接

```powershell
adb forward tcp:19320 tcp:19320
```

## 安全边界

- lite：只续火花，不申请 `INTERNET`，不提供工具和 MCP。
- full：`INTERNET` 仅用于本机回环 `127.0.0.1:19320`。
- 配置和快照保存在本机。

## 构建

```powershell
.\build.ps1 -Flavor lite     # → release\douyinspark.apk
.\build.ps1 -Flavor full     # → release\douyinpro.apk
```

## 许可

Apache-2.0，见 [LICENSE](LICENSE)。接口与工具见 [docs/接口契约.md](docs/接口契约.md)、[docs/工具目录.md](docs/工具目录.md)。

致谢 [yfishyon/doumcp](https://github.com/yfishyon/doumcp)、[WorldMargin/SparkFlame](https://github.com/WorldMargin/SparkFlame)（Apache-2.0）。
