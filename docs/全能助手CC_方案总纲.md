# 抖音全能助手 CC · 方案总纲

> **本文档为唯一方案文件**，合并自原《功能方案》与《能力矩阵五轮分析》，已去重。
> 分支 `feature/douyin-allinone-cc` · 基线 douyinspark v3.4.8(34800)
> 证据：doumcp readme（32 release + 33 debug 工具）+ 抽取源码（`ImTools/AccountTools/DatabaseTools/ProfileBridge.kt`）+ 本仓库 `core-spark` + dy.js（5377 行）。

---

## 0. 定位

一个装在手机上的「抖音操盘手」：**续火花保底**，往上叠私信、账号、采集、点赞关注评论、发布、查库出报表，全走进程内反射（不靠无障碍、不联网）；只有「信息流发现新人」必须借 dy.js 的无障碍刷流补。

三源命脉：
- **A 组｜续火花引擎（本仓库已有）**：alarm 675 行调度、msgType=5 火焰表情、模板/Rhino、免 root 拉起 + force-stop 收尸、ConfigProvider（`io.github.tiantong007.douyinspark.config`）、SnapshotSync。
- **B 组｜进程内能力（doumcp 移植）**：32 release 工具 = account/im/video/search/comment/publish/database/system + notice；core = HostRuntime/DexKit/Reflect/FastKV。
- **C 组｜信息流发现（dy.js）**：刷推荐/附近、读作者 uid、评分、UI 点赞、ADB 归因。

形态：**发布做 A（纯 UI App，零联网），开发做 C（debug 包带 MCP 调试台）**。

---

## 0.1 模块化架构（目标：续火花可随时单独提取）

**硬目标：改造后既能出「全能助手」，也能随时单独出一个纯「续火花助手」APK，且不双维护、不漂移。** 做法 = 从第一天按"可分离"切模块 + product flavor 出双包。

### 模块边界
```
新仓库（monorepo）
├─ :core-lite      轻量底座：HostRuntime / Reflect(手写反射) / ModLog / 配置 / 日志
├─ :ui-kit         通用 UI 组件（comp/nav/theme/sheet）—— 两版共用
├─ :features-im    IM 桥：ImBridge / ImMsgBridge / 表情  —— 续火花和全能都要
├─ :features-*     video / comment / publish / search / database  —— 仅全能要
├─ :dexkit         DexKit 定位（重、体积大）—— 仅全能要
├─ :spark          续火花：调度(675行)/RenewRunner/模板/Rhino/msgType=5/快照/看板
└─ :app            壳
    productFlavors {
        spark     // 只依赖 :core-lite + :ui-kit + :features-im + :spark
        allinone  // 再加 :features-* + :dexkit
    }
```

### 依赖方向（单向，禁止反向/循环）
```
spark flavor   : :app → :spark → :features-im → :core-lite
                              └→ :ui-kit
allinone flavor: :app → :spark + :features-* + :dexkit （共享 :core-lite / :ui-kit / :features-im）
```

### 双包产出
| 命令 | 产出 | 组成 | 体积预期 |
|---|---|---|---|
| `assembleSpark` | **续火花助手**（纯） | `:core-lite + :ui-kit + :features-im + :spark` | ~0.8MB 级（不含 DexKit/全能） |
| `assembleAllinone` | **全能助手** | 全部模块 | 数 MB |

### 可提取的命门（必须守死）
1. **`:spark` 只向下依赖 `:core-lite + :features-im + :ui-kit`，绝不 import 任何全能专属模块**（哪怕一处）。
2. `:dexkit` 独立成模块，spark flavor 不引它（保住轻量体积）。
3. 续火花不调用"全能专属"全局单例 / 事件总线 / 注册表。
4. 配置、`ConfigProvider` 契约、模板、UI 页自成一体，不反向依赖全能。
5. 资源/字符串/图标按 flavor 隔离，避免全能被 spark 包带进去。

### 会"抽不出来"的反例（改造时必须避免）
- `:spark` 里 `import` 了 video/comment/publish/search/database 的类；
- 续火花依赖全能专属的全局单例/注册表/事件总线；
- 所有功能揉在一个大模块里，没按 flavor 分；
- 模块之间反向依赖或循环。

