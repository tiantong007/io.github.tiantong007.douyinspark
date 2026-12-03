---
name: delete-comment
description: 清理 Kotlin 源码注释（赘述/借口式/过时删除，决策记录移入 ADR），并校验注释 lint 棘轮。用于周期性执行「删注释」流程。
---

# /delete-comment

按固定流程把 `android/` 下 Kotlin 源码的注释清干净，并把有价值的信息沉淀到 ADR。

## 何时用

- 定期清理（如每个大版本前）。
- 合并外部代码（如 doumcp 工具层）后。
- 发现代码里出现「解释性/借口式」注释时。

## 分类口径

| 类别 | 判定 | 处理 |
|---|---|---|
| 赘述 | 只是复述代码可见内容（如 `// 设置标题`） | 删除 |
| 借口式注释 | 用注释为取巧实现开脱（"这里先这样""暂时够用"） | 删除 + 记 issue |
| 过时 | 引用已不存在的代码/旧实现/TODO | 删除 |
| 决策记录 | 解释"为什么这么做"、隐含约束、坑 | 移入 ADR 后删除 |

## 步骤

1. 统计与分类
   ```bash
   python tools/comment_audit.py report
   python tools/comment_audit.py export .tmp/comments.json
   ```
2. 决策记录 → ADR
   ```bash
   python tools/comment_audit.py adr docs/adr/0001-代码注释决策记录.md
   ```
   人工复核 ADR：只保留真正"非显而易见"的决策，其余降级为赘述。
3. 生成借口式清单 → `docs/issues/`，逐条评估实现是否要重写。
4. 删除注释
   ```bash
   python tools/comment_audit.py apply
   ```
5. 校验
   ```bash
   python tools/lint_comments.py            # 必须 0 行
   python tools/check_consistency.py
   ```
6. 收紧棘轮
   ```bash
   python tools/lint_comments.py --update-baseline
   ```
7. 编译（删注释可能破坏极少数边界，必跑一次）
   ```bash
   powershell -File build.ps1 -Flavor full -SkipCheck
   ```

## 棘轮说明

`tools/comment_baseline.json` 记录允许的注释行数上限，只允许下降。新增注释会让
`lintNoComments`（Gradle `check` 依赖）与 `tools/check_consistency.py` 同时失败。
允许在 PR 未删完时保留旧上限，但合并前须再降。

## 禁止

- 不要为了"通过 lint"把注释改写成多行字符串或 KDoc 变体。
- 不要删除字符串字面量里的 `//`（脚本已做字符串感知，手工改时注意）。
- 不要跳过编译验证。
