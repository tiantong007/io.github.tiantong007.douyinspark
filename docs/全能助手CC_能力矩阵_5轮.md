# 抖音全能助手 CC · 能力矩阵五轮分析

> 分支 `feature/douyin-allinone-cc`　基线 douyinspark v3.4.8(34800)
> 方法：五轮递进——① 盘点 → ② 可行性 → ③ 产品化 → ④ 风险成本 → ⑤ 收敛。
> 证据来源：doumcp readme（`doumcp_readme_decoded.md`，32 release 工具 + 33 debug 工具）+ 抽取源码（`ImTools.kt/AccountTools.kt/DatabaseTools.kt/ProfileBridge.kt`）+ 本仓库 `core-spark` 源码 + dy.js（5377 行）。

---

## 第 1 轮 · 盘点（Inventory：原子能力穷举）

目的：先把"能调用的原子动作"按域穷举干净，标清来源与是否本仓库已有。**S=来源**(B=doumcp现成/A=续火花引擎/C=dy.js/※=doumcp无·需自建)；**已=本仓库现有**。

### 域1 IM / 私信
| 原子能力 | 底层入口 | S | 已 |
|---|---|---|---|
| 会话列表(含火花/群/人/关键词) | `ImBridge.getConversationsJson(limit,withSpark,keyword,isGroup)` | B | 部分 |
| 消息分页(全类型解析/引用) | `ImMsgBridge.getMessagesJson(conversationId,cursor,limit,msgTypes,sender,keyword)` | B | ✗ |
| 发文本(可引用) | `sendTextJson(conversationId,text,quoteMessageId,quoteNickname)` | B | 部分 |
| 发本地图片(同步返回msgId) | `sendImageJson(conversationId,imagePath)` | B | ✗ |
| 发互动表情(火焰 msgType=5) | `ImMsgBridge MSG_TYPE_EMOJI=5 / sendEmojiJson` | A | ✅ |
| 撤回/编辑 | `revokeJson` / `editMessageJson` | B | ✗ |
| 表情表态(多值add/unset) | `setMessageReactionJson(...)` | B | ✗ |
| 输入中状态(可定时停) | `sendTypingStatusJson(conversationId,typing,durationSec)` | B | ✗ |
| 已读/未读统计 | `markReadJson` / `unreadCountJson()` | B | ✗ |
| 云表情目录 | `ImEmojiBridge.getEmojisJson(keyword,includeHidden)` | B | 部分 |
| 自动续火花(调度+模板+Rhino) | `alarm/*` `RenewRunner` `ScriptContext` | A | ✅ |

### 域2 账号
| 原子能力 | 底层入口 | S | 已 |
|---|---|---|---|
| 账号列表 | `AccountBridge.getUserAccountsJson()` | B | ✗ |
| 切换账号 | `AccountBridge.switchAccount` | B | ✗ |
| 任意用户完整资料 | `ProfileBridge.getUserProfileJson(uidOrSecUid,full)` | B | ✗ |

### 域3 视频 / 内容读取
| 原子能力 | 底层入口 | S | 已 |
|---|---|---|---|
| 作品详情(视频/图文) | `getAwemeDetail` | B | ✗ |
| 用户作品列表(分页) | `getUserAwemes` | B | ✗ |
| 会话快照(火花天数/状态) | `SnapshotSync` → Snapshot | A | ✅ |

### 域4 搜索
| 原子能力 | 底层入口 | S | 已 |
|---|---|---|---|
| 综合搜索(聚合/type过滤/分页) | `search` | B | ✗ |
| 账号搜索 | `searchUsers` | B | ✗ |

### 域5 评论
| 原子能力 | 底层入口 | S | 已 |
|---|---|---|---|
| 一级评论/楼中楼(表情/图/@) | `getComments` / `getCommentReplies` | B | ✗ |
| 评论表情包推荐 | `getCommentStickers` | B | ✗ |
| 我添加的表情集 | `getStickerSets` | B | ✗ |
| 发表评论(顶评/回复/楼中楼/@/云表情`[表情名]`/图片) | `postComment` | B | ✗ |
| 批量删自己评论 | `deleteComment` | B | ✗ |

