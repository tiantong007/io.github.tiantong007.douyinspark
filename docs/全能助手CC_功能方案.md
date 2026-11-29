# 抖音全能助手 CC · 功能方案分析（能做什么）

> 分支：`feature/douyin-allinone-cc`　基线：douyinspark v3.4.8（34800）
> 目标：在现有「续火花」之外，把 doumcp 的 32 个进程内能力 + dy.js 的信息流发现层，合成为一个「全能助手」。
> 形态：**发布做 A（纯 UI App，零联网），开发做 C（debug 包带 MCP 调试台）**。

---

## 0. 一句话定位

**一个装在手机上的「抖音操盘手」**：定时自动续火花是保底功能；往上叠加读/发私信、账号切换、内容采集、点赞关注评论、发布作品、查库出报表，全部走进程内反射，不依赖无障碍、不联网。信息流「发现人」这一件只能用 dy.js 的无障碍刷流补。

三条能力来源：
- **A 组｜续火花引擎（本仓库已有）**：调度（675 行 alarm）、msgType=5 火焰表情、模板/Rhino 脚本、富 UI、免 root 拉起 + force-stop 收尸。
- **B 组｜进程内能力（doumcp 移植）**：32 工具 = account / im / video / search / comment / publish / database / system + notice；core 提供 HostRuntime / DexKit / Reflect / FastKV。
- **C 组｜信息流发现（dy.js 移植）**：刷推荐/附近信息流、读作者 uid、按评分点赞、ADB 归因，是目前唯一能覆盖「推荐流新人」的手段。

---

## 1. 能力矩阵（能做什么功能）

图例：**来源** A=续火花引擎 / B=doumcp 现成 / C=dy.js / ※=需新增反射；**难度** ★=直接搬 ★★=小改 ★★★=要逆向/风控。

### 域 A｜私信 / IM 运营
| 功能 | 来源 | 难度 | 说明 |
|---|---|---|---|
| 会话列表 `getConversations` | B | ★ | 含火花状态、群/人、关键词、limit |
| 读消息 `getMessages` | B | ★ | 分页、引用、@ |
| 发文本 `sendTextMessage` | B | ★ | 可带 `quoteMessageId/quoteNickname` 引用 |
| 发图片 `sendImageMessage` | B | ★ | |
| 发互动表情（火焰 msgType=5）`sendEmojiJson` | A+B | ★ | 续火花的命脉，已实现 |
| 撤回 / 编辑 / 表情回应 | B | ★ | `revokeMessage / editMessage / setMessageReaction` |
| 正在输入 / 已读 | B | ★ | `sendTypingStatus / markConversationRead` |
| 未读数 `getUnreadCount` | B | ★ | 可做「一键清理未读」 |
| 表情包 `getEmojis / getStickerSets` | B | ★ | |
| **自动续火花**（定时+模板+Rhino） | A | ★ | 已有完整引擎，保底功能 |
| 群发 / 节日祝福（模板+变量） | A+B | ★★ | 需节流防风控 |

### 域 B｜账号 / 多号
| 功能 | 来源 | 难度 |
|---|---|---|
| 账号列表 `getUserAccounts` | B | ★ |
| 切换账号 `switchAccount` | B | ★ |
| 账号资料 `getUserProfile(uid, full)` | B | ★ |
| 多号轮询（自动切号跑任务） | B | ★★ 切换有风控 |

### 域 C｜内容发现 / 采集（「眼睛」）
| 功能 | 来源 | 难度 | 说明 |
|---|---|---|---|
| 视频详情 `getAwemeDetail` | B | ★ | |
| 用户作品列表 `getUserAwemes` | B | ★ | 翻页 |
| 搜索作品 `search` / 搜索用户 `searchUsers` | B | ★ | |
| **信息流（推荐/附近）刷流** | C | ★★ | doumcp 无 feed 接口；只能靠 dy.js 无障碍刷（保留其 5377 行最值钱经验） |
| 作者画像采集 | C | ★ | dy.js 现有：进主页读昵称/uid/作品 |
| 主页批量翻页采集 | C | ★★ | 无障碍须滑屏补丁（dy.js:1124） |

### 域 D｜互动 / 养号
| 功能 | 来源 | 难度 | 说明 |
|---|---|---|---|
| 评论 `postComment` / 删评 `deleteComment` | B | ★ | |
| 评论读取/回复/评论表情 `getComments/getCommentReplies/getCommentStickers` | B | ★ | |
| **点赞 `digg`** | ※ | ★★ | doumcp 原本没有，需新增反射 |
| 收藏 `collect` | ※ | ★★ | 需补反射 |
| 关注 / 取关 `follow` | ※ | ★★ | 需补反射 |
| 分享 `share` | ※ | ★★ | 需补反射 |
| 沉浸式养号任务（刷流→点赞→关注→评论组合） | A+C+D | ★★★ | 组合能力，风控最重 |

### 域 E｜发布 / 创作
| 功能 | 来源 | 难度 |
|---|---|---|
| 图文 `publishNote` / 视频 `publishVideo` | B | ★ |
| 搜索音乐 `searchMusic` | B | ★ |
| 删除作品 `deleteAweme` | B | ★ |
| 定时发布 | ※ | ★★ |

