# Commerce Engine 开发总入口

**main 功能冻结版 · 2026-12-26**　[仓库首页](../../README.md) · [集成检查点 #5](https://github.com/JUNSI/commerce_engine/issues/5) · [待审 PR](https://github.com/JUNSI/commerce_engine/pulls?q=is%3Apr+is%3Aopen+base%3Amain)

**立即冻结所有非必要开发。** 四人共用一个临时联调候选，正式集成只进 main。先读[缩减范围](VERSION-S.md#冻结范围)、[集成顺序](EXECUTION.md#候选整合)和[四人交接](#角色与协作)，再从 #5 和本人 Issue 的最新证据恢复。

[12/30 验核心前端，1/4 验完整交易及治理](VERSION-S.md#交付节点)。保留全部 12 项 S-AC、真实 CE、部分结账、双 OMS 和同一最终 main SHA 三轮验证。联调通过、已合入、已启用、正式验收分别记录。

## 当前执行依据

| 要确认的问题 | 以此为准 |
|---|---|
| 这次交什么，何时验收 | [Version S 完整计划](VERSION-S.md)涵盖 24 个工作包、范围映射、[交付节点](VERSION-S.md#交付节点)与[退出条件](VERSION-S.md#退出条件)。 |
| 每项 P0 要改哪里，何时能关闭 | [32 项任务索引](version-s/CORE.md#逐项核对表)按编号直达 [P0 台账](p0-tasks.json)。完整保留需求号、模块、优先级、风险、波次、依赖、文件入口、范围及 98 条 AC。 |
| 如何执行、评审与恢复 | [开发准则与新版 Goal](EXECUTION.md)规定职责边界、D 系列决策、W1～W6、证据和停止条件。仓库操作遵守 [AGENTS.md](../../AGENTS.md)。 |
| 界面应达到什么标准 | [界面规范](UX.md)与[前端计划](version-s/FRONTEND.md)规定两个工作空间、权限、数据、双语、视口及浏览器验收。 |
| 谁实现、谁复核 | [四人计划](#角色与协作)约定代码归属和交接。[Core 核对表](version-s/CORE.md)汇总集成依赖和复验责任。 |
| 进展和阻塞到哪一步 | [#5](https://github.com/JUNSI/commerce_engine/issues/5) 汇总，关联 Issue、PR、精确 SHA 和测试报告提供证据。计划中的日期和首轮 PR 顺序不表示完成状态。 |

## 角色与协作

| 角色计划 | 主要职责 | 进度与交接 |
|---|---|---|
| [Core](version-s/CORE.md) | 独立审核、组合复验、合并、合后验证与总验收。缺陷和冲突交原作者。 | [#5](https://github.com/JUNSI/commerce_engine/issues/5) |
| [Platform](version-s/PLATFORM.md) | 构建与迁移、共享契约、幂等、报价订单、Outbox、支付和集成、连续性执行与交易事实。 | [#1](https://github.com/JUNSI/commerce_engine/issues/1) · [#16](https://github.com/JUNSI/commerce_engine/issues/16) |
| [Governance](version-s/GOVERNANCE.md) | 身份与授权、管理端接口、Inbox 实现和测试、搜索恢复、政策审批发布、决策与脱敏追踪。 | [#2](https://github.com/JUNSI/commerce_engine/issues/2) · [#3](https://github.com/JUNSI/commerce_engine/issues/3) · [#16](https://github.com/JUNSI/commerce_engine/issues/16) |
| [Frontend](version-s/FRONTEND.md) | Console、合成数据、购物篮及拆分、交易界面、浏览器与体验验收。 | [#4](https://github.com/JUNSI/commerce_engine/issues/4) · [购物篮 PR #36](https://github.com/JUNSI/commerce_engine/pull/36) |

开工时检查工作区，获取最新 `origin/main`，核对 PR 目标、上游差异、相关 P0 和实际消费者。交审及合并前再次核对。只补受影响的验证，保留波次和最终验收。已合入项按差异复验，避免重复开发。

## 当前范围

只实现 CE。仅处理运行、接线、核心业务、隔离、数据与资金正确性、严重体验缺陷及必要验证。S1 全停。M、真实客户实联和其他非核心扩展不进入本轮。详见[七组页面和八个场景](VERSION-S.md#冻结范围)及[后移项与保留门禁](EXECUTION.md#验证与后移项)。

12/26 版本取代上版的开发优先级和时间安排。原 24 个 VS 工作包、32 项 P0 的需求、依赖及 AC 继续保留。独立计划或候选中的新增设计须经过评审。超出冻结范围不自动开工。

## 历史版本

| 资料 | 保留用途 |
|---|---|
| [12/19 四人计划及执行依据](https://github.com/JUNSI/commerce_engine/tree/819859ff80ba5404314167a4277fd35906a1fa23/docs/development) | 冻结前的完整版本。旧顺序与旧日期仅供追溯。 |
| [更早四人计划](https://github.com/JUNSI/commerce_engine/tree/1266707c15e6ec368107b153d565478f845671df/docs/development/version-s) · [上版仓库首页](https://github.com/JUNSI/commerce_engine/blob/1266707c15e6ec368107b153d565478f845671df/README.md) | 按提交追溯原分工和首批 PR 顺序。后续执行使用上方当前版本。 |
| [Version S V2.1](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/VERSION-S.md) · [旧执行规则](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/EXECUTION.md) · [旧检查点](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/CHECKPOINT.md) | 查历史决策、估算、失败及验证来源。原分支目标、旧日期、Core 实现职责和旧 Inbox 分工已被本版取代。 |
| [原始 32 项台账](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json) | 保留原任务状态、分支与历史证据。当前台账只提取任务定义。原文件路径用于定位调用链，按 main 实际归属核实后实施。 |
| [旧 8 项工程清单](tasks.json) · [旧前端方案](FE-00_FE-06_Detailed_Plan.md) · [早期方案目录](../) | 供历史回查及既有 CI 校验。8 项完成状态不能用来判断 32 项 P0 或本次验收。 |
| [既有迁移决策 D-04～06](DECISIONS.md) | 保留兼容窗口及渐进迁移约束，权限与交易安全门禁始终有效。冲突按[开发准则](EXECUTION.md)升级。 |

维护时保留原始快照。原有 [CI](../../.github/workflows/task-ledgers.yml) 核对旧 8 项、固定提交中的 P0 和 Core 依赖表。调整当前台账时还须逐字段对照原定义并复核索引行号。进度写在 Issue 和 PR，避免维护多份状态。
