# 抖音续火花 · MCP 脚本调试台 · 方案 V2（瘦身版）

> **本文档为唯一方案文件。V2 取代 V1《抖音全能助手 CC》（V1 已归档：`docs/archive/allinone_plan_v1_2026-11-30.md`）。**
> 分支 `feature/douyin-allinone-cc` · 基线 douyinspark v3.4.8(34800)
> **核心决策**：对真实产品而言，全能化那一套（发布 / 评论 / 养号 / 多号 / 群发 / digg-收藏-关注-分享补反射 / 11 个功能页 / UI 大改）**没有价值，全部砍掉**。真实价值只有两个——**续火花（已发布可用）** 和 **自己写的脚本（dy.js）**；缺的只有一根：一个能在电脑上实时戳进抖音进程、快速把脚本调通的**探针（MCP）**。

---

## 0. 定位（V2）

两个产物，一条主线：

| 产物 | 组成 | 联网 | 用途 |
|---|---|---|---|
| **spark（release）** | 纯续火花助手（现有，不动） | ❌ 零联网 | 上架 / 日常用 |
| **debug（debug）** | 续火花 + **本地 MCP Server（仅 `127.0.0.1` + 本地令牌）**，暴露 doumcp 的 33 个逆向调试工具 + 少量只读数据桥 | ✅ 仅 debug | 电脑端 MCP 客户端连上，实时 `findClasses / invokeMethod / hook / 读库` 调脚本 |

一句话：**生产是零联网续火花包；开发用带 MCP 的 debug 包，让 dy.js 脚本"电脑里实时试、不重装"。**

---

## 1. 留 / 砍（一表定生死）

| 项 | V2 处置 | 理由 |
|---|---|---|
| 续火花引擎（alarm 675 行 / msgType=5 火焰 / 模板 Rhino / ConfigProvider / SnapshotSync） | ✅ **保留** | 真产品，已发布 |
| 已移植 core（HostRuntime / Reflect / ModLog / DouToastHelper / SettingsInjector / ImMsgBridge） | ✅ **保留** | 是 MCP 工具的底座，不白搬 |
| **MCP Server（新增）** | ✅ **新增 = 本方案核心增量** | 脚本调试的唯一缺口 |
| doumcp 33 个逆向调试工具（域 9） | ✅ **搬（debug only）** | 就是"调试脚本"要的那组 |
| 少量只读数据桥（IM 读 / 数据库读 / 账号资料读 / 快照） | ✅ **按需接（S2）** | 脚本要取的数据点先在这里试通 |
| 11 个功能页 / `:ui-kit` 大改 | ❌ **砍** | 对产品无用 |
| 发布 / 评论 / 养号 / 多号 / 群发 | ❌ **砍** | 高风险、低价值 |
| digg / 收藏 / 关注 / 分享（补反射） | ❌ **砍** | 养号才需要，不做养号 |
| allinone flavor / 全能 monorepo 拆分 | ❌ **砍** | 不再需要双全能包 |
| dy.js「改造对接进生产」 | 🔁 **降级为调试期脚本** | 生产零联网，不依赖无障碍 |

---

## 2. 架构（贴合现有工程，不搞理想 monorepo）

现有：`android/app`（壳 + 续火花 UI）+ `android/core-spark`（宿主桥 + 续火花引擎 + 已移植 core）。

新增一个可整块剥离的模块：

```
android/
├─ app/                 # 壳 + 续火花 UI（现有）
├─ core-spark/          # 宿主桥 + 续火花引擎 + 已移植 core（现有）
└─ mcp-debug/           # ★新增：MCP Server + 33 调试工具 + 只读数据桥
```

- `:mcp-debug` **只由 app 的 debug 构建依赖**（`debugImplementation(":mcp-debug")`），release 不依赖、不打包、无 INTERNET。
- 若日后引入 productFlavor，则把 `:mcp-debug` 挂到 debug 维度；当前不引入 flavor，避免过度工程。
- debug 包加 `applicationIdSuffix ".debug"`，与正式包同机共存。

