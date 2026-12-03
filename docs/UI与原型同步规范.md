# UI 与原型同步规范

原生 App 的界面和 `docs/ui/index.html`（原版）/ `docs/ui/index-b.html`（自用版）是**同一套设计的两份实现**，必须同步。

## 一、唯一数据源（改这里，别处跟着变）

| 元素 | 唯一定义处 | 谁跟随 |
|---|---|---|
| 颜色 / 圆角 / 字号 | `android/core-spark/src/main/java/com/tiantong/spark/app/ui/v2/theme/Tokens.kt` | `docs/ui/index.html` 顶部 CSS 变量 `:root` |
| 火花状态与徽章文案 | `docs/状态徽章规则.md` | 原生 `HomeScreen.statusTag()` + 原型 `row()/statusTag` |
| 工具清单（73 个） | `android/app/src/main/assets/tools_catalog.json`（由 `tools/gen_tools_catalog.py` 从源码生成） | 原生 `ToolsScreen` + 原型 B 的工具台页（`tools/make-self-ui.py` 注入） |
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

| 页面 | 原版 A | 自用版 B | 原生 |
|---|---|---|---|
| 状态看板 | ✅ | ✅ | `HomeScreen` |
| 模板 | ✅ | ✅ | `TemplatesScreen` |
| 设置 | ✅ | ✅ | `SettingsScreen` |
| 使用文档 | ✅ | ✅ | `DocsScreen` |
| **工具台** | ❌ | ✅ | `ToolsScreen`（仅 B 显示） |
| **调试** | ❌ | ✅ | `DebugScreen`（仅 B 显示） |

原生侧开关：`Page.toolsVisible` = manifest `spark.bridge`（full=true / lite=false），在 `SparkActivity.onCreate` 设置，`Page.main` 据此过滤。

## 四、每次改 UI 的规定动作

1. 改原生 Kotlin（`HomeScreen` / `SettingsScreen` / `ToolsScreen` …）。
2. 同步改 `docs/ui/index.html`（保持单文件、不联网、数据示例）。
3. 跑脚本重建自用版：
   ```bash
   python tools/gen_tools_catalog.py   # 只有动工具时才需要
   python tools/make-self-ui.py        # 重建 index-b.html
   ```
4. 截图对照：用 `tools/` 下的预览脚本或 Chrome headless 各截一张，确认原生与原型一致。
5. `python tools/check_consistency.py` 必须 PASS。

## 五、禁止事项

- ❌ 手改 `docs/ui/index-b.html`（会被 `make-self-ui.py` 覆盖，脚本开头即校验）。
- ❌ 在 `index.html` 里加工具台/调试入口（原版必须干净，脚本会报错）。
- ❌ 原生和原型各写一套徽章文案（一律以 `docs/状态徽章规则.md` 为准）。
- ❌ 只改数字不改单位（原型 1px = 1dp，别写成 rem/em）。

## 六、历史坑

- 原型工具数曾写死「32」，实际 73 —— 已改为从 `tools_catalog.json` 动态读取。
- 旧 `docs/ui/index.html` 曾误加工具台被用户否决，故定「原版只留原版」铁律。
