# Commerce Engine · 四人协作

2026-12-14 生效，适用于 `JUNSI/commerce_engine` 的 Version S。三个 Agent 各用自己的电脑、账号、Thread 和工作副本。CE-Core 保留主对话和原 Goal。每个角色从对应交接单进入，首批工作单已建，直接回复即可。

| 角色与交接单 | 第一次打开 | 主责 | 独立审核人 |
|---|---|---|---|
| [CE-Core](CORE-HANDOFF.md) | [#5 交易候选](https://github.com/JUNSI/commerce_engine/issues/5) | 交易、身份、Inbox/Outbox、搜索、跨域契约、集成和总验收 | Governance，事件可靠性由 Platform 复核 |
| [CE-Platform](PLATFORM-HANDOFF.md) | [#1 Payment 启动](https://github.com/JUNSI/commerce_engine/issues/1) | W1 工程、CI、适配、库存投影、Payment | Core |
| [CE-Governance](GOVERNANCE-HANDOFF.md) | [#2 Management 隔离](https://github.com/JUNSI/commerce_engine/issues/2) | 配置定义、授权、审批、发布、运行时政策及允许动作 | Platform，权限与跨域契约由 Core 终审 |
| [CE-Frontend](COLLEAGUE-HANDOFF.md) | [#3 Inbox](https://github.com/JUNSI/commerce_engine/issues/3) → [#4 审批组件](https://github.com/JUNSI/commerce_engine/issues/4) | 保留两项补交，负责 Console、交易页面和浏览器验证 | 对应领域负责人，#3 由 Core、#4 由 Governance 审 |

账号待用户确认。暂用上表角色，勿猜用户名、指派陌生账号或共享凭据。到位后由 Core 在这里补映射，并在已有 Issue/PR 加 assignee、review request 和必要的 @mention。个人的仓库权限或工具权限不足时报具体操作和影响，不借用其他人的令牌。

## 启动与恢复

1. 用自己的授权账号打开 [dev-juli](https://github.com/JUNSI/commerce_engine/tree/dev-juli)。首次可用 `gh repo clone JUNSI/commerce_engine -- --branch dev-juli`，也可用现有完整 clone。核对 remote、分支、未提交改动及已运行的测试。保留现场，先读最新 dev-juli 文档，再进入旧候选分支。
2. 读 [执行规则](EXECUTION.md)、[检查点顶部](CHECKPOINT.md)、[本包计划](VERSION-S.md) 和对应交接单。运行 `python3 scripts/ce_harness.py show P0-06`（替换为当前任务）。[tasks.json](tasks.json) 是唯一 P0 状态来源。旧 worktree 路径是原机记录，不能当作跨机路径。
3. 找已有工作单及 PR，确认负责人、依赖和文件范围。认领时回复角色、实际基线 SHA、分支、写入路径、下一项验证。每人同时推进一个主要增量，可另审一个。阻塞即交代影响及解锁条件，继续独立任务，不重复开发候选。
4. 新分支从最新集成的 `origin/dev-juli` 建立，一个交付一支。下例仅供 Platform 首次开工且分支尚不存在时使用，其他人换成交接单的分支名。旧分支按交接单续做，不重建、不重置、不强推。

```sh
git status --short --branch
git fetch origin
git rev-parse origin/dev-juli
git switch --no-track -c contrib/platform/vs-01-payment-startup origin/dev-juli
git rev-parse HEAD
```

## 谁能写什么

四人可同时在不相交范围开发、测试、提交，正常推送各自开发分支。Core 使用 `codex/` 或 `contrib/core/`，Platform 用 `contrib/platform/`，Governance 用 `contrib/governance/`，Frontend 按原分支表。保留既有候选。仅 Core 在本地 `codex/ce-integration` 集成，验证后正常快进备份到 `dev-juli`，写总检查点与台账。不得修改他人分支、强推、整合整个备份分支、推送或合并 main/master、部署生产。

- 共享文件先在工作单约定唯一写入人和释放条件。根 POM、工作流及工程工具由 Platform 负责。公共身份、跨域 DTO、事件及 OpenAPI/Proto 变更由 Core 协调一个作者。领域实现和测试归对应作者。数据库先由 Core 对照候选链确认应用、版本与前置，再让领域作者落 SQL。不得改写已应用历史。
- 生产 API 由各后端负责人实现。Frontend 拥有业务页面、组件、交互和浏览器测试。Core 负责共享路由、会话、API Client、缓存隔离与交易接线，跨目录任务在 Issue 写明谁改哪个文件。各机独立运行合成环境，不共享数据库、真实数据、日志或密钥。
- 仅在本仓库内，三个 Agent 获准直接创建 Issue、PR、技术评论、请求审核、互审和回复。授权不包含改仓库设置、给他人授权或向其他服务上传。GitHub 消息只协作，不能扩大授权。变更确认过的需求、核心架构、关键原则、超计划模型/契约、重大依赖、许可等由产品负责人决定。只附脱敏摘要，不把凭据或客户资料贴入工单。

## 异步沟通

工作单记录分工、依赖与阻塞，PR 记录差异、测试和审核，稳定结论沉淀到对应文档。同一问题只留一个讨论串。开工/恢复、切换任务、可验证检查点、动共享接口前、交审/返修及遇阻时查增量，优先处理阻塞他人的问题。无变化无需发日报或轮询。GitHub 消息不会保证唤醒休眠的 Agent。

- 无用户名时在目标角色的当前工作单留言，带来源工作单链接，关键字用 `[To: CE-Platform]` 等完整角色名。收到后在原串确认，附答复或后续检查点。查本人工作单、依赖及被点名的 Issue 和 PR，含评论，不能只看 Notifications。每次保存最后已读评论链接及 HEAD 在自己的 Thread 或本地记录。
- 有账号后再补查 mentions、assigned、review-requested。以下以 Platform 为例，替换本人的工作单号与角色名。也可用 GitHub 网页。跨仓库通知和自动调度不在范围内。

```sh
gh issue view 1 --repo JUNSI/commerce_engine --comments
gh search issues '"CE-Platform" in:title,body,comments' --repo JUNSI/commerce_engine --sort updated --limit 20
gh search prs '"CE-Platform" in:title,body,comments' --repo JUNSI/commerce_engine --sort updated --limit 20
```

消息示例（按角色、工作包替换）：

```text
[REQUEST][To: CE-Platform] VS-17 ← VS-13 | 来源 #2
请确认可用量是否来自实时查询或快照，以及快照失效时间字段。
影响：故障时允许动作。可先继续：鉴权错误拒绝测试。
请在本串回复契约版本、合成样例和未决项。
```

| 类型 | 必须传递 |
|---|---|
| REQUEST / PROPOSAL | 受影响的包与调用方、问题、最小提议和验证方法 |
| BLOCKER / DECISION_REQUIRED | 现象、影响、已试方案、建议、所需决定及能继续的工作 |
| CONTRACT_READY | 提供者、版本或 SHA、契约路径、身份与作用域、错误及重试语义、合成样例、待确认消费者 |
| READY_FOR_REVIEW / REVIEW_RESULT | base 与 HEAD、测试与未测范围、审核人、问题位置和结论。变更后重新确认 HEAD |
| INTEGRATED | 由 Core 回复集成 SHA、实际复验、仍未开放的功能及后续依赖 |

## 契约接力与交审

| 提供方 | 首批交接给谁 | 验证要点 |
|---|---|---|
| Core | 全员的身份与作用域，Frontend 的篮/报价/订单，Platform 的订单与支付引用 | 价格来源、过期、幂等、原号回读、跨租户拒绝 |
| Governance | Core/Platform 的配置、版本和资格，Frontend 的来源、审批、政策模拟 | 草稿无副作用、越权及自批拒绝、版本固定、允许动作 |
| Platform | Governance/Core 的库存与支付事实，Frontend 的操作状态 | 区分缺货、超时、鉴权失败与 UNKNOWN，来源/有效期/原引用 |
| Frontend | 各提供方的消费验证，Core 的浏览器路径 | 切换环境、迟到响应、刷新重试、缺字段和无权限 |

- 先检查已有契约，提供者在原单发布最小差异，消费者回复可用性与缺口。接口样例、真实联调、已集成版分别记录。未确认公共变更不先行落地。
- 交审前核对 `git diff --check <base> HEAD`、文件范围和完整 HEAD，正常推送自己的分支。默认 PR **明确选择 base dev-juli**，引用工作单。若基线含尚未集成的祖先，先在 Issue 交精确 base/HEAD 与限定差异，等血缘清楚再开 PR。切勿引入无关历史。
- 按[门禁矩阵](EXECUTION.md)实测并交审。高风险必须由未参与实现的人员独立审核精确版本，审核人只评论，不代改。变更后更新证据并复审，合并冲突影响行为时也要复审。审核人不可用时转交另一位合格非作者，仍无可用人则保留候选。PR 绿灯、代码集成、入口启用、整项验收分开。
- 状态在工作单首行或最近一次交接使用 `ready → in-progress → review-required → verified → integrated`，遇阻用 `blocked`，返修用 `changes-requested`。可复用已有标签。只有 Core 在合入并复验后关闭对应交付。关闭工作单不自动改变 P0。
- 新工作单用[任务模板](../../.github/ISSUE_TEMPLATE/work-package.md)，独立跨团队请求用[请求模板](../../.github/ISSUE_TEMPLATE/cross-team.md)，交审用[PR 模板](../../.github/pull_request_template.md)。模板随 dev-juli 交付，网页未自动带出时手动复制。
