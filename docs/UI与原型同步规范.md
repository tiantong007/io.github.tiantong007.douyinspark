# UI 与原型同步规范

原生 App 的界面和 `docs/ui/index.html`（原版）/ `docs/ui/index-b.html`（MCP 版）是**同一套设计的两份实现**，必须同步。

## 一、唯一数据源（改这里，别处跟着变）

| 元素 | 唯一定义处 | 谁跟随 |
|---|---|---|
| 颜色 / 圆角 / 字号 | `android/core-spark/src/main/java/com/tiantong/spark/app/ui/v2/theme/Tokens.kt` | `docs/ui/index.html` 顶部 CSS 变量 `:root` |
| 火花状态与徽章文案 | `docs/ui/状态徽章规则.md` | 原生 `HomeScreen.statusTag()` + 原型 `row()/statusTag` |
| 工具清单（81 个） | `android/app/src/main/assets/tools_catalog.json`（由 `tools/gen_tools_catalog.py` 从源码生成） | 原生 `ToolsScreen` + 原型 B 的 `index-b.html` 工具台页（手工维护，`TOOLS` 需同步） |
| 版本号 | `android/app/build.gradle.kts` | README / manual.md / index.html / index-b.html 的版本行 |

## 二、Tokens ↔ CSS 对应表

改原生 Tokens 时，同步改 `index.html` 的 `:root`：

| Kotlin | CSS 变量 | 值 |
|---|---|---|
| `Tokens.BG` | `--bg` | #F4F5F7 |
| `Tokens.SURFACE` | `--surface` | #FFFFFF |
| `Tokens.INK` | `--ink` | #14161C |
| `Tokens.INK_DIM` | `--dim` | #8A8F9A |
| `Tokens.LINE` | `--line` | #E6E8EC |
| `Tokens.ACCENT` | `--accent` | #FE2C55 |
| `Tokens.ACCENT_SOFT` | `--accent-soft` | rgba(254,44,85,.10) |
| `Tokens.OK` | `--ok` | #12B886 |
| `Tokens.WARN` | `--warn` | #F59E0B |
| `Tokens.DANGER` | `--danger` | #E5484D |
| `Tokens.INFO` | `--info` | #3B82F6 |
| `Tokens.MUTED` | `--muted` | #A0A5B0 |

> 行高 66dp、头像 42dp、名字 14.5sp、徽章 10.5sp/圆角 6 / 内边距 7×2 —— 两边同值。

## 三、页面结构必须一致

| 页面 | 原版 A | MCP 版 B | 原生 |
|---|---|---|---|
| 状态看板 | ✅ | ✅ | `HomeScreen` |
| 模板 | ✅ | ✅ | `TemplatesScreen` |
| 续火花设置 | ✅ | ✅ | `SettingsScreen` |
| 媒体明细 | ❌ | ✅ | `MediaScreen`（仅 B 显示） |
| 关系变化 | ❌ | ✅ | `RelationScreen`（仅 B 显示） |
| 工具台 | ❌ | ✅ | `ToolsScreen`（仅 B 显示） |
| 调试 | ❌ | ✅ | `DebugScreen`（仅 B 显示） |
| 使用文档 | ✅ | ✅ | `DocsScreen` |

> 侧边栏顺序统一为：状态看板 → 模板 → 续火花设置 → 媒体明细 → 关系变化 → 工具台 → 调试（A 版只有前三项 + 使用文档）。
>
> **B 版专属页**（媒体明细 / 关系变化 / 工具台 / 调试）：只出现在 `index-b.html`，`index.html`（原版 A）里**不得出现**。B 版页面（媒体明细、关系变化、工具台、调试等）现由 `docs/ui/index-b.html` 单独维护，**不要用 `tools/make-self-ui.py` 全量重生成 index-b.html**（会用旧模板覆盖这些页面）；`make-self-ui.py` 只作历史参考，菜单项已同步。判断依据：该页依赖 MCP 工具/宿主取数（普通用户没有）→ 归 B；只是展示静态信息 → 才进 A。

