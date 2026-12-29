# 仓库与发布

[使用指南](../README.md) · [界面同步](UI与原型同步规范.md) · [接口契约](接口契约.md) · [构建规则](../AGENTS.md)

## 文件去向

| 位置 | 内容 |
|---|---|
| 主仓 `origin` | 模块源码、构建与校验工具、公开文档、图标、许可声明、`release/douyinspark.apk` 和 `release/douyinpro.apk` |
| Pages | 工作流发布 `docs/`。唯一网页入口为 [ui/index.html](ui/index.html) |
| Lite 商店 `xposed` | 仓库名与 Lite 包名相同。Release 只附 `douyinspark.apk` |
| Full 商店 `xposed-pro` | 仓库名与 Full 包名相同。Release 只附 `douyinpro.apk` |
| 主仓 Release | 两个 APK 和 `SHA256SUMS` |

商店根目录只放 `README.md`、`SUMMARY`、`SOURCE_URL`、`LICENSE` 和 `NOTICE`。商店图片从主仓 main 引用。应先发布主仓对应文件，再同步商店。

以下内容只留本地。签名材料、环境配置、`.internal/`、`.tmp/`、真机数据、截图、日志、构建目录和 `*.build.json` 不上传。手册由 README 生成并打进 APK，源码仓不单独跟踪它。校验和作为发行附件，不计入主仓文件。

## 修改文档

1. 普通用户说明改 [README](../README.md)。保留版本注释、可见版本行和三个快捷章节。说明图片使用公开资源，赞赏码只用已裁剪的 `support_code.png`。
2. 两个商店的内容由 [sync-mirror.py](../tools/sync-mirror.py) 生成。摘要、包名、下载地址、预览和截图需与所属版本对应。
3. 工具说明从注册信息生成。通过 [界面同步规范](UI与原型同步规范.md) 核对布局、图片和数据。接口变化同时维护[接口契约](接口契约.md)。
4. 按[版本更新说明规则](../AGENTS.md#每次正式发布的更新说明)准备三仓文稿。草稿放在本机 `.tmp/`，勿粘贴原始日志。

在模块根目录执行同步和离线校验。

```powershell
python tools/gen_tools_catalog.py
python tools/make-self-ui.py
python tools/sync_manual.py
python tools/check_consistency.py
python tools/sync_manual.py --check
python tools/verify.py --stage precommit
```

`precommit` 会分别预生成 Lite、Full 商店文件。也可单跑 `python tools/sync-mirror.py --flavor lite --dry-run`，检查 `.tmp/mirror_repo_lite/`。Full 用 `--flavor full`。预演不提交、不推送。

## 编写版本更新说明

1. 在主仓 Releases 确认目标版本之前最近一次公开正式发布，排除草稿和预发布。核对它的说明和标签。用 `git diff <上版标签> <本版标签或待发布提交>` 对照界面、配置、功能和测试，覆盖两次正式发布之间的全部用户可见变化。补写历史版本时也从目标版本向前找。
2. 正文第一行写版本范围，例如「v3.7.20 → v4.5.0 更新说明」。开头概括最重要的变化。若需重新启用计划、迁移脚本或核对默认开关，先写清影响对象和操作步骤。首次发布不写虚构的上版和对比链接。
3. 按实际内容选用下列栏目。每条说明用户能看到的结果和操作入口。区分新能力与已有功能改版，省略空栏目。

| 栏目 | 写清什么 |
|---|---|
| UI 重构与入口变化 | 原来的页面或操作移到哪里，常用任务现在如何完成 |
| 新增功能 | 上一版无法完成、这一版可以完成的任务，适用版本和启用条件 |
| 体验与稳定性改进 | 已有流程的变化，遇到异常时如何处理 |
| 问题修复 | 原来在什么情况下出现什么问题，更新后结果如何 |
| 兼容性与升级 | 配置保留或迁移、默认值变化、接口变化、安装包选择和重启要求 |

主仓稿用 `.tmp/release-notes.md`，区分双版共用和各版专属内容。商店稿用 `.tmp/release-notes-lite.md`、`.tmp/release-notes-full.md`，保留本版适用的内容。附网页预览、使用指南和主仓两次正式发布的标签对比链接。可参考 [v3.7.20 → v4.5.0 的更新说明](https://github.com/tiantong007/io.github.tiantong007.douyinspark/releases/tag/405000-v4.5.0)。

## 版本与构建

版本真源是 [app/build.gradle.kts](../android/app/build.gradle.kts) 的 `sparkName` 和 `sparkCode`。同批未发布的改动只定一次版本，按[项目规则](../AGENTS.md)区分修复、优化、新功能和破坏性变更。

先用 `python tools/need_lite.py` 核对 Lite。只有获准构建并且相应源码指纹变化时才重建该版本。手册、共用资源和核心代码可同时影响两个包。

```powershell
./build.ps1 -Flavor full
./build.ps1 -Flavor lite
python tools/verify.py --stage release
```

核对两包的包名、版本、签名、内置手册、源码指纹和 SHA-256。Full 的安装版本名带 `-full` 后缀。主仓标签使用基础版本名。构建记录内的 commit 供追溯，是否需要重建看实际输入和文件哈希。

## 发布顺序

1. 检查 Git 状态和待提交文件，确认必要的新资源、新源码、测试与两包都在范围内。按项目规则通过命名、提交和发布检查。
2. 获准发布后提交并先推送主仓 main。确认目标提交已进入 `origin/main`，再创建并推送 `<versionCode>-<versionName>` 标签。不要覆盖已发布版本。
3. 在干净工作树执行 `python tools/publish.py publish --notes .tmp/release-notes.md`。它会更新双商店并发布三处附件。`publish --dry-run` 仍会检查远端标签，离线准备使用上面的本地检查。
4. 发布工具先将主仓稿写到三仓。确认各商店的实际 Release 标签后，用 `gh release edit <实际标签> -R <商店仓库> --notes-file <对应商店稿>` 分别更新正文。Full 标签处理见下文。
5. 回读三仓的正式版，逐份核对版本范围、正文、链接、实际标签、附件和校验和。另查三个 main 分支的文件、网页入口、两版切换和商店图片。若仅修订说明，直接编辑目标 Release 正文，核对标题、标签和附件未变，无需重跑发布流程。

### Full 商店的标签

发布工具创建三处 Release 时使用同一个基础标签。Full 商店机器人随后会按 APK 的安装版本名创建带 `-full` 的标签，并将该次 Release 关联到新标签。例如 v4.5.0 的主仓和 Lite 正式版使用 `405000-v4.5.0`，Full 正式版使用 `405000-v4.5.0-full`。

用 `gh release view -R Xposed-Modules-Repo/io.github.tiantong007.douyinpro --json tagName,url,assets` 查看最新正式版，核对版本码及 `douyinpro.apk` 的 SHA-256。商店五个文件从 main 核对。基础标签仍可能存在，按它查不到 Release 时，先检查带后缀的正式版，避免重复发布。

历史决策见[运行与配置](adr/0001-代码注释决策记录.md)、[双包身份](adr/0002-lite-full双包独立包名.md)及[发布校验](adr/0003-发布链路与版本号纪律.md)。
