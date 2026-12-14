---
name: ldlib-uitest-workflow
description: 编排执行ldlib UITest：AI分组并按阶段/急迫程度选范围，避免不必要mutate tests，并行headless运行。
---

# AI UITest 测试流程

UITest 是 ldlib 提供的一个测试框架，不限于UI测试。使用该框架编写的测试统称为 `UITests`，可覆盖UI验证、Bench性能测试、游戏行为测试等不同内容。AI应依据测试内容和用途对UITests进行分组，而不是按框架名称理解测试类型。

UITest 需完整跑完游戏加载流程，速度较慢。AI 自行分组并选择执行范围。

uitest编写方式参考：ldlib、photon、EntityStudio源码。其中gameplay相关的是EntityStudio。

## 分组与策略

1. **测UI的UITests**：通过一次即可，后续不重复。
2. **Bench的UITests**：默认不跑；测Bench性能或查Bug时跑。
3. **游戏行为测试**：完成大功能后跑一次全量回归。
4. **当前任务Group**：Session完成worktree合并前，跑该Group内除第1类已通过外的全部UITests。

## 急看结果

每次只跑当前正在做的feature的测试，最后再跑一次全量。

## 执行要求

- 尽可能并行；用ldlib2根据历史测试用时生成最佳并行策略。
- 统一headless模式运行。
- 不跑不必要的mutate tests。

## 验收

- 分组与执行范围符合阶段、合并前要求和急看结果模式。
- Bench默认跳过；大功能后游戏行为全量回归。
- 当前任务Group在worktree合并前完成。
- 测试并行、headless运行，且未跑不必要的mutate tests。