# Git 与文档管理

本仓库要发到公开仓库（`github.com/tiantong007/...`，含 GitHub Pages 原型），所以**能上传的必须是脱敏、可复现的东西**。私人数据、密钥、真实昵称一律只留本地。

> **硬规矩**：`docs/` 目录下未经用户明确允许，禁止新增任何文件（含新建子目录）。已有文档的修订不受限；确需新增文件，先征得用户同意。内部工作稿一律放 `.internal/docs-archive/`。

## 一、上传到仓库（tracked）

| 类别 | 具体 |
|---|---|
| 源码 | `android/**/src/**`、`android/**/*.gradle.kts`、`android/gradle/libs.versions.toml`、`android/settings.gradle.kts`、`android/gradle.properties`、`android/app/proguard-base.pro` |
| 构建脚本 | `build.ps1`、`tools/*.py`、`gradlew`/`gradlew.bat`/`gradle/wrapper/*` |
| 公开文档 | `README.md`、`LICENSE`、`docs/接口契约.md`、`docs/工具目录.md`（自动生成、脱敏）、`docs/UI与原型同步规范.md`、`docs/Git与文档管理.md`、`docs/ui/状态徽章规则.md` |
| 原型 | `docs/ui/index.html`、`docs/ui/index-b.html`（脚本生成）、`docs/ui/emoji/*` |
| 生成资产 | `android/app/src/main/assets/tools_catalog.json`（无隐私，供原生工具台读） |

## 二、只留本地（gitignore，绝不上传）

| 类别 | 具体 | 原因 |
|---|---|---|
| 密钥 | `keystore/`、`*.keystore`、`*.jks`、`*.p12`、`keystore/local.env.ps1`、`keystore/signing.txt` | 签名口令 |
| 构建产物 | `release/*.apk`、`*.idsig`、`android/**/build/`、`.gradle/`、`android/local.properties`、`.idea/` | 体积大、可重建 |
| 隐私数据 | `.cfg*.json`（真机配置快照，含真实昵称/peerUid）、`docs/ui/local.html`（真机数据版原型）、真机截图 `s*.png`/`shot*.png`/`docs/ui/real-*.png` | 个人隐私 |
| 内部笔记 | `.internal/开发手册.md`、`.internal/思考规则.md`、`brainstorms/`（访谈与决策草稿，含真实昵称） | 开发内参 |
| 临时 | `.tmp/`、`*.log` | 临时 |

> `brainstorms/` 已在 `.gitignore` 中，只留本地；需要长期保留的结论已并入 `README.md`「已知限制」、ADR 或 `docs/ui/状态徽章规则.md`。
>
> **已知例外**：`release/douyinspark.apk` 与 `release/douyinpro.apk` 历史上已入库，目前仍被跟踪（`.gitignore` 保留了 `!` 例外），与上表「绝不上传」不一致。分发以 GitHub Release 附件为准，仓库里这两份不参与构建。见 ADR 0002。

## 三、文档分层

| 层 | 目录 | 是否上传 |
|---|---|---|
| 对外说明书 | `docs/*.md`（仅用户向：接口契约 / 工具目录 / 同步规范 / 本文等） | ✅ |
| 架构决策记录 | `docs/adr/` | ✅ |
| 设计原型 | `docs/ui/` | ✅（index/local 区分） |
| 内部工作稿 | 方案 / 需求记录 / 测试记录 / 调研稿 → `.internal/docs-archive/`（gitignore） | ❌ |
| 内部手册 | `.internal/` | ❌ |
| 决策记录 | `brainstorms/` | ❌ |

## 四、每次提交前检查

```bash
python tools/verify.py --stage precommit   # 命名/版本/锚点/一致性，pre-commit 钩子已自动执行
git status                                 # 确认没有 *.apk / *.json 真机快照 / keystore
git diff --stat                            # 人工扫一眼
```

钩子装在 `tools/git-hooks/`（`core.hooksPath` 指向它），**新克隆后跑一次** `python tools/publish.py install-hooks`，否则规则不生效——这是过去"写了规则还是发错"的根因。

提交信息建议：`vX.Y.Z: 一句话说明`（如 `v3.5.0: 版本号规则统一 + 规则页调整`）。

## 五、发布流程

```bash
# 1. 改版本号（versionName = vMAJOR.MINOR.PATCH，versionCode = MAJOR*100000 + MINOR*1000 + PATCH）
#    同步 android/app/build.gradle.kts 与 README/manual/index/index-b 的版本锚点
python tools/gen_tools_catalog.py     # 动工具才跑
python tools/make-self-ui.py

# 2. 构建（脚本内部先跑 verify --stage prebuild：公式、锚点、版本是否已发过）
.\build.ps1 -Flavor lite
.\build.ps1 -Flavor full              # 真机各装一次验
# 构建结束写 release/<apk>.build.json（commit + sha256），发版时用来确认包与源码同源

# 3. 提交推送（pre-push 钩子拦截：镜像仓库只许推 main、只许 5 个根文件、主仓库禁非快进）
git add -A && git commit -m "vX.Y.Z: ..." && git push origin main

# 4. 一条命令发双仓库
python tools/publish.py publish --notes .tmp/release-notes.md
```

`publish` 做的事：校验产物与 HEAD 同源 → 写 `SHA256SUMS` → `sync-mirror.py` 同步 5 个根文件 → 主仓库发 `douyinspark.apk` + `douyinpro.apk` + `SHA256SUMS` → 镜像仓库只发 `douyinspark.apk` → 回读两侧附件名与字节数断言。重复执行是幂等的（`--clobber` 覆盖），`--dry-run` 只打印。

镜像仓库的 tag 必须是 `<VersionCode>-vX.Y.Z`（如 `305000-v3.5.0`），LSPosed 靠它匹配版本。
