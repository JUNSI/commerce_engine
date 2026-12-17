# CE-Platform · 工程、交易写入、外部集成与支付开发计划

[CORE](CORE.md) · **PLATFORM** · [GOVERNANCE](GOVERNANCE.md) · [FRONTEND](FRONTEND.md)

2026-12-17 修订 · [上版计划](https://github.com/JUNSI/commerce_engine/blob/1235613700f4164388990a72d71563929c2494d1/docs/development/version-s/PLATFORM.md) · 本版更新同步规则和交审顺序，保留原范围、依赖及验收标准。

**2026-12-30 交付完整稳定的前端，2027-01-04 验收完整 Version S。** 仅覆盖产品开发与测试，以最新 `origin/main` 为准。

只延后尚未实现的五类工作，包括 Developer Portal 非核心扩展、非核心列表翻新、批量操作与复制配置、高级政策编辑与复杂模拟、额外 Adapter 与外部系统扩展。已实现能力保留并回归。构建修复、基础政策比较、独立审批、双 OMS、三渠道矩阵、受控 PSP 和故障恢复仍须交付。

**Astra A 从 Core 接管交易命令和服务端写入。** 本人负责从候选提取、实现、编写测试、修复及解决本分支冲突。Governance 复核安全、幂等和政策边界，Frontend 验证交易契约。Core 只审查、合并和复验。

## 直接启动

> 保留现有 Goal。先同步远端，按 [#1](https://github.com/JUNSI/commerce_engine/issues/1)、[#16](https://github.com/JUNSI/commerce_engine/issues/16) 和本人 PR 的最新状态恢复。优先配合 [#14](https://github.com/JUNSI/commerce_engine/pull/14) 复审，随后收口 [#18](https://github.com/JUNSI/commerce_engine/pull/18)、[#21](https://github.com/JUNSI/commerce_engine/pull/21)。等待期间推进根构建、旧入口回归及 [#36](https://github.com/JUNSI/commerce_engine/pull/36) 组合验证。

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

保留已有工程分支。后续按迁移、CI、装配、幂等、报价、支付逐项建 PR。常规工作 Medium / Standard。隔离、P0-07、P0-12、资金一致性使用 High，需人工切换时在开始核心实现前提示。按调用链读取 [旧检查点](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/CHECKPOINT.md) 和 [工程交接证据](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/PLATFORM-HANDOFF.md)。

## 近期顺序与交接

1. **12/18 前先解公共阻塞。** 保持 [#14](https://github.com/JUNSI/commerce_engine/pull/14) 已送审 HEAD，优先回复 Governance 对调用主体、路径、支付与默认拒绝的意见。[#37](https://github.com/JUNSI/commerce_engine/pull/37) 风控调用单列核准，未启用调用保持拒绝。[#14](https://github.com/JUNSI/commerce_engine/pull/14) 合入后立即同步受影响分支，先复跑 [#18](https://github.com/JUNSI/commerce_engine/pull/18) 的台账与依赖和 [#21](https://github.com/JUNSI/commerce_engine/pull/21) 的事件校验（64 个 Schema），两单均须重新通过授权生成。分别通知 Core。
2. **等待审核期间并行推进。** 按下表处理工程和交易阻塞。12/18 给 [#4](https://github.com/JUNSI/commerce_engine/issues/4) 登录、交易、错误及重试样例。12/22 支持选行及购物篮联验。12/25 验证报价、订单和原号回读。

| 顺序 | 工作 | 复验要求 |
|---|---|---|
| 工程 | [#11](https://github.com/JUNSI/commerce_engine/pull/11) → [#13](https://github.com/JUNSI/commerce_engine/pull/13)、[#17](https://github.com/JUNSI/commerce_engine/pull/17)、[#19](https://github.com/JUNSI/commerce_engine/pull/19) → [#20](https://github.com/JUNSI/commerce_engine/pull/20)、[#31](https://github.com/JUNSI/commerce_engine/pull/31) | 干净构建、根 Maven Test 和原 JaCoCo、真实 MySQL 升级与重启、RabbitMQ 拓扑、工程检查、Docker 装配与漂移检查。列出 [#31](https://github.com/JUNSI/commerce_engine/pull/31) 与单项 PR 的重合补丁，避免重复合并 |
| 真实交易 | [#16](https://github.com/JUNSI/commerce_engine/issues/16)、[#25](https://github.com/JUNSI/commerce_engine/pull/25) 与 [#28](https://github.com/JUNSI/commerce_engine/pull/28) 联验，[#27](https://github.com/JUNSI/commerce_engine/pull/27)、[#31](https://github.com/JUNSI/commerce_engine/pull/31) 旧入口及 [#38](https://github.com/JUNSI/commerce_engine/pull/38)、[#39](https://github.com/JUNSI/commerce_engine/pull/39) 新链路 | 按原依赖验证 HTTP/gRPC 下单、原号回读、跨协议同键和 100 并发只写一次，身份隔离、失败回滚。单列夹具、未启用入口和待验支付金额 |
| 解除前端阻塞 | [#36](https://github.com/JUNSI/commerce_engine/pull/36) 联验 [#38](https://github.com/JUNSI/commerce_engine/pull/38)、[#39](https://github.com/JUNSI/commerce_engine/pull/39)，向 [#35](https://github.com/JUNSI/commerce_engine/pull/35) 交契约 | 独立复核组合编译、完整归属、V40 主子行、报价与版本、部分结账余量、并发冲突和失败回滚。保留共享异常安全映射与原覆盖率 |
| 消息及 CI | [#26](https://github.com/JUNSI/commerce_engine/pull/26) 与 [#29](https://github.com/JUNSI/commerce_engine/pull/29)、[#3](https://github.com/JUNSI/commerce_engine/issues/3)，[#22](https://github.com/JUNSI/commerce_engine/pull/22)～[#24](https://github.com/JUNSI/commerce_engine/pull/24) | 核对现有批准是否覆盖当前 HEAD，补验重试绑定与消息边界。复跑 Frontend 修复后的真实构建与失败反例。密钥、依赖扫描按模块整改，保留原门禁 |

- **12/25～30** 先交受控 PSP 及回调，再完成两个 OMS 的授权切换、拒绝/超时/恢复。12/28 核对前端联调，不等待 12/30 才交接口。Platform 持久化订单、策略版本、商户、操作与外部结果，Governance 聚合查询并在服务端脱敏。
- **12/31～01/04** 复跑迁移、重启、幂等、支付未知、重投和故障恢复，交 Core 同一候选的三轮验收证据。

## 首个复现点 · main@acea2802

JDK 17、Maven 3.10.1 下，用隔离的依赖仓库复现。先核对四个 apps 的父 POM 解析。预装根父 POM 后，根构建中前 59 个模块编译成功，第 60 个 commerce-runtime 因缺少本仓库的 contracts-java 失败。根 [pom.xml](../../../pom.xml) 逐个列出 common 模块，却没有聚合 [platform/contracts-java](../../../platform/contracts-java/pom.xml)，该模块列在 [platform/pom.xml](../../../platform/pom.xml) 中。

在 #1 记录根构建与单独安装父 POM、contracts-java 后的结果差异。用没有预装任何项目 SNAPSHOT 的临时 Maven 本地仓库验证修复。要求从根目录执行标准构建可以解析全部运行时依赖，CI 也要复现。预装内部依赖只能用于诊断，不能据此关闭 P0-02/03。

## 先解除其他两人的阻塞

1. 在 #1 公布 JDK、Maven wrapper、容器启动方法及空库/升级的迁移清单。统一分配各应用 SQL 序号。登记 Commerce V1、V22、V23 和 Payment V1、V4 的内容差异。候选 `c7554361` 的 V27～V29 与 main 冲突，先查历史和校验和，再给未应用增量分配可用版本。严禁改写已应用迁移或把未知历史自动标为已建立基线。
2. 统一落根 `pom.xml`、`.github/workflows/`、`Makefile`、`scripts/ce_harness.py` 和跨域契约清单。对齐 main 既有校验与原 32 项文件格式，保留旧计划，独立验证迁移和任务依赖。API、Proto、事件由提供方提出最小差异，先让消费者确认，避免在公共文件并发写入。
3. 给 Governance 发事件创建事实、交易归属和标准库存结果，接收可信主体、授权与发布快照。和 Frontend 约定结账行引用、价格来源、报价有效性、命令键、原单号及错误恢复。先给版本化合成样例及负例，生产接线由本角色完成。未获批的公共字段不擅自新增。

## 执行顺序

| 工作包与前置 | 实施路径和交付 | PR 可验收条件 |
|---|---|---|
| MIG-02、MIG-03 · VS-01 · P0-01 → 02 → 03 | `platform/common-persistence`、`deploy/db-migrations`、`apps/*-runtime`、`deploy/docker-compose.e2e.yml`。先复现空缓存构建、Payment、Inventory、旧 Adapter 启动问题。检查 main 的 Nginx、端口和服务发现 | 真实 MySQL 空库、升级、重启、未知历史拒绝，金额/关联/行数不变。四应用五角色启动，API 不跑 Worker、Worker 不暴露前台写接口，依赖越界有真实断言 |
| VS-01 工程门禁 · P0-02 | 对比原 CI 和 main 的变更过滤。保留 Maven verify、迁移、事件、OpenAPI、Proto、前端、依赖及安全扫描。分开记录历史告警与新增问题 | main PR 命中相关作业，反例能令错误 schema、重复版本、类型错误、合成测试密钥检查失败。排除零测试或只检查容器存活的假通过。禁用真实凭据与历史重写 |
| MIG-04、MIG-08 · VS-02、VS-03 · P0-04/05/06 | 接 Governance 的身份与范围。负责 `apps/commerce-runtime` 的交易装配（身份校验类由 Governance 维护）、`services/order-service`、Payment 与旧 HTTP/gRPC 调用方。验明 `SellingScopeAssignments`、`CheckoutCustomerAssignment`、`OutboxCreationFactsProvider` 的正式绑定 | 生产配置能启动且不依赖测试 fixture。两协议下单后按原单号回读，跨范围、无身份、空范围均拒绝。Payment 和 Commerce 分别证明同线程 A→B→无身份→A 不串数据 |
| MIG-07 · VS-04 · P0-09 依赖 01+04 | `platform/common-event` 的 outbox、relay 及创建事实。对 Governance 发布去重所需稳定标识和聚合版本 | 订单与事件同事务。实际 RabbitMQ 覆盖 NACK、不可路由、网络中断、发送后崩溃、双 relay 和租约接管。重投同 ID，事实从持久记录恢复。给 P0-10 提供重投证据 |
| MIG-08、MIG-09 · VS-04 · P0-07 依赖 04+05+06 | `platform/common-web` 与 Commerce 命令层共享幂等语义。核实服务入口与后台调度重试。先复现原 `OrderIntegrationTest.shouldEnforceIdempotency` | 100 同键同内容并发仅一次业务效果，异内容冲突，不同 tenant 独立。提交后响应前中止可回读，UNKNOWN 不删除重做。复跑原回归，不删断言 |
| VS-07 · 对接 VS-05、VS-06、VS-08 · P0-12 依赖 07+09+11 | 接 Frontend 的篮和样例。替换 `CheckoutOrderEndpoint`、`QuotedOrderWrites` 占位路径。价格仅由标记的可信提供方确定，核对报价、订单明细、金额及币种。Commerce 唯一写入并给前端真实 ID | 过期保留篮，篡改金额无效，拒绝持久化，REVIEW 或 RPC 失败不能放行。重复提交/刷新读回原单。核实落库和事件后才返回成功。S-AC07、S-AC08 |
| VS-13、VS-15 · 为 VS-14 供数 · P0-08 在 03+04 后，24 在 04+06+08+10 后 | `adapters/adapter-framework`、`apps/integration-runtime`、`services/inventory-service`。按授权绑定 OMS A/B，输出标准状态、货权、节点、时间、版本、有效期和模拟标志 | 同 SKU 不串货权，拒绝、超时、鉴权错误、未知、未配置可区分，慢连接隔离。非生产模拟走真实映射和记录，生产不能装载。交 FE-04 真实查询。S-AC10 |
| VS-16 · P0-21 依赖 07+08+12+17，22 依赖 09+10+21 | `apps/payment-runtime`、`services/payment-service`。Payment 独占 PSP、密钥和回调，引用报价、币种、金额与原商户。接入一个受控非生产 PSP | 同命令一意图，验签，错商户/金额/伪造拒绝，重复乱序和查询竞争仅一次记账，UNKNOWN 先查原支付，失败不覆盖成功。状态与事件同事务。S-AC09 |
| VS-17、VS-18、VS-19 · P0-25/28/30 切片 | 给 Governance 提供事实，消费其决策。Commerce 保存待确认申请，保留原引用并给 Frontend 真实恢复入口。关联报价、发布、外部结果、时间线 | 明确拒绝不走超时兜底。写入失败不得返回已接收。恢复后按原引用重查，敏感值不出日志。S-AC11、S-AC12 |

## 候选与验证

- 逐段比对 [旧入口候选](https://github.com/JUNSI/commerce_engine/tree/44a9cb2152ecfdbee698c303621de48b2b4705b5)、[交易候选](https://github.com/JUNSI/commerce_engine/tree/c7554361508a67803a7fb24e6f5802f99b9ca164)、[风控候选](https://github.com/JUNSI/commerce_engine/tree/93e3d2e07fbfd0bac8364c7d295eadae988cb75f)。先检查入口、契约和迁移归属，再取最小差异。旧演练、测试专用绑定和整条备份禁止启用。
- JDK 17 下从 `./mvnw -B -ntp -pl services/order-service -am verify` 和受影响的 runtime、Payment、Adapter 模块开始。检查 Surefire/Failsafe XML 内原用例名及跳过数。工程改动验证干净环境，数据库、消息及并发用真实容器。W1 与交易汇合时交完整 reactor 回归及服务启动/重启证据。
- P0-13/19/20/31 仅验证 S 的唯一写入、真实动作、安全重试及应用边界。退款、共享风险额度、完整编排补偿和自动核销留 M。缺必要前置时暂停受影响入口并记录，禁止提前完成父项。

## 需求和验收直达

下表只索引本角色主责或协作的任务。点击编号查看原始文件、依赖和分项 AC。S 切片按上文范围执行，完整依赖保留。

| 原任务 | 工作项 | 对应需求 |
|---|---|---|
| [P0-01](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L8-L41) | 统一数据库迁移入口，解决版本冲突 | NFR-T-20、NFR-I-3、NFR-I-7 |
| [P0-02](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L124-L160) | 有效 CI 质量门禁 | NFR-T-20、NFR-S-3 |
| [P0-03](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L306-L341) | 四应用五角色装配骨架 | NFR-T-19 |
| [P0-04](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L417-L454) | 主体、授权关联与交易快照 | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-S-17、NFR-S-18 |
| [P0-05](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L516-L555) | 可信身份与防伪造Header | IR-018、NFR-T-8、NFR-T-17、NFR-P-2（平台管理）、NFR-P-4（平台管理） |
| [P0-06](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L628-L667) | 查询写入缓存异步隔离 | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-S-17、NFR-S-18 |
| [P0-07](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L675-L715) | 统一请求和命令幂等 | CK-1、CK-2、IR-001、NFR-T-18 |
| [P0-08](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L723-L766) | 类型化连接器结果与故障分类 | IR-000、NFR-T-1、NFR-T-2、NFR-T-5、NFR-T-6、NFR-T-10、NFR-T-11、NFR-T-12、NFR-T-15 |
| [P0-09](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L841-L880) | 可靠Outbox发布 | NFR-T-14、NFR-T-7、NFR-T-16、NFR-T-18 |
| [P0-12](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1075-L1120) | 可信报价与订单写入 | CK-1、CK-2、RB-6、RB-10、RB-11、PM-4、OD-9、OD-37 |
| [P0-19](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1417-L1456) | 可恢复Worker状态机 | NFR-P-6（平台管理）、NFR-T-18 |
| [P0-20](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1464-L1505) | 真实动作与补偿 | NFR-P-6（平台管理）、NFR-T-18 |
| [P0-21](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1513-L1552) | 支付创建路由查询 | CK-14、FT-1、IR-005 |
| [P0-22](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1560-L1598) | 回调核验与支付收敛 | CK-14、FT-1、IR-005 |
| [P0-24](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1654-L1696) | OMS库存接口和可售投影 | IV-1、IV-3、IV-9、IV-10、IR-015 |
| [P0-25](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1704-L1742) | 按操作决策的连续性策略 | NFR-T-18、NFR-P-6（平台管理） |
| [P0-30](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1941-L1981) | 业务连续性指标追踪告警 | NFR-T-7、NFR-T-9、NFR-T-16、NFR-T-18、NFR-O-1 |
| [P0-31](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1989-L2033) | 目标部署和数据库权限 | NFR-T-19、NFR-I-3、NFR-I-4、NFR-I-7 |

## 工作方式与提交

- 以 [CORE.md](CORE.md) 的依赖表、主干顺序及 S-AC 为共同检查表。[原任务台账](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json) 保留 priority、requirements、files、depends_on 和全部 AC。[Version S](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/VERSION-S.md) 与 [执行准则](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/EXECUTION.md) 提供产品与技术约束。以本版分工和 main 为准，不沿用旧分支目标、旧 owner 或已验收状态。
- 各用自己的账号和副本。候选按 SHA 和路径提取并注明来源。禁止强推、覆盖其他人的工作或整支合入旧候选。
- 开工在原 Issue 留角色、基线 SHA、分支、写入路径、前置和下一验证。依赖请求写明接收角色、字段或失败样本、影响与并行项。每次可验证步骤更新状态、SHA、结果、阻塞及下一步。提交 PR 到 main，关联 VS/P0/AC、实测数量、失败与跳过、风险和回退。仅贴脱敏摘要，完整日志留本机。
- [仓库规则](../../../AGENTS.md) 适用。验证包含 `git diff --check`、JDK 17 下 `./mvnw clean compile -Dmaven.test.skip=true`、`make harness-check` 和本计划要求的有效测试。编译不计测试，核对报告中的实际执行数。风险高的改动要求独立复核精确 SHA，作者修冲突并复测，Core 负责终审、合并和合入后复验。不得直接推 main。
- 只做 CE 的 S0。无就绪任务时记录解锁条件，继续独立工作。重大契约、架构或业务变更先交决策。只用非生产合成数据，不使用客户凭据。禁止扩大到 OMS/SAP 实现、M 功能或生产部署。