原生侧开关：`Page.toolsVisible` = manifest `spark.bridge`（full=true / lite=false），在 `SparkActivity.onCreate` 设置，`Page.main` 据此过滤（工具台 / 调试 / 媒体明细 / 关系变化仅 B 显示）。

## 四、每次改 UI 的规定动作

1. 改原生 Kotlin（`HomeScreen` / `SettingsScreen` / `ToolsScreen` / `MediaScreen` / `RelationScreen` …）。
2. 同步改 `docs/ui/index.html`（A 版，保持单文件、不联网、数据示例）与 `docs/ui/index-b.html`（B 版，直接改，不要重跑 `make-self-ui.py` 全量覆盖）。
3. 改了工具清单才跑 `python tools/gen_tools_catalog.py`；改了 README / 使用文档后跑 `python tools/sync_manual.py` 同步 App 内 `manual.md` 和两个原型的 `manualMd`。
4. 截图对照：用 `tools/` 下的预览脚本或 Chrome headless 各截一张，确认原生与原型一致。
5. `python tools/check_consistency.py` 与 `python tools/verify.py --stage precommit` 必须 PASS。

## 五、禁止事项

- ❌ 用 `make-self-ui.py` 全量重生成 `docs/ui/index-b.html`（会覆盖 B 版新页面）；B 版直接改 `index-b.html`。
- ❌ 在 `index.html` 里加媒体明细 / 关系变化 / 工具台 / 调试入口（原版必须干净）。
- ❌ 原生和原型各写一套徽章文案（一律以 `docs/ui/状态徽章规则.md` 为准）。
- ❌ 只改数字不改单位（原型 1px = 1dp，别写成 rem/em）。
- ❌ 手改 `manual.md` 或原型 `manualMd`（统一由 `python tools/sync_manual.py` 从 README 同步）。

## 六、历史坑

- 原型工具数曾写死「32」，实际 73 —— 已改为从 `tools_catalog.json` 动态读取。
- 旧 `docs/ui/index.html` 曾误加工具台被用户否决，故定「原版只留原版」铁律。

## 七、图标与分组色规范（统一美化规则）

新增于 2026-12-03，原生与原型必须共用同一套图标语义，禁止各页自选颜色。

### 7.1 图标色块（原生 `comp/Chrome.kt`）

- `Context.settingRow(...)`、`Context.toggleRow(...)` 统一使用 **emoji 色块**（`emoji = "🔥"`）：
  - 外框 30×30dp、圆角 9dp、底色 = 该 emoji 语义色 10% 透明（`(color and 0x00FFFFFF) or 0x1A000000`）；
  - 字号 15sp 居中；图标块与文字间距 10dp；整行 `Gravity.CENTER_VERTICAL`。
- 新增设置项时只传 `emoji`，不要自己拼 `ImageView` 或设置裸 emoji。
- 需要定制颜色时传 `color`；不传则用 `emojiChipColor(emoji)` 自动取语义色（🔥🧮 红、⏰🕗 蓝、📅🛡↩️▶️ 绿、💧⏱⏳📤🔁 橙、🩹🔇⚠️ 红、其余灰）。
- 旧的 `glyph` 色块接口仍保留，仅用于未迁移的页面；新代码不得再新增 glyph 行。

### 7.2 语义色映射（`iconChipColor`）

| 图标 | 语义 | 颜色 |
|---|---|---|
| `FIRE` / `REFRESH` / `PLAY` | 火花、刷新、执行 | `Tokens.ACCENT`（品牌红） |
| `SHIELD` / `CHECK` / `LOCK` | 安全、完成、静音 | `Tokens.OK`（绿） |
| `BOOK` / `LINK` / `SERVER` / `TEMPLATE` | 文档、链接、服务、模板 | `Tokens.INFO`（蓝） |
| `TRASH` / `CLOSE` 等危险操作 | 删除、关闭 | `Tokens.DANGER`（红） |
| 其他 | 中性 | `Tokens.INK_DIM`（灰） |

