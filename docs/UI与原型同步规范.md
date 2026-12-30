# App 与网页同步规范

[打开唯一预览页](ui/index.html) · [状态与名单](ui/状态徽章规则.md) · [发布检查](Git与文档管理.md)

网页默认打开 Lite。顶部切换版本，公共页保留当前位置对应的页面，从 Full 专属页切回 Lite 则回「今天」。两版示例状态独立，刷新还原。页面没有其他设计切换。

## 页面对照

| 页面 | 原生入口 | 网页验收要点 |
|---|---|---|
| 今天、会话名单 | `HomeScreen` | 今日待发、优先处理、点人数进入名单、完整刷新、同步详情、复核和多选 |
| 续火花模板 | `TemplatesScreen`、`EditorSheet` | 我的模板和内置模板，预览会话独立于发送对象，正文、表情和变量可编辑 |
| 续火花设置 | `SettingsScreen`、`SettingsCards` | 总开关和自动名单在顶部。定时与唤醒、续火花规则、补发重试、任务收尾依次展开。搜索可定位高级项 |
| 使用文档 | `DocsScreen`、`SupportSheet` | 版本、三个快捷入口、Star、支持作者、目录和正文 |
| 精灵 | Full 的 `PetScreen`、`PetControls`、`PetHistory` | 任务进度环、切换精灵、喂养、亲密度、赚火星、自动计划、智能及定时补领、立即补领与运行记录 |
| 媒体明细 | `MediaScreen` | 作品信息、可用资源、历史记录 |
| 关系变化 | `RelationScreen` | 自动采集、对比基准、四项变化、快照完整性 |
| 工具台 | `ToolsScreen` | 分类卡片、全文搜索、说明弹窗 |
| 调试 | `DebugScreen` | 接口、运行状态、会话同步与示例 |

前四行共五页，两版共用。后五行仅 Full 可见。以 `Page.main`、`PageFactoryRegistry` 和网页 `PAGES`、`canOpen()` 控制入口。底栏前三项为今天、模板、设置，最后一项在 Lite 为手册、Full 为精灵。全部功能侧栏单列「使用文档」。

## 布局

- 原生颜色、字号、间距见 `theme/Tokens.kt`，顶栏与图标由 `comp/Chrome.kt` 等组件提供。网页使用 CSS 变量和内嵌线性图标。宽度较小时允许缩窄间距，保留操作名称。
- 手册、媒体、关系、工具和调试共用插画页头。原生 `Hero` 文字占 57%，插画占 43%。网页 `.ux-art` 固定在右上角，常规高度 119px，窄屏 110px。插画不单独占行。手册下方保留三个等宽的章节按钮。
- 会话和模板编辑在底部弹窗进行。关闭表情或变量选择器应返回原编辑内容。名单多选换条件时清空，模板克隆换组时保留。

## 内容同步

| 维护源 | 同步方式 |
|---|---|
| [README](../README.md) | `python tools/sync_manual.py` 生成 App 的 `assets/docs/manual.md` 和网页的 `manualMd`。快捷入口按「快速上手」「续火花指南」「常见问题」二级标题定位 |
| App 的 [赞赏码](../android/core-spark/src/main/res/drawable-nodpi/support_code.png) | 同一脚本将 PNG 嵌入网页。主仓 README 用相对路径，商店使用主仓原图。保留自愿说明、点图放大和保存。网页下载 `spark_support.png`，App 使用相册或系统文件选择器 |
| 工具注册信息 | 依次运行 `python tools/gen_tools_catalog.py` 和 `python tools/make-self-ui.py`。工具台、侧栏、调试页的数量都从目录读取 |

网页使用离线示例。发送、唤醒、采集、精灵任务和连接状态均无真机效果。下载赞赏图与点击外链是真实操作。网页不自动打开微信。

## 回归和截图

用 320px 和 393px 宽度检查两版，验证侧栏、搜索、章节定位、弹层返回、切换版本和首屏无横向溢出。用 `?mode=full` 可指定初始版本，`page` 指定页面，`panel=drawer` 展开侧栏。它们都属于同一文件。

更新已有截图时使用 393 × 853 CSS 像素、2 倍像素密度和 `frame=1`。只用示例数据。

| 文件 | 操作 |
|---|---|
| `preview-status.png` | Lite 今天 |
| `preview-drawer.png` | Lite 今天打开侧栏 |
| `preview-drawer-b.png` | Full 今天打开侧栏，保留原文件名 |
| `icons/preview-pet.png`（仓库根目录起） | Full 精灵，`?mode=full&page=pet&frame=1` |
| `preview-media.png` | Full 媒体明细 |
| `preview-relation.png` | Full 关系变化 |

运行 `python tools/verify.py --stage precommit`。页面交互、截图内容和链接仍需单独核对。