---

## 3. 关键技术设计

1. **传输**：手机端起 HTTP/SSE（或 streamable-http）于 `127.0.0.1:PORT`；电脑端 MCP 客户端经 `adb forward tcp:PORT tcp:PORT` 后用 stdio↔TCP 桥（如 mcp-proxy）连接。端口固定可配。
2. **鉴权**：启动生成随机 token 写 `filesDir/mcp_token`，`adb shell run-as … cat` 取出填客户端；**仅回环 + token 双保险**，防同机 App 乱连。
3. **生命周期**：设置页加"调试台开关"，手动起停；不常驻、不自启。
4. **工具底座**：直接复用已移植的 `HostRuntime / Reflect / ModLog / DouToastHelper`。
5. **安全裁剪**：release 用 sourceSet + R8 + 依赖断言；构建后校验 release APK **不含 `mcp-debug` 类、无 INTERNET 权限**。

---

## 4. 工具清单

**A. 调试组（搬，33 个，仅 debug）**
- 静态：`findClasses / findMethods / findFields / dumpClass / findCallers / findStringUsage / batchFindUsingStrings`
- 运行时：`reflectClass / loadClass / inspectObject / readField / writeField / newInstance / invokeMethod / dynamicProxy / dumpStatics`
- hook：`watchMethod / unwatchMethod / listWatches / traceLog / deoptimize`
- 现场：`dumpStack / dumpActivities / dumpHeap`

**B. 只读数据桥（S2 按需，脚本要哪个接哪个）**
- `ImBridge` / `ImMsgBridge`：读会话、读消息分页
- `DatabaseBridge.queryJson`：加密库只读直查（金矿）
- `AccountBridge` / `ProfileBridge`：读账号、读资料
- `SnapshotSync`：火花天数 / 状态快照

> 原则：**调试组优先，数据桥按需**；不做任何写操作工具（发消息 / 发评论 / 发布）进 MCP，避免误触。

---

## 5. 里程碑

| 阶段 | 内容 | 验收 |
|---|---|---|
| **S0 骨架** | 建 `:mcp-debug` 模块；debug 依赖挂载；起停开关 + token；空 server 跑通 | debug 包能起 server 且客户端能握手；release 包无痕、无 INTERNET |
| **S1 调试工具** | 搬 33 调试工具，先通 `findClasses` + `invokeMethod` | 电脑 MCP 客户端连上，对某个类调一次方法看到返回 |
| **S2 数据桥** | 按 dy.js 需要接 3–6 个只读桥 | 脚本要的每个数据点，都能先在 MCP 里试通 |
| **S3 联调固化** | dy.js 经 MCP 联调一版；成熟后把少数稳定调用固化进脚本 / 模块 | dy.js 开发循环 = 电脑实时试，不再改包装机 |

---

## 6. dy.js 定位（V2）

不再是"改造对接进生产"，**降为调试期脚本**：由 MCP 通道喂实时数据 / 试调用；验证稳定后，只把用到的少数调用固化。生产端（续火花）保持零联网，不依赖 dy.js 的无障碍能力。

---

## 7. 风险与边界

- **版本绑定**：反射 / 接口跟抖音版本走，升级要跟。
- **MCP 安全**：仅 `127.0.0.1` + token，仅 debug 构建，release 整块剥离。
- **封号风控**：调试期也尽量只读；写操作（发消息等）只在测试号手动做，不进工具集。
- **同机共存**：debug 与 release 包名用 `applicationIdSuffix .debug` 区分，避免双注入。
- **零联网**：release 无 INTERNET 权限。
- **许可**：Apache-2.0，第三方归属见 `NOTICE`（已补 doumcp 6 文件改编声明）。

---

## 8. 一句话结论

**把"全能助手"砍成"续火花 + MCP 调试台"：只搬 33 个调试工具 + 按需几个只读桥，S0→S2 就能让脚本开发从"改包装机"变成"电脑里实时试"。全量的业务功能页、发布、养号、补反射，全部不做。**