### 7.3 分节标题（`SettingsScreen.secHead`）

- 标题左侧固定 3×15dp 圆角色条，颜色按分组：
  - 「续火花」→ `ACCENT`；「续火花规则」→ `INFO`；「数据与工具」→ `OK`；「关于」→ `MUTED`。
- 标题 14.5sp 加粗 `INK`；说明 11sp `INK_DIM`。

### 7.4 原型对应（`docs/ui/index.html`）

- `.iconrow .em`：`width:30px;height:30px;border-radius:9px;display:flex;align-items:center;justify-content:center;font-size:15px`；
- 背景用语义色 10% 透明（`rgba(...,.10)`）；
- 分节标题 `.sec .bar` 前加同样 3×15px 圆角色条，颜色映射与 7.3 一致。

### 7.5 禁止

- ❌ 同一语义在不同页面用不同颜色（例如「刷新」一页红一页蓝）。
- ❌ 图标无底色裸放在行首。
- ❌ 只给部分行加色块、其余仍是灰图标（要么整页统一，要么不加）。

### 7.6 设置页卡片顺序（2026-12-03 定稿）

设置页固定四张卡，顺序不得调换：

1. **续火花**：自动续火花总开关、定时唤醒、唤醒时间、启动方式、唤醒权限、调度兜底、唤醒日志、只在设定时间检查、检查范围。
2. **续火花规则**：规则状态（右侧「恢复默认」独立按钮，整行不响应点击）、续待发、续待重燃、待重燃门槛、火花最少天数、群聊续火花、允许发送时段、会话间随机间隔、连续失败上限、单条发送超时。自动续火花关闭时卡片保留，逐行 `alpha=0.38` 并禁止点击，不隐藏。
3. **补发重试**：补发开关、开始补发时间、每次发几条、两轮补发间隔、最多补发轮数；补发同样受「允许发送时段」限制。
4. **任务收尾与运行**：任务完成后动作、运行期间静音。

铁律：**固定不发/固定发（互斥）> 规则**；UI 行徽章只显示「固定不发 / 固定发 / 规则」。

### 7.7 上下级联动（2026-12-03 定稿）

不折叠。上级开关关闭后，下级项**保留可见**，整行 `alpha=0.38`、禁止点击、开关半透明且不响应；只可查看当前值。

| 上级 | 下级 |
|---|---|
| 自动续火花 | 定时唤醒；整个「续火花规则」卡 |
| 定时唤醒 | 唤醒时间、启动方式、唤醒权限、调度兜底、唤醒日志、只在设定时间检查 |
| 只在设定时间检查 | 检查范围 |
| 续「待重燃」 | 待重燃门槛 |
| 补发 | 开始补发时间、每次发几条、两轮补发间隔、最多补发轮数 |

- 下级行统一缩进：一级子项 16dp，二级子项 32dp（原型 `padding-left:16px` / `32px`）。
- 子项默认紧跟上级行，中间不插其他设置项；例外是「只在设定时间检查」及其下级「检查范围」，固定在续火花卡末尾（2026-12-04 调整，避免打断唤醒相关的连续阅读）。
- `settingRow` / `toggleRow` 新增 `enabled: Boolean = true`、`indent: Int = 0`；`switchChip` 新增 `enabled` 参数。原生与原型同名同义。

## 八、示例数据

- 原型示例数据的唯一来源是 `docs/ui/index.html` 的 `D.rows`，不另建清单文档。
- 覆盖 5 种真实状态（已燃 / 待发 / 待互动 / 待重燃 / 无火花）× 火花天数段；名字用化名，不出现真实昵称。
- 改完示例数据后直接同步改 `docs/ui/index.html` 与 `docs/ui/index-b.html`（不要再跑 `make-self-ui.py` 全量重生成）。