### 域 F｜数据 / 分析（金矿）
| 功能 | 来源 | 难度 | 说明 |
|---|---|---|---|
| 列表 `listDatabases/listTables` | B | ★ | |
| 查询 `queryDatabase` / 执行 `executeDatabaseStatement` | B | ★ | 加密库自动解密，可直取本地表 |
| 会话快照 `SnapshotSync` | A | ★ | 火花天数/状态/群 |
| 数据看板：火花榜 / 未读分布 / 互动统计 | A+B+F | ★★ | 基于快照 + 查库 |
| 归因分析 | C | ★★ | dy.js 产物 profiles.jsonl/events.jsonl + ADB pull 电脑分析 |
| 导出 CSV / JSON / 备份 | B+F | ★★ | 作品、收藏、聊天记录备份 |

### 域 G｜通知 / 系统 / 调度
| 功能 | 来源 | 难度 |
|---|---|---|
| 通知监听 notice 域 | B | ★ |
| 未读数 / 当前时间 `getUnreadCount/getCurrentTime` | B | ★ |
| 后台常驻 / 开机自启 | A | ★ 已有 `RECEIVE_BOOT_COMPLETED` |
| 定时任务调度（闹钟/免 root 拉起/收尸） | A | ★ 已有 |

### 域 H｜AI 遥控 & 逆向调试（仅 debug 包）
| 功能 | 来源 | 难度 | 说明 |
|---|---|---|---|
| Claude 遥控 32 工具（Ktor MCP） | B | ★ | 仅 `mcpDebug`，release 裁掉 |
| 33 个逆向工具（搜类/看字段/挂 hook/定位方法） | B | ★ | 仅 debug、R8 裁 |

---

## 2. 组装成「用户能感知的产品功能」

能力是零件，产品是组装。基于上面矩阵，能直接做成下面这些看得见的功能页：

1. **自动续火花**（保底）：定时拉起 → 按模板/变量发文本或火焰表情 → 收尸。已有。
2. **私信运营**：会话列表、一键已读、未读清理、群发祝福（模板+变量+节流）。
3. **养号流水线**：dy.js 刷推荐/附近 → 采集画像 → 评分 → 自动点赞/关注/评论（进程内执行，比 UI 点快）。
4. **数据看板**：我的会话火花天数榜、未读分布、互动统计、作品数据。
5. **内容备份/导出**：我的作品、收藏、指定会话聊天记录导出。
6. **定时发布/定时互动**：定时发作品、定时点赞互动。
7. **AI 助手遥控**（debug）：Claude 直接下指令跑任意工具，做自动化脚本调试。

---

## 3. 可行性分级与优先级

| 级别 | 内容 | 覆盖度 | 工作量 |
|---|---|---|---|
| **P1 直接搬（bridge 现成）** | IM 全套、账号、搜索、评论、发布、数据库、系统/通知 | ~80% 功能 | 抄改为主 |
| **P2 补反射（小）** | `digg/collect/follow/share`、定时发布、群发节流 | +互动闭环 | 每项 1–2 天 |
| **P3 需外部（C 组）** | 信息流刷流发现（dy.js 无障碍，或 Frida/协议重放） | 补「发现新人」 | 中–高 |
| **红线 / 不做** | 推荐流作者必须 UI 或 feed；重度绕风控批量操作 | — | 封号风险自担 |

**结论：P1 就能把「全能助手」做成可用产品（8 成功能一步到位）；P2 补齐互动；P3 是最难的「发现」环节，v1 用 dy.js 顶着最划算。**

---

## 4. 风险与边界

- **版本绑定**：DexKit/provider 跟抖音版本走，升级要跟。
- **封号风控**：批量点赞/关注/群发/多号是高风险动作，必须节流 + 随机化 + 上限；这是功能能做、但要不要做的产品决策。
- **同机共存**：新 App 与轻量续火花版都 hook 抖音，同装会双注入 → 二选一或改包名互斥。
- **零联网卖点**：只有 debug MCP 需要 INTERNET，release 裁掉，保住「不上报任何数据」。
- **许可**：doumcp 为 Apache-2.0，移植需保留 NOTICE/来源标注。
- **免 root**：拉起靠 `acquireUnstableContentProviderClient`，失败回退 `RootShell.monkey`，收尸 `force-stop`，已有。

---

## 5. 里程碑（承接此前 P0–P5）

| 阶段 | 内容 | 验收 |
|---|---|---|
| P0 | 建模块骨架 `:core/:features-*/:spark/:app`，跑通 1 个工具 | 能编能装能调 |
| P1 | 搬全部 features + debug MCP 调通 32 工具 + 新增 digg | debug 全工具通 |
| P2 | 搬续火花引擎（调度/msgType5/模板/Rhino/快照） | 定时续火花可跑 |
| P3 | 扩 ConfigProvider 对接 dy.js，修 action bug，dy.js 瘦身为发现层 | 刷流→取数→决策→点赞一条龙 |
| P4 | release 裁 MCP/devtools/INTERNET，出 A/C 双包 | 发布包零联网可用 |

---

*本文件为分支筹备阶段的方案底稿，后续可在其上拆 issue 落地。*
