# 构建与验证纪律

## 编译：只走 build.ps1

```powershell
./build.ps1 -Flavor lite     # → release/douyinspark.apk
./build.ps1 -Flavor full     # → release/douyinspark-full.apk
```

`build.ps1` 会读 `keystore/local.env.ps1` 设置 `JAVA_HOME=D:\czj\xxrj\jdk21`，再调 gradlew。

**不要直接跑 `./gradlew.bat`**。机器默认 JDK 不是 21，会报：

```
错误: 无效的源发行版: 21
> Task :core-spark:compileReleaseJavaWithJavac FAILED
```

这不是代码错误，是环境没设。确实需要单独编译时，显式带上：

```bash
JAVA_HOME="D:/czj/xxrj/jdk21" PATH="D:/czj/xxrj/jdk21/bin:$PATH" ./gradlew.bat :app:compileFullReleaseKotlin --console=plain --no-daemon
```

## 版本号

- 三段语义：`PATCH`（第三位）只装修复；`MINOR`（第二位）装新功能，归零 PATCH；`MAJOR`（第一位）装不兼容的大改，归零后两位。跨级时低位一律归零。
- `versionCode = MAJOR*100000 + MINOR*1000 + PATCH`，`versionName = "vMAJOR.MINOR.PATCH"`。同一功能的多轮调试只占一个 PATCH，验证定型后才涨。
- **正式号只在发布时确定**：调试期间不动 `build.gradle.kts` 的版本行，用 `./build.ps1 -Flavor full -Dbg N` 出 `vX.Y.Z-dbg.N`，号段 `正式号*1000+N`，不占正式序列；`tools/publish.py` 会拒绝任何带 `-dbg` 或落在调试号段的构建。
- 已发布版本不原地重发，要修就涨号；同一正式号绝不能对应两份不同 APK。
- 改正式版本要同步四处锚点：`README.md`、`android/core-spark/src/main/assets/docs/manual.md`、`docs/ui/index.html`、`docs/ui/index-b.html`。`tools/verify.py` 会查（调试构建跳过此检查）。

## 提交前

```bash
python tools/verify.py --stage precommit
```

## 发布前

```bash
python tools/verify.py --stage release     # 含构建产物与 build.json 的 commit 校验
git tag {code}-{name} && git push origin {tag}
python tools/publish.py publish --notes .tmp/release-notes.md
```

`build.json` 记录构建时的 HEAD，所以**先提交、再构建、再打 tag**。顺序反了 verify 会报「构建自 xxx，不是当前 HEAD」。

## 两个远程

- `origin` → `tiantong007/io.github.tiantong007.douyinspark`：全量代码。
- `xposed` → `Xposed-Modules-Repo/io.github.tiantong007.douyinspark`：只有 `LICENSE` / `NOTICE` / `README.md` / `SOURCE_URL` / `SUMMARY` 五个文件，由 `tools/sync-mirror.py` 用 orphan 提交重建。
