# Git 与文档管理

本仓库要发到公开仓库（`github.com/tiantong007/...`，含 GitHub Pages 原型），所以**能上传的必须是脱敏、可复现的东西**。私人数据、密钥、真实昵称一律只留本地。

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

## 三、文档分层

| 层 | 目录 | 是否上传 |
|---|---|---|
| 对外说明书 | `docs/*.md` | ✅ |
| 设计原型 | `docs/ui/` | ✅（index/local 区分） |
| 内部手册 | `.internal/` | ❌ |
| 决策记录 | `brainstorms/` | ❌ |

## 四、每次提交前检查

```bash
python tools/check_consistency.py   # 命名/版本/文档一致性
git status                          # 确认没有 *.apk / *.json 真机快照 / keystore
git diff --stat                     # 人工扫一眼
```

提交信息建议：`vX.Y.Z: 一句话说明`（如 `v3.5.0: 版本号规则统一 + 规则页调整`）。

## 五、发布流程

1. 改版本号：`versionName = vMAJOR.MINOR.PATCH`，`versionCode = MAJOR*100000 + MINOR*1000 + PATCH`（见 ADR 第 16 条）；同步 `android/app/build.gradle.kts`、README/manual/index 锚点。
2. `python tools/gen_tools_catalog.py`（动工具才跑）→ `python tools/make-self-ui.py`。
3. `python tools/check_consistency.py` PASS。
4. `.\build.ps1 -Flavor lite` / `-Flavor full`，真机各装一次验。
5. `git add` 源码+文档（**不含 APK**）→ commit → push。
6. APK 作为 GitHub Release 附件单独上传（不进 git 历史）。
7. 镜像仓库（LSPosed 商店）：`python tools/sync-mirror.py` 同步发行文件（**只推 5 个根文件，绝不推源码**），再
   `gh release create <VersionCode-VersionName> release/douyinspark.apk --repo Xposed-Modules-Repo/io.github.tiantong007.douyinspark --title "vX.Y.Z（<VersionCode>）" --notes-file <notes>`。