### 三种落地路径（按省心程度）
| 方式 | 做法 | 优点 | 代价 |
|---|---|---|---|
| **① 单仓 + productFlavor（推荐）** | 上面这套模块 + `spark`/`allinone` 两 flavor，一仓出两 APK | 无跨仓同步、单一真源、随时可提 | 前期守住模块边界 |
| ② 保留原仓库 + 共享 `:spark` 库 | `:spark` 抽独立 library，原续火花 App 与全能 App 用 `includeBuild` 依赖 | 真·两条独立产品线、零漂移 | 需 composite build 配置 |
| ③ 两仓库各抄一份 | 原仓库=续火花版，新仓库=全能版，各维护 | 起步最快 | **续火花双维护会漂移**，不推荐长期 |

> 补充：原 `douyinspark` 仓库本身即"续火花助手"现成产物——改造在新仓库做、原仓库不动，则续火花版永远在；上面讲的是"同一套改造代码内也能单独出 spark 包"。

### 写进里程碑的守护项
- **P0 就建好这套模块边界与两个 flavor**（而非事后拆）。
- **CI/构建前加一条依赖断言**：`:spark` 的依赖图里不得出现 `:features-video/:features-comment/:features-publish/:features-search/:features-database/:dexkit`；违规即失败。
- **P4 验收**：`assembleSpark` 与 `assembleAllinone` 均能出包，且 spark 包体积/权限（无 INTERNET、无 DexKit）达标。

---

## 第 1 轮 · 盘点（全量原子能力）

图例：S=来源（B=doumcp现成 / A=续火花引擎 / C=dy.js / ※=doumcp无·需自建）；已=本仓库现有。

### 域1 IM / 私信
| 原子能力 | 底层入口 | S | 已 |
|---|---|---|---|
| 会话列表(火花/群/人/关键词) | `ImBridge.getConversationsJson(limit,withSpark,keyword,isGroup)` | B | 部分 |
| 消息分页(全类型/引用) | `ImMsgBridge.getMessagesJson(convId,cursor,limit,msgTypes,sender,keyword)` | B | ✗ |
| 发文本(可引用) | `sendTextJson(convId,text,quoteMessageId,quoteNickname)` | B | 部分 |
| 发本地图片 | `sendImageJson(convId,imagePath)` | B | ✗ |
| 发互动表情(火焰 msgType=5) | `MSG_TYPE_EMOJI=5 / sendEmojiJson` | A | ✅ |
| 撤回/编辑 | `revokeJson` / `editMessageJson` | B | ✗ |
| 表情表态(多值add/unset) | `setMessageReactionJson` | B | ✗ |
| 输入中(可定时停) | `sendTypingStatusJson(convId,typing,durationSec)` | B | ✗ |
| 已读/未读统计 | `markReadJson` / `unreadCountJson()` | B | ✗ |
| 云表情目录 | `ImEmojiBridge.getEmojisJson(keyword,includeHidden)` | B | 部分 |
| 自动续火花 | `alarm/*` `RenewRunner` `ScriptContext` | A | ✅ |

### 域2 账号　域3 视频　域4 搜索
| 原子能力 | 入口 | S |
|---|---|---|
| 账号列表 / 切换 / 任意资料 | `AccountBridge.getUserAccountsJson/switchAccount` `ProfileBridge.getUserProfileJson(uidOrSecUid,full)` | B |
| 作品详情 / 用户作品列表 | `getAwemeDetail` / `getUserAwemes` | B |
| 综合搜索 / 账号搜索 | `search` / `searchUsers` | B |
| 会话快照(火花天数/状态) | `SnapshotSync` | A |

