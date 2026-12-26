# CE-Governance · 身份隔离、治理、Inbox 与政策开发计划

[CORE](CORE.md) · [PLATFORM](PLATFORM.md) · **GOVERNANCE** · [FRONTEND](FRONTEND.md)

2026-12-26 冻结版 · [总入口](../README.md) · [Goal 与整合顺序](../EXECUTION.md#候选整合) · [上版计划](https://github.com/JUNSI/commerce_engine/blob/819859ff80ba5404314167a4277fd35906a1fa23/docs/development/version-s/GOVERNANCE.md)

**立即冻结非必要开发。** 仅补[八个场景与七组页面](../VERSION-S.md#冻结范围)的启动、接入、关键缺陷及验收。S1 和外围扩展暂停。下文保留旧候选与 P0 的依赖及验收要求，禁止重开已被替代的工作。

[交付节点](../VERSION-S.md#交付节点)为 12/30 真实前端，1/4 同一最终 main SHA 连续三轮 S-AC01～12。保留部分结账、双 OMS、原始依赖与安全门禁。

**Astra B 接管原 Core 的公共身份、Admin BFF、Inbox 消费和搜索恢复。** 本人负责代码、测试、冲突与缺陷修复。Platform 复核事件、事务和发布安全，Frontend 以授权用户执行消费端回归。Core 终审、合并及复验。

## 直接启动

从 [#2](https://github.com/JUNSI/commerce_engine/issues/2)、[#3](https://github.com/JUNSI/commerce_engine/issues/3)、[#16](https://github.com/JUNSI/commerce_engine/issues/16) 恢复。优先独立复核 #31 工程与安全边界，暂停新增治理模型和扩展审批能力。

1. **12/26～27** 交付 Admin BFF、授权工作空间与测试身份。与 Platform 验证完整主体和同号隔离，给 Frontend 登录、切换、迟到响应、直访与权限拒绝样例。复核 #32 的会话和审批。
2. **12/28～29** 对齐 #31、#12、#40 组合的旧 gRPC 测试与事务接线。保留旧写入口拒绝。接入 #44/#47，限一套支付资格政策和固定独立审批链，验证发布、旧单固定与新版本回滚。接 #50 及真实故障事实，提供允许动作和脱敏追踪。
3. **12/30～1/4** 优先验证 S-AC01～06、11～12。#29/#30 复用已有证据，受影响部分补真实并发、回滚重试及搜索恢复，保留完整 P0-10 门禁。角色与工作负载夹具单列，不计实际授权通过。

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

## 协作

[#7](https://github.com/JUNSI/commerce_engine/pull/7)、[#8](https://github.com/JUNSI/commerce_engine/pull/8)、[#9](https://github.com/JUNSI/commerce_engine/pull/9) 与 #16 联验。按真实差异对照 #32、#33，给 #4 交服务端访问范围与拒绝样例。已合入的 #14 作为授权回归基线。

## 先核对候选和接口

1. [#6](https://github.com/JUNSI/commerce_engine/pull/6) 的 `30d4eb71` 已在 [Admin 消费者候选](https://github.com/JUNSI/commerce_engine/tree/daf57079775787e874228fb9999e975ad8af934a) 的提交链内。逐段比对 `DataPermissionService`、`PermissionInterceptor`、`ReviewModeController`、列表导出、同步/对账、CallLog、AdapterProxy、CrmProxy。核对 #5 最新已交 SHA 和未完成路径。沿用替代 PR #7，按功能补充后续差异，保留旧评论和测试来源。无需重放同一提交。
2. 给 Platform 一页可信主体与交易范围约定，明确身份来源、允许的主体关联、缺范围处理、事件的稳定去重及版本语义。Platform 负责编写 Commerce/Payment 生产装配，Governance 负责公共校验及 Management。给 Frontend 两个 Maison 的授权/拒绝样例、工作空间切换与审批状态。公共 Proto、OpenAPI、事件清单由 Platform 统一落文件。
3. [#3](https://github.com/JUNSI/commerce_engine/issues/3) 的 FE-01A 仅保留原编号。Governance 独占 P0-10 AC1/2 测试补缺、生产逻辑、AC3 搜索恢复和证据汇总。沿用 #29 和已交接的 89c49023，不要求 Frontend 重提。Platform 交 Outbox、真实 broker 事实和独立审核，Core 复验。

## 本轮交付

日程见[当前节点](../VERSION-S.md#交付节点)。按以下原工作包查依赖与验收，独立扩展暂停。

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
| [P0-04](../p0-tasks.json#L121-L160) | 主体、授权关联与交易快照 | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-S-17、NFR-S-18 |
| [P0-05](../p0-tasks.json#L161-L202) | 可信身份与防伪造Header | IR-018、NFR-T-8、NFR-T-17、NFR-P-2（平台管理）、NFR-P-4（平台管理） |
| [P0-06](../p0-tasks.json#L203-L244) | 查询写入缓存异步隔离 | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-S-17、NFR-S-18 |
| [P0-10](../p0-tasks.json#L376-L418) | Inbox幂等与乱序投影 | NFR-T-14、NFR-T-7、NFR-T-16、NFR-T-18、OD-9、OD-31、IR-016 |
| [P0-13](../p0-tasks.json#L510-L555) | 消除Admin BFF交易双写 | NFR-T-19、NFR-P-1（平台管理）、OD-9、OD-37 |
| [P0-14](../p0-tasks.json#L556-L598) | 配置定义继承和Group硬约束 | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-P-6（平台管理）、NFR-M-1、CK-12、NFR-S-9 |
| [P0-15](../p0-tasks.json#L599-L641) | 可信审批与职责分离 | NFR-P-6（平台管理）、NFR-P-3（平台管理）、NFR-S-9、CK-12 |
| [P0-16](../p0-tasks.json#L642-L683) | 不可变发布与协调激活 | NFR-P-6（平台管理）、NFR-S-9、CK-12 |
| [P0-17](../p0-tasks.json#L684-L723) | 运行时固定版本与配置故障兜底 | NFR-P-6（平台管理）、NFR-S-9、NFR-T-18 |
| [P0-18](../p0-tasks.json#L724-L768) | 最小配置治理UI | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-P-6（平台管理）、NFR-M-1、CK-12 |
| [P0-25](../p0-tasks.json#L1026-L1066) | 按操作决策的连续性策略 | NFR-T-18、NFR-P-6（平台管理） |

## 工作方式与提交

- 以 [CORE.md](CORE.md) 的依赖表、主干顺序及 S-AC 为共同检查表。[原任务台账](../p0-tasks.json) 保留 priority、requirements、files、depends_on 和全部 AC。[Version S](../VERSION-S.md) 与 [执行准则](../EXECUTION.md) 提供产品与技术约束。以本版分工和 main 为准，不沿用旧分支目标、旧 owner 或已验收状态。
- 各用自己的账号和副本。候选按 SHA 和路径提取并注明来源。禁止强推、覆盖其他人的工作或整支合入旧候选。
- 开工在原 Issue 留角色、基线 SHA、分支、写入路径、前置和下一验证。依赖请求写明接收角色、字段或失败样本、影响与并行项。每次可验证步骤更新状态、SHA、结果、阻塞及下一步。提交 PR 到 main，关联 VS/P0/AC、实测数量、失败与跳过、风险和回退。仅贴脱敏摘要，完整日志留本机。
- [仓库规则](../../../AGENTS.md) 适用。验证包含 `git diff --check`、JDK 17 下 `./mvnw clean compile -Dmaven.test.skip=true`、`make harness-check` 和本计划要求的有效测试。编译不计测试，核对报告中的实际执行数。风险高的改动要求独立复核精确 SHA，作者修冲突并复测，Core 负责终审、合并和合入后复验。不得直接推 main。
- 只做 CE 的 S0。无就绪任务时记录解锁条件，继续独立工作。重大契约、架构或业务变更先交决策。只用非生产合成数据，不使用客户凭据。禁止扩大到 OMS/SAP 实现、M 功能或生产部署。
