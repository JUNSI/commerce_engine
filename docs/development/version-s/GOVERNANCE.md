# CE-Governance · 身份隔离、治理、Inbox 与政策开发计划

[CORE](CORE.md) · [PLATFORM](PLATFORM.md) · **GOVERNANCE** · [FRONTEND](FRONTEND.md)

2026-12-17 修订 · [上版计划](https://github.com/JUNSI/commerce_engine/blob/1235613700f4164388990a72d71563929c2494d1/docs/development/version-s/GOVERNANCE.md) · 本版更新同步规则和交审顺序，保留原范围、依赖及验收标准。

**2026-12-30 交付完整稳定的前端，2027-01-04 验收完整 Version S。** 仅覆盖产品开发与测试，以最新 `origin/main` 为准。

只延后尚未实现的五类工作，包括 Developer Portal 非核心扩展、非核心列表翻新、批量操作与复制配置、高级政策编辑与复杂模拟、额外 Adapter 与外部系统扩展。已实现能力保留并回归。构建修复、基础政策比较、独立审批、双 OMS、三渠道矩阵、受控 PSP 和故障恢复仍须交付。

**Astra B 接管原 Core 的公共身份、Admin BFF、Inbox 消费和搜索恢复。** 本人负责代码、测试、冲突与缺陷修复。Platform 复核事件、事务和发布安全，Frontend 以授权用户执行消费端回归。Core 终审、合并及复验。

## 直接启动

> 保留现有 Goal。先同步远端，按 [#2](https://github.com/JUNSI/commerce_engine/issues/2)、[#3](https://github.com/JUNSI/commerce_engine/issues/3)、[#16](https://github.com/JUNSI/commerce_engine/issues/16) 恢复。第一项完成 [#14](https://github.com/JUNSI/commerce_engine/pull/14) 最新 HEAD 的正式独立审核。随后解除 [#32](https://github.com/JUNSI/commerce_engine/pull/32)、[#33](https://github.com/JUNSI/commerce_engine/pull/33) 的授权和审批依赖，推进身份、Inbox 和治理。

## 同步 main 与交审

开工和恢复时先检查工作区，再获取最新远端引用。核对本地改动、原 Issue、PR 最新提交、已有报告和运行中的进程。

```bash
git status -sb
git fetch origin --prune
git branch --show-current
git rev-parse HEAD origin/main
git log --oneline HEAD..origin/main
git diff --stat HEAD...origin/main
```

上游合入后、改公共契约或数据库前、按审核意见修订和转交审核前，重新核对上述差异。新任务执行 `git switch -c <个人分支> origin/main`，已有 PR 沿用原分支。先妥善保存本地工作，确认处于自己的任务分支且工作区干净。若 main 影响本项或有冲突，执行 `git merge origin/main`，本人处理冲突、复跑相关检查并正常推送。只有无关文档变化时保留送审 HEAD。

所有 PR 指向 main。联验用独立 worktree 或临时副本记录各来源 SHA，不改对方分支，不整支吸收候选。HEAD 变化后重审差异。空检查、跳过或零测试不计通过。逐单提交完整 base/HEAD、实测结果、风险和回退。达到交审条件立即转 Ready 并请求独立审核，批准后通知 [#5](https://github.com/JUNSI/commerce_engine/issues/5) 由 Core 终审合并，不等整个 W1。受阻记录负责人和复验条件，继续其他就绪项。

保留已有分支 `governance/vs03-main-scope`。常规 Medium / Standard，身份、事件并发、发布及关键审核 High。按需读 [旧治理交接证据](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/GOVERNANCE-HANDOFF.md)。原候选不直接变更 PR 目标。

## 积压 PR 的处理顺序

1. **先审 [#14](https://github.com/JUNSI/commerce_engine/pull/14)。** 以 [Platform 补充说明](https://github.com/JUNSI/commerce_engine/pull/14#issuecomment-7790489146) 为线索，核对最新 HEAD。独立复验主体与方法、HTTP 路径、RPC、支付边界、默认拒绝、八对未授权关系（含三对 auth-forwarder）和 bff-web 实际路径。未启用项列前置，[#37](https://github.com/JUNSI/commerce_engine/pull/37) 新调用另行核准。通过请正式 Approve，有阻塞请 Request changes，列出位置、影响和复验条件。将完整 SHA 与结论告知 [#5](https://github.com/JUNSI/commerce_engine/issues/5)，旧版 COMMENTED 不算批准。
2. **解除前端阻塞。** 在 [#4](https://github.com/JUNSI/commerce_engine/issues/4) 提供服务端工作区授权的接口、请求、响应和拒绝样例，说明哪些尚未启用。复核 [#32](https://github.com/JUNSI/commerce_engine/pull/32) 审批、拒绝、升级及激活的区分，[#33](https://github.com/JUNSI/commerce_engine/pull/33) 要求身份和目标范围精确匹配，缺失拒绝，切换、退出和迟到响应无残留。
3. **收口既有分支。** [#14](https://github.com/JUNSI/commerce_engine/pull/14) 合入后同步受影响分支。[#7](https://github.com/JUNSI/commerce_engine/pull/7)、[#8](https://github.com/JUNSI/commerce_engine/pull/8)、[#28](https://github.com/JUNSI/commerce_engine/pull/28) 与 [#16](https://github.com/JUNSI/commerce_engine/issues/16)、[#25](https://github.com/JUNSI/commerce_engine/pull/25) 联验。[#3](https://github.com/JUNSI/commerce_engine/issues/3) 对照 [#26](https://github.com/JUNSI/commerce_engine/pull/26)、[#29](https://github.com/JUNSI/commerce_engine/pull/29) 的最新组合复核已有证据，[#30](https://github.com/JUNSI/commerce_engine/pull/30) 单独验证真实搜索恢复。按原依赖推进 [#9](https://github.com/JUNSI/commerce_engine/pull/9)、[#15](https://github.com/JUNSI/commerce_engine/pull/15)、[#10](https://github.com/JUNSI/commerce_engine/pull/10)、[#12](https://github.com/JUNSI/commerce_engine/pull/12)、[#40](https://github.com/JUNSI/commerce_engine/pull/40)，核对准备、激活、回滚及原版本恢复。

## 先核对候选和接口

1. [#6](https://github.com/JUNSI/commerce_engine/pull/6) 的 `30d4eb71` 已在 [Admin 消费者候选](https://github.com/JUNSI/commerce_engine/tree/daf57079775787e874228fb9999e975ad8af934a) 的提交链内。逐段比对 `DataPermissionService`、`PermissionInterceptor`、`ReviewModeController`、列表导出、同步/对账、CallLog、AdapterProxy、CrmProxy。核对 #5 最新已交 SHA 和未完成路径。沿用替代 PR #7，按功能补充后续差异，保留旧评论和测试来源。无需重放同一提交。
2. 给 Platform 一页可信主体与交易范围约定，明确身份来源、允许的主体关联、缺范围处理、事件的稳定去重及版本语义。Platform 负责编写 Commerce/Payment 生产装配，Governance 负责公共校验及 Management。给 Frontend 两个 Maison 的授权/拒绝样例、工作空间切换与审批状态。公共 Proto、OpenAPI、事件清单由 Platform 统一落文件。
3. [#3](https://github.com/JUNSI/commerce_engine/issues/3) 的 FE-01A 仅保留原编号。Governance 独占 P0-10 AC1/2 测试补缺、生产逻辑、AC3 搜索恢复和证据汇总。沿用 #29 和已交接的 89c49023，不要求 Frontend 重提。Platform 交 Outbox、真实 broker 事实和独立审核，Core 复验。

## 本轮交付

- **12/16～18** 核对 #7/#8 与 #25 的完整授权元组和跨范围负例，交付测试身份、工作空间及拒绝样例。并行检查 Inbox，待 P0-09 就绪再验收。
- **12/18～21** 在 [#3](https://github.com/JUNSI/commerce_engine/issues/3) 对照[组合复验证据](https://github.com/JUNSI/commerce_engine/pull/29#issuecomment-7790349858)。原 79/79 对应 [#26](https://github.com/JUNSI/commerce_engine/pull/26) 的 `2e9fe467` 和 [#29](https://github.com/JUNSI/commerce_engine/pull/29) 的 `baf690c6`，先比较最新差异。核准已批 HEAD、真实 MySQL 业务副作用、游标、RabbitMQ 重试回程和死信原 ID。按影响运行 `./mvnw -B -ntp -pl platform/common-event -am verify`，列出实际执行与跳过数。保留 P0-09 前置与 AC3 真实 Elasticsearch 停机、恢复验收。
- **12/21～25** 收口 #9/#10/#12/#15 的依赖与授权来源。CK-12/13 保留金额上限、按品牌与渠道判断资格、同篮比较及拒绝原因。比较无副作用，发布后历史订单保持原条件。
- **12/25～30** 12/28 前联调审批、策略、故障分类、追踪与允许动作。Governance 负责管理端查询和聚合，按 NFR-S-16 检查 API、记录、审计与追踪在后端已脱敏，不依赖前端掩码。向 [#4](https://github.com/JUNSI/commerce_engine/issues/4) 提供按权限可回查的结果。
- **12/31～01/04** 复验同号隔离、审批并发、离线固定版本、回滚与搜索恢复，向 Core 交三轮证据。

## 工作包和验证

| 顺序与依赖 | 开发范围 | 验收证据 |
|---|---|---|
| MIG-04 · VS-02、VS-03 · P0-04 依赖 01 | `platform/common-core` 的 `TransactionScope`、授权关联与快照。tenant、Maison、市场、销售法律实体、支付商户、货权各自建模。领域存储由对应作者接线 | 同商户/主体不能越权。单笔交易一个销售主体，行保留货权、节点和外部引用。主数据变化不能重写历史。模糊归属记录隔离 |
| P0-05 依赖 03+04 | `platform/common-security`、`apps/commerce-runtime` 内的 `CommerceIdentityVerifier`、Admin `AuthInterceptor` 及服务身份。验证签名、有效期、发行方、受众和用途，调用声明从可信来源取得 | 伪造 Header、错误签名、过期、错误受众、无身份及错误服务凭据均拒绝。Guest 仅本人，身份故障不提升为管理员。测试 IdP 和生产隔离 |
| MIG-05 · P0-06 依赖 04+05 | `apps/management-runtime`、`services/admin-bff-service`、`services/admin-domain-service` 和配置入口。范围在分页、聚合、缓存、导出和异步处理前生效。核验调用日志、同步、对账、人工录入与重试 | 同号数据跨 tenant/Maison 直访、查询、写入、搜索、缓存、导出和后台任务不串。空范围、缺权限声明默认拒绝。人工结果不能伪造成功。Management 实证同线程 A→B→无身份→A，收齐 Platform 的 Commerce/Payment 证据和 Frontend 的迟到响应测试 |
| MIG-07 · VS-04 · P0-10 依赖 09 | `platform/common-event` 的 consumer、Inbox 和订单搜索投影/重放。按消费者和持久事实处理，不把所有完整性异常当重复。入站、游标和副作用原子提交 | 真实 MySQL 验 AC1/2，不同 consumer 都合法处理，回滚后可重试。v12→v11→另一 v12→v13，状态与游标最终在 13。类型不匹配隔离。AC3 在搜索不可用时订单仍受理，恢复后按原事件补齐，授权查询无漏无串 |
| VS-09、VS-21、VS-22 · P0-14 依赖 04+06 | `services/configuration-service` 提供授权目录、品牌启用、三渠道矩阵、来源与限制原因。Group 限技术和资源，商业政策归 Maison。门店和渠道实例独立 | 两品牌、三渠道可对比未设、继承、锁定、覆盖及关闭。集团无默认交易权。无授权启用、越权覆盖和外部主数据写入都由后端拒绝。S-AC01、S-AC02、S-AC03 |
| VS-10 · P0-15 依赖 05+06+14 | 统一审批权威写入口。排查 `ApprovalAdminGrpcService` 及所有旁路。角色来自可信身份，决策绑定内容摘要、基线版本和委派范围 | 草稿不影响线上。UI、HTTP 和 gRPC 均不能自批或伪造 actor。批准/拒绝竞争只有一个有效结果。改内容、失效基线需重审。S-AC04、S-AC05 |
| VS-10 · P0-16 在 09+10+14+15 后，17 在 16 后 | 不可变发布清单，准备完成再激活，事务固定版本。为 Platform 提供可恢复的运行时快照，回滚生成新版本并重验 Group 约束 | 未就绪、分发失败不混版。重复激活幂等，竞争只有一个成功。重启、管理离线、途中发布不破坏在途交易。无可信快照不开放，紧急停用不改历史。S-AC06 |
| VS-11、VS-12 · 配合 P0-18 | 同一决策服务支持草稿、正式比较和交易执行。按品牌、渠道、客户类型、金额区间返回资格、来源、版本和原因。提供审批链和发布状态供 FE-01B/05 消费 | 同输入确定性，金额上下界与冲突规则有负例。模拟不建单、不锁库、不扣款，资格命中不能生成审批事实。真实浏览器覆盖提交、独立审批、准备、激活与刷新 |
| VS-17、VS-18、VS-19 · P0-25 依赖 08+14+17+12+21+24 | 输入 Platform 的故障类型、来源、时效和操作范围，输出原因、政策版本与允许动作，供交易写入和追踪。明确严格确认、保存篮和无库存承诺的待确认申请 | 明确缺货、技术超时、未知和鉴权配置错误分开。过期快照不可用，拒绝不转成功，未知支付不能要求重付。检查 S-AC11、S-AC12 的可追溯性和脱敏 |

## 边界和交审

- P0-13 仅收口正在使用的后台入口，Commerce 不可用时 Admin 不得在本地另建成功订单，跨应用写库应拒绝。完整 P0-13 待 03、06、12、21、22、23 满足。P0-29 正式异常处理留 M，不提前建设。
- 用 JDK 17 分批运行 `./mvnw -B -ntp -pl services/admin-bff-service -am verify`、`./mvnw -B -ntp -pl platform/common-event -am verify` 和配置模块验证。逐项核对受影响的真实 HTTP/gRPC、MySQL、RabbitMQ 及搜索恢复。测试注入通过不代替实际 runtime 的授权及装配。
- 交审附每条受保护入口、允许/拒绝矩阵、事件游标变化、审批与发布引用。不能仅凭渠道过滤、前端隐藏按钮或旧候选已跑过就宣告通过。需要调整交易装配、SQL 号或前端会话时，在原串交给相应作者。

## 需求和验收直达

下表只索引本角色主责或协作的任务。点击编号查看原始文件、依赖和分项 AC。S 切片按上文范围执行，完整依赖保留。

| 原任务 | 工作项 | 对应需求 |
|---|---|---|
| [P0-04](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L417-L454) | 主体、授权关联与交易快照 | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-S-17、NFR-S-18 |
| [P0-05](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L516-L555) | 可信身份与防伪造Header | IR-018、NFR-T-8、NFR-T-17、NFR-P-2（平台管理）、NFR-P-4（平台管理） |
| [P0-06](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L628-L667) | 查询写入缓存异步隔离 | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-S-17、NFR-S-18 |
| [P0-10](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L979-L1019) | Inbox幂等与乱序投影 | NFR-T-14、NFR-T-7、NFR-T-16、NFR-T-18、OD-9、OD-31、IR-016 |
| [P0-13](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1128-L1171) | 消除Admin BFF交易双写 | NFR-T-19、NFR-P-1（平台管理）、OD-9、OD-37 |
| [P0-14](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1179-L1219) | 配置定义继承和Group硬约束 | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-P-6（平台管理）、NFR-M-1、CK-12、NFR-S-9 |
| [P0-15](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1227-L1267) | 可信审批与职责分离 | NFR-P-6（平台管理）、NFR-P-3（平台管理）、NFR-S-9、CK-12 |
| [P0-16](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1275-L1314) | 不可变发布与协调激活 | NFR-P-6（平台管理）、NFR-S-9、CK-12 |
| [P0-17](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1322-L1359) | 运行时固定版本与配置故障兜底 | NFR-P-6（平台管理）、NFR-S-9、NFR-T-18 |
| [P0-18](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1367-L1409) | 最小配置治理UI | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-P-6（平台管理）、NFR-M-1、CK-12 |
| [P0-25](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1704-L1742) | 按操作决策的连续性策略 | NFR-T-18、NFR-P-6（平台管理） |

## 工作方式与提交

- 以 [CORE.md](CORE.md) 的依赖表、主干顺序及 S-AC 为共同检查表。[原任务台账](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json) 保留 priority、requirements、files、depends_on 和全部 AC。[Version S](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/VERSION-S.md) 与 [执行准则](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/EXECUTION.md) 提供产品与技术约束。以本版分工和 main 为准，不沿用旧分支目标、旧 owner 或已验收状态。
- 各用自己的账号和副本。候选按 SHA 和路径提取并注明来源。禁止强推、覆盖其他人的工作或整支合入旧候选。
- 开工在原 Issue 留角色、基线 SHA、分支、写入路径、前置和下一验证。依赖请求写明接收角色、字段或失败样本、影响与并行项。每次可验证步骤更新状态、SHA、结果、阻塞及下一步。提交 PR 到 main，关联 VS/P0/AC、实测数量、失败与跳过、风险和回退。仅贴脱敏摘要，完整日志留本机。
- [仓库规则](../../../AGENTS.md) 适用。验证包含 `git diff --check`、JDK 17 下 `./mvnw clean compile -Dmaven.test.skip=true`、`make harness-check` 和本计划要求的有效测试。编译不计测试，核对报告中的实际执行数。风险高的改动要求独立复核精确 SHA，作者修冲突并复测，Core 负责终审、合并和合入后复验。不得直接推 main。
- 只做 CE 的 S0。无就绪任务时记录解锁条件，继续独立工作。重大契约、架构或业务变更先交决策。只用非生产合成数据，不使用客户凭据。禁止扩大到 OMS/SAP 实现、M 功能或生产部署。