### 域6 发布
| 原子能力 | 底层入口 | S | 已 |
|---|---|---|---|
| 发图文/图集/实况动图(本地直传,#话题/@,配乐,24h动态) | `publishNote` | B | ✗ |
| 发普通视频 | `publishVideo` | B | ✗ |
| 搜配乐拿musicId | `searchMusic` | B | ✗ |
| 批量删自己作品 | `deleteAweme` | B | ✗ |

### 域7 本地数据库
| 原子能力 | 底层入口 | S | 已 |
|---|---|---|---|
| 库/表枚举 | `DatabaseBridge.listDatabasesJson/listTablesJson` | B | ✗ |
| 只读SQL(扁平KV) | `queryJson(database,sql,maxRows)` | B | ✗ |
| 任意SQL写(**加密库自动解密**,IM库任意账号) | `executeJson(database,sql)` | B | ✗ |

### 域8 系统 / 通知 / 时间
| 原子能力 | 底层入口 | S | 已 |
|---|---|---|---|
| 当前时间(iso/ms/自定义) | `getCurrentTime` | B | ✗ |
| 通知监听 | doumcp `notice` feature | B | ✗ |
| 后台常驻/开机自启 | `RECEIVE_BOOT_COMPLETED` + alarm | A | ✅ |
| 连通性检查 | `ping` | B | — |

### 域9 逆向调试（仅 debug 包，33 工具）
静态定位 `findClasses/findMethods/findFields/dumpClass/dumpMethod/findCallers/findStringUsage/batchFindUsingStrings/dexKitInfo`；运行时 `reflectClass/loadClass/inspectObject/readField/writeField/newInstance/invokeMethod/dynamicProxy/dumpStatics/listEnumConstants`；动态 hook `watchMethod/unwatchMethod/listWatches/traceLog/deoptimize`；现场 `dumpStack/dumpActivities/dumpHeap`。→ S=B，仅 debug。

### 域10 外部"发现层"（非 doumcp，独立轴）
| 原子能力 | 来源 | 已 |
|---|---|---|
| 推荐/附近信息流刷流 | dy.js（无障碍，5377 行） | ✅(独立仓) |
| 进主页采集作者画像/作品 | dy.js | ✅ |
| 按评分执行点赞(UI点击) | dy.js | ✅ |
| ADB 归因分析(profiles/events.jsonl) | dy.js+电脑 | ✅ |

**第1轮小结**：原子能力 ~34 个 release + 33 个 debug + 4 类外部。**本仓库现成只有续火花一组**（IM发火焰/会话快照/调度），其余 30+ 全部来自 doumcp 待移植；"发现层"在 dy.js。点赞/收藏/关注/分享**四类原子动作 doumcp 没有**，是自建缺口。

---

## 第 2 轮 · 可行性（Feasibility：每种能力的"取用形态"）

目的：把"想要"分成 能直接搬 / 要挖(补反射) / 要绕(逆向) / 要外部 / 结构不可达，附证据。

| 域 | 取用形态 | 证据 / 说明 | 工作量级 |
|---|---|---|---|
| IM 全套 | **直接搬**（bridge 现成） | `ImTools.kt:38-188` 11 个 `toolCall{ ImMsgBridge.* }`，bridge 纯函数无 MCP 依赖 | ★ 抄改 |
| 账号 | **直接搬** | `AccountTools.kt:21/49` → `AccountBridge/ProfileBridge` | ★ |
| 视频/搜索/评论/发布/数据库 | **直接搬** | readme 功能表 + 同三层架构；发布走宿主上传链路 | ★～★★ |
| 点赞 digg | **要挖（补反射）** | doumcp 无；需 DexKit 定位点赞接口→新 `DiggBridge`；dy.js 现用 UI 点击可兜底 | ★★ |
| 收藏 collect | **要挖** | 同上，无现成 | ★★ |
| 关注 follow | **要挖** | 同上，无现成 | ★★ |
| 分享 share | **要挖** | 同上，无现成 | ★★ |
| 信息流 feed | **要外部** | doumcp 无 feed 接口；推荐流作者不在本地任何表→只能 dy.js 无障碍刷，或 Frida 协议重放 `/aweme/v1/feed/` | ★★/★★★ |
| 发语音 | **结构暂不可达** | readme：silk 转码链路复杂，未实现 | — |
| 发布作品 | **可搬但需验证** | readme 功能表称已实现(publishNote/Video)，但"已知限制"又写"发布作品暂未实现"——**两处矛盾，移植前必须真机验证一次** | ★★ + 验证 |
| 群发/批量私信 | **直接搬+节流** | sendTextMessage 可循环；需限速防风控 | ★★ |
| 多号轮询 | **直接搬+风控** | switchAccount 可循环；切换有风控 | ★★ |
| 逆向调试组 | **直接搬（仅debug）** | readme 33 工具 + R8 裁；放 `src/mcpDebug` | ★ |

**第2轮小结**：**P1 = 直接搬的约占 80%**（IM/账号/视频/搜索/评论/发布/数据库/系统）；**P2 = 4 个补反射动作**(digg/collect/follow/share)+群发/多号；**P3 = 唯一的外部难题是 feed 发现**；**结构缺口**=发语音；**必验项**=发布作品真假。

---

## 第 3 轮 · 产品化（Product mapping：能力→用户功能页）

目的：把原子能力编排成"用户能点的功能"。一行 = 一个功能页 / 一类任务。

| 产品功能 | 能力组合（域） | 入口 / 交互 | 依赖 |
|---|---|---|---|
| **自动续火花**(保底) | 域1 调度+模板+火焰+快照 | 定时/看板显示火花天数 | A 已有 |
| **私信运营台** | 域1 会话/读/发/撤回/表态/已读 | 会话列表→聊天详情页 | B 搬 |
| **一键清理未读** | 域1 unreadCount+markRead | 首页按钮 | B |
| **群发/节日祝福** | 域1 sendText+模板+变量+节流 | 模板编辑→选会话→发送 | A+B |
| **养号流水线** | 域10 刷流+域2 资料+域4 搜索+域5 评论+※digg/follow | 任务向导：设目标→自动跑 | C+B+※ |
| **内容采集/画像** | 域10 刷流+域3 作品+归因 | 采集任务→profiles.jsonl→电脑归因 | C |
| **数据看板** | 域7 查库+域1 快照+域3 作品 | 图表：火花榜/未读/互动/作品 | A+B |
| **内容备份导出** | 域7 库+域3 作品+域1 消息 | 选范围→导出 CSV/JSON | B |
| **定时发布/创作** | 域6 发布+域4 搜音乐 | 素材→配乐→定时 | B(+※定时) |
| **多号管理** | 域2 切号+各域任务 | 账号页→切号→跑任务 | B |
| **AI 遥控(debug)** | 域9 + 全部 32 工具 | Claude/浏览器调 MCP | B(仅debug) |
| **逆向工作台(debug)** | 域9 33 工具 | devtools 面板 | B(仅debug) |

**第3轮小结**：11 个产品功能页。**7 个纯 B 搬**（私信台/清未读/备份/发布/多号/看板/群发）；**1 个靠 A**（续火花）；**2 个靠 C**（养号/采集）；**2 个 debug only**（AI 遥控/逆向台）。养号是唯一需要"三源合体+补反射"的重功能。

---

## 第 4 轮 · 风险与成本（Risk / Cost matrix）

目的：每域打三标——**风控等级**(低/中/高)、**版本脆弱度**(DexKit 定位随抖音版本失效风险)、**工程量**(人日·单人)。

| 域 | 风控/封号 | 版本脆弱 | 工程量 | 结论 |
|---|---|---|---|---|
| IM 发文本/图/续火花 | 低 | 中 | 3–4d | 稳，先做 |
| IM 群发/批量 | **高** | 中 | +2d | 必须节流+上限+随机 |
| 账号切换/多号 | **高** | 中 | +2d | 谨慎，默认关 |
| 视频/搜索读取 | 低 | 中 | 3d | 安全读取 |
| 评论(读/发/删) | **中**(连发被静默过滤) | 中 | 3d | 限频 |
| 发布(图文/视频) | 中 | **高**(上传凭证/混淆字段) | 4d+验证 | 先验证再上 |
| 数据库读 | 低 | 低 | 2d | 金矿，安全 |
| 数据库写(execute) | **中**(后果自负) | 低 | 1d | 高级功能默认隐藏 |
| 点赞/收藏/关注/分享(补反射) | **中–高** | **高**(需定位新接口) | 2d/项 | 逐项验证 |
| feed 发现(dy.js) | **中–高**(刷流频次) | 低(UI级) | 已有 | 沿用 |
| feed 发现(Frida协议) | **高** | **极高**(跟版本死绑) | 高 | v2 才碰 |
| 逆向调试 | — | 低 | 1d | 仅 debug |

**第4轮小结**：风险热区在**批量/多号/养号/发布/feed逆向**；工程大头在 `发布`(高脆弱)、`补反射四项`(高脆弱)。**低风险高价值先做**：数据看板/备份/私信台/续火花。**高风险后置或默认关**：群发/多号/养号/协议 feed。

---

## 第 5 轮 · 收敛（Convergence：最终能力矩阵 + 范围切分）

### 5.1 最终能力矩阵（一表定稿）
图例：取用 = 搬/补反射/外部/不可达；优先级 = P1(直接搬)/P2(补反射)/P3(外部)/—(不做)。

| 能力域 | 代表功能 | 取用 | 风控 | 优先级 | 版本 |
|---|---|---|---|---|---|
| IM 基础 | 会话/读/发文本图/撤回/已读/未读 | 搬 | 低 | **P1** | v1 |
| IM 续火花 | 定时+模板+火焰 | 搬(A) | 低 | **P1** | v1(已有) |
| IM 群发 | 模板群发/祝福 | 搬+节流 | 高 | P2 | v2 |
| 账号 | 列表/切换/资料 | 搬 | 高(切换) | P1(读)/P2(切) | v1/v2 |
| 视频/搜索 | 详情/作品/搜索 | 搬 | 低 | **P1** | v1 |
| 评论 | 读/发/删/表情包 | 搬 | 中 | P1 | v1 |
| 发布 | 图文/视频/音乐/删 | 搬+验证 | 中/高脆弱 | P2 | v2 |
| 数据库 | 查/执行/解密 | 搬 | 低/中 | **P1**(读)/P2(写) | v1 |
| 系统/通知 | 时间/未读/通知 | 搬 | 低 | **P1** | v1 |
| 点赞 digg | 点赞 | **补反射** | 中 | P2 | v2 |
| 收藏/关注/分享 | collect/follow/share | **补反射** | 中–高 | P2 | v2 |
| feed 发现 | 推荐/附近刷流 | **外部(dy.js)** | 中 | P3 | v1(用dy.js) |
| feed 进模块 | Frida协议 | **外部** | 高 | — | vNext |
| 发语音 | — | **不可达** | — | — | — |
| AI 遥控/逆向 | debug MCP + 33工具 | 搬(仅debug) | — | 开发态 | 全程 |

### 5.2 范围切分
- **v1（可发布·形态A·零联网）**：P1 全部 = IM基础+续火花+账号读+视频/搜索+评论+数据库读+系统 + dy.js 发现层对接 + 数据看板/备份。→ **覆盖 8 成日常**。
- **v2（互动闭环）**：P2 = 发布 + digg/collect/follow/share 补反射 + 群发 + 多号 + 数据库写。→ **养号/运营可全自动**。
- **vNext（单 App 全进程内）**：Frida/协议 feed 进模块，dy.js 退休。→ 高投入高维护，缓。

### 5.3 结构性缺口清单（明确"做不到/需绕"）
1. **发语音**：silk 转码复杂，doumcp 未实现 → 不做。
2. **推荐流作者**：不在任何本地表，模块无 feed 接口 → 必须 dy.js 无障碍或 feed 协议。
3. **doumcp 缺 digg/collect/follow/share**：需自建反射（不是"搬"）。
4. **发布作品真伪**：readme 自相矛盾，移植前真机各验一次（图文+视频+配乐）。
5. **UI 点赞 vs 接口点赞**：dy.js 现靠 UI 点击，若切接口点赞需新 bridge。

### 5.4 红线（能做但不建议默认开）
- 批量点赞/关注/评论/群发/多号：**节流+上限+随机化**，默认关闭，用户自负封号风险。
- 数据库 execute：默认隐藏，二次确认。
- Frida 协议 feed：vNext，跟抖音版本死绑，不进主线。

### 5.5 一句话结论
**5 轮收敛后：v1 靠"搬 P1"就能做成覆盖 8 成的全能助手（IM/账号读/搜索/评论/数据库/系统/续火花 + dy.js 发现），v2 才补"互动闭环"（发布 + 四个补反射动作 + 群发多号），feed 进模块留给 vNext。真正难的只有三处——feed 发现、四个补反射接口、发布验证；其余都是抄改。**

---

*本文件为分支 `feature/douyin-allinone-cc` 的能力矩阵定稿，可据此拆 v1/v2 issue。*