### 域5 评论　域6 发布
| 原子能力 | 入口 | S |
|---|---|---|
| 一级评论/楼中楼/表情包/表情集 | `getComments/getCommentReplies/getCommentStickers/getStickerSets` | B |
| 发表评论(顶评/回复/楼中楼/@/云表情`[名]`/图片) | `postComment` | B |
| 批量删自己评论 | `deleteComment` | B |
| 图文·图集·实况动图(#话题/@/配乐/24h) | `publishNote` | B |
| 普通视频 | `publishVideo` | B |
| 搜配乐musicId | `searchMusic` | B |
| 批量删自己作品 | `deleteAweme` | B |

### 域7 数据库　域8 系统
| 原子能力 | 入口 | S |
|---|---|---|
| 库/表枚举 | `DatabaseBridge.listDatabasesJson/listTablesJson` | B |
| 只读SQL(扁平KV) | `queryJson(database,sql,maxRows)` | B |
| 任意SQL写(**加密库自动解密**·IM库任意账号) | `executeJson(database,sql)` | B |
| 当前时间 / 通知监听 | `getCurrentTime` / `notice` feature | B |
| 后台常驻/开机自启 | `RECEIVE_BOOT_COMPLETED`+alarm | A |

### 域9 逆向调试（仅 debug·33 工具）
静态 `findClasses/findMethods/findFields/dumpClass/findCallers/findStringUsage/batchFindUsingStrings`；运行时 `reflectClass/loadClass/inspectObject/readField/writeField/newInstance/invokeMethod/dynamicProxy/dumpStatics`；hook `watchMethod/unwatchMethod/listWatches/traceLog/deoptimize`；现场 `dumpStack/dumpActivities/dumpHeap`。→ 仅 debug。

### 域10 外部发现层（dy.js）
刷推荐/附近信息流、进主页采画像/作品、按评分 UI 点赞、ADB 归因（profiles/events.jsonl）。→ C。

**第1轮小结**：~34 release + 33 debug + 4 类外部。**本仓库现成仅"续火花"一组**，其余 30+ 靠 doumcp 移植；点赞/收藏/关注/分享**四类 doumcp 没有**，是自建缺口。

---

## 第 2 轮 · 可行性（取用形态 + 证据）

| 域 | 取用形态 | 证据 / 说明 | 量级 |
|---|---|---|---|
| IM 全套 | **直接搬** | `ImTools.kt:38-188` 11 个 `toolCall{ ImMsgBridge.* }`，bridge 纯函数无 MCP 依赖 | ★ |
| 账号/视频/搜索/评论/发布/数据库/系统 | **直接搬** | 同三层架构；发布走宿主上传链路 | ★～★★ |
| 点赞 digg | **补反射** | doumcp 无；DexKit 定位点赞接口→新 bridge；dy.js UI 点赞可兜底 | ★★ |
| 收藏/关注/分享 | **补反射** | 同上，均无现成 | ★★/项 |
| 信息流 feed | **需外部** | 推荐流作者不在任何本地表；只能 dy.js 无障碍，或 Frida 重放 `/aweme/v1/feed/` | ★★/★★★ |
| 发语音 | **结构不可达** | readme：silk 转码复杂，未实现 | — |
| 发布作品 | **可搬但必验** | readme 功能表称已实现、"已知限制"又称未实现——**矛盾，移植前真机各验一次(图文/视频/配乐)** | ★★+验证 |
| 群发/多号 | **直接搬+节流** | sendText/switchAccount 可循环，需限速 | ★★ |
| 逆向调试组 | **直接搬（仅debug）** | 33 工具 + R8 裁，放 `src/mcpDebug` | ★ |

**第2轮小结**：**直接搬约 80%**；补反射 4 项(digg/collect/follow/share)；外部难题仅 feed；结构缺口=发语音；必验=发布作品。

---

## 第 3 轮 · 产品化（能力 → 功能页）

| 产品功能 | 能力组合 | 入口/交互 | 依赖 |
|---|---|---|---|
| 自动续火花(保底) | 域1 调度+模板+火焰+快照 | 定时/看板显示天数 | A |
| 私信运营台 | 域1 会话/读/发/撤回/表态/已读 | 会话列表→聊天详情 | B |
| 一键清理未读 | 域1 unreadCount+markRead | 首页按钮 | B |
| 群发/节日祝福 | 域1 sendText+模板+变量+节流 | 模板→选会话→发送 | A+B |
| 养号流水线 | 域10 刷流+域2 资料+域5 评论+※digg/follow | 任务向导 | C+B+※ |
| 内容采集/画像 | 域10 刷流+域3 作品+归因 | 采集任务→profiles.jsonl→电脑归因 | C |
| 数据看板 | 域7 查库+域1 快照+域3 作品 | 图表:火花/未读/互动/作品 | A+B |
| 内容备份导出 | 域7 库+域3 作品+域1 消息 | 选范围→CSV/JSON | B |
| 定时发布/创作 | 域6 发布+域4 搜音乐 | 素材→配乐→定时 | B(+※) |
| 多号管理 | 域2 切号+各域任务 | 账号页→切号→跑 | B |
| AI 遥控(debug) | 域9+32工具 | Claude/浏览器调 MCP | B(仅debug) |
| 逆向台(debug) | 域9 33工具 | devtools 面板 | B(仅debug) |

**第3轮小结**：11 功能页；7 纯 B 搬、1 靠 A、2 靠 C、2 debug only；养号是唯一三源合体+补反射的重功能。

---

## 第 4 轮 · 风险与成本

| 域 | 风控/封号 | 版本脆弱 | 工程量 | 结论 |
|---|---|---|---|---|
| IM 发文本/图/续火花 | 低 | 中 | 3–4d | 稳，先做 |
| IM 群发/批量 | **高** | 中 | +2d | 节流+上限+随机 |
| 账号切换/多号 | **高** | 中 | +2d | 谨慎，默认关 |
| 视频/搜索读取 | 低 | 中 | 3d | 安全读 |
| 评论(读/发/删) | 中(连发被静默过滤) | 中 | 3d | 限频 |
| 发布(图文/视频) | 中 | **高**(上传凭证/混淆) | 4d+验证 | 先验再上 |
| 数据库读 | 低 | 低 | 2d | 金矿，安全 |
| 数据库写 | 中(后果自负) | 低 | 1d | 默认隐藏+二次确认 |
| digg/collect/follow/share | 中–高 | **高**(定位新接口) | 2d/项 | 逐项验证 |
| feed(dy.js) | 中–高(频次) | 低(UI级) | 已有 | 沿用 |
| feed(Frida协议) | 高 | **极高** | 高 | vNext 才碰 |
| 逆向调试 | — | 低 | 1d | 仅 debug |

**第4轮小结**：热区=批量/多号/养号/发布/协议feed；工程大头=发布(高脆弱)+补反射(高脆弱)；**低风险高价值=数据库读/看板/备份/私信台/续火花**。

---

## 第 5 轮 · 收敛（定稿 + 功能优先级排序）

### 5.1 ★ 功能优先级总排序（1=最先做）

分档：**T0 基座**（非用户功能，前置）→ **T1 v1核心**→ **T2 v1增强**→ **T3 v2互动闭环**→ **T4 vNext**。排序依据：保底价值 × 低风险 × 低依赖 优先。

| 排名 | 功能 | 档 | 版本 | 来源 | 风险 | 排序理由 |
|---|---|---|---|---|---|---|
| T0-① | 模块骨架 + `:core` 移植 + debug 调试台 | T0 | — | 搬 | — | 一切前置，先跑通 1 工具 |
| T0-② | 全部 features bridge 移植（32 工具） | T0 | — | 搬 | 低 | 能力底座 |
| **1** | **自动续火花** | T1 | v1 | A | 低 | 已有、保底价值最高、零移植 |
| 2 | 私信运营台-读(会话/消息) | T1 | v1 | B | 低 | 高频、读安全 |
| 3 | 一键清理未读 | T1 | v1 | B | 低 | 极简、体验即刻 |
| 4 | 数据看板(火花/未读/互动) | T1 | v1 | A+B | 低 | 只读、价值直观 |
| 5 | 内容备份导出 | T1 | v1 | B | 低 | 只读、实用 |
| 6 | 账号读取/资料 | T1 | v1 | B | 低 | 只读 |
| 7 | 视频/用户作品读取 | T1 | v1 | B | 低 | 只读 |
| 8 | 搜索(作品/用户) | T1 | v1 | B | 低 | 只读 |
| 9 | 评论读取(楼中楼/表情包) | T1 | v1 | B | 低 | 只读 |
| 10 | 数据库读取(加密库解密) | T1 | v1 | B | 低 | 只读、金矿 |
| 11 | 私信发送(文本/图/表情) | T1 | v1 | B | 低–中 | 写操作，紧跟读之后 |
| 12 | 评论发表/删除 | T2 | v1 | B | 中 | 限频 |
| 13 | dy.js 信息流发现对接 | T2 | v1 | C | 中 | 补"发现新人"这一外部缺口 |
| 14 | 群发/节日祝福(节流) | T2 | v2 | A+B | 高 | 需节流，风险升 |
| 15 | 发布(图文/视频/音乐) | T3 | v2 | B | 中/高脆弱 | 先真机验证再上 |
| 16 | 点赞 digg | T3 | v2 | ※ | 中 | 补反射，养号必需 |
| 17 | 收藏/关注/分享 | T3 | v2 | ※ | 中–高 | 补反射 |
| 18 | 多号管理 | T3 | v2 | B | 高 | 切换风控，默认关 |
| 19 | 数据库写(execute) | T3 | v2 | B | 中 | 默认隐藏+二次确认 |
| 20 | 定时发布/定时互动 | T3 | v2 | B+※ | 中 | 编排层 |
| 21 | feed 进模块(Frida协议) | T4 | vNext | 外部 | 高/极高脆弱 | 高维护，缓 |

### 5.2 版本切分
- **v1（可发布·零联网）** = 排名 1–13：IM基础+续火花+账号读+视频/搜索/评论读+数据库读+系统 + dy.js 发现对接 + 看板/备份 → **覆盖 8 成日常**。
- **v2（互动闭环）** = 排名 14–20：发布 + digg/collect/follow/share + 群发 + 多号 + 数据库写 + 定时 → **养号/运营可全自动**。
- **vNext** = 排名 21：Frida/协议 feed 进模块，dy.js 退休。

### 5.3 结构性缺口（做不到/需绕）
1. 发语音——silk 转码复杂，doumcp 未实现 → 不做。
2. 推荐流作者——不在任何本地表、模块无 feed 接口 → 必须 dy.js 或 feed 协议。
3. digg/collect/follow/share——doumcp 没有，需自建反射（非"搬"）。
4. 发布作品真伪——readme 自相矛盾，移植前真机各验一次。
5. UI点赞 vs 接口点赞——dy.js 现 UI 点，切接口需新 bridge。

### 5.4 红线（能做但不默认开）
- 批量点赞/关注/评论/群发/多号：节流+上限+随机，默认关闭，封号风险自负。
- 数据库 execute：默认隐藏、二次确认。
- Frida 协议 feed：vNext，版本死绑，不进主线。

---

## 6. 里程碑（承接优先级）

| 阶段 | 内容 | 对应排名 | 验收 |
|---|---|---|---|
| P0 | 骨架 `:core/:features-*/:spark/:app` + 跑通 1 工具 | T0 | 能编能装能调 |
| P1 | 全 features 搬 + debug MCP 调通 32 工具 + 新增 digg | T0 + 16 | debug 全通 |
| P2 | 搬续火花引擎 + 只读功能页 | 1–10 | 续火花+看板可跑 |
| P3 | 私信发送 + 评论 + dy.js 对接（修 WAKE action bug） | 11–13 | 刷流→取数→发送 |
| P4 | 发布验证 + 补反射 + 群发/多号 + 裁 MCP 出 A/C 双包 | 14–20 | 发布包零联网可用 |

## 7. 风险与边界总表
- **版本绑定**：DexKit/provider 跟抖音版本走，升级要跟。
- **封号风控**：批量/多号/群发/协议 feed 高危，必须节流。
- **同机共存**：新版与轻量续火花版都 hook 抖音→双注入，二选一或改包名。
- **零联网**：仅 debug MCP 用 INTERNET，release 裁掉。
- **许可**：doumcp Apache-2.0，移植保留 NOTICE。
- **免 root**：preload provider 拉起 → 失败回退 monkey → force-stop 收尸（已有）。

## 8. 一句话结论
**排名 1–13（P0 基座 + v1 只读与基础写）就能做成覆盖 8 成的全能助手；14–20 补互动闭环；21 留 vNext。真难点只有三处——feed 发现、四个补反射接口、发布验证，其余抄改。**
