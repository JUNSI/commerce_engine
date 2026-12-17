# CE-Core · main 审核、合并与验收计划

**CORE** · [PLATFORM](PLATFORM.md) · [GOVERNANCE](GOVERNANCE.md) · [FRONTEND](FRONTEND.md)

2026-12-17 修订 · [上版计划](https://github.com/JUNSI/commerce_engine/blob/1235613700f4164388990a72d71563929c2494d1/docs/development/version-s/CORE.md) · 本版更新同步规则和交审顺序，保留原范围、依赖及验收标准。

**2026-12-30 交付完整稳定的前端，2027-01-04 验收完整 Version S。** 仅覆盖产品开发与测试，以最新 `origin/main` 为准。

只延后尚未实现的五类工作，包括 Developer Portal 非核心扩展、非核心列表翻新、批量操作与复制配置、高级政策编辑与复杂模拟、额外 Adapter 与外部系统扩展。已实现能力保留并回归。构建修复、基础政策比较、独立审批、双 OMS、三渠道矩阵、受控 PSP 和故障恢复仍须交付。

**Core 不承担功能开发、生产接线、测试代码、修复、解冲突或候选移植。** 三位作者从 main 建分支并交付可验证的 PR。Core 负责独立审查、复跑、按权限合并和记录验收结果。发现缺口，退给表中作者修正。Core 自己曾参与编写的候选必须由其他独立人员审核后才可合入。

## 直接启动

> 保留现有 Goal。先同步远端并看 [#5](https://github.com/JUNSI/commerce_engine/issues/5)，优先收口积压 PR。先复核 [#14](https://github.com/JUNSI/commerce_engine/pull/14)，再处理 [#18](https://github.com/JUNSI/commerce_engine/pull/18)、[#21](https://github.com/JUNSI/commerce_engine/pull/21)。并行审核其他就绪项，达标即合并，保留原 P0 和 S-AC 门禁。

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

上游合入后、改公共契约或数据库前、按审核意见修订和转交审核前，重新核对上述差异。合并前再次核实目标为 main、最新 base、获批 HEAD 和拟合入差异。只在隔离目录按精确 SHA 复验，保留其他工作区。若 main 有影响，通知作者同步并复跑。仅文档变化且与任务无关时保留当前 HEAD。

**每单达标即合并，不等整个 W1。** 前置满足、非 Draft、最新提交已获所需批准、适用检查实际通过且 Core 终审通过后，按该 HEAD 合并。未运行、零测试或仅显示 CLEAN 均不算通过。合后核对远端 SHA、复验消费者并更新 [#5](https://github.com/JUNSI/commerce_engine/issues/5)。阻塞只暂停相关下游，记录责任人和解锁条件，继续其他就绪项。保留 W1 全量回归。

## 执行依据

- 这四份计划是 main 的角色和执行顺序版本。旧 [8 项清单](../tasks.json) 和 [前端方案](../FE-00_FE-06_Detailed_Plan.md) 保留历史。旧分支分工、提交目标和通过状态不直接沿用。
- [32 项 P0 原始任务、需求号、依赖、文件与 AC](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json) 决定整项是否完成。[Version S](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/VERSION-S.md) 决定 S0 深度和 S-AC01～12。[工程准则及 D-01～14 已确认部分](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/EXECUTION.md)、[UX](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/admin-console/UX.md) 和 [旧检查点](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/CHECKPOINT.md) 固定在 `fd5d7d9c`。只读取当前任务段落。
- 只实现 CE。OMS 负责分配和履约，SAP 负责企业记录，模拟仅在非生产的外部调用边界生效。Commerce API 和 Worker 共域，Payment 独占 PSP，Integration 管其他外部传输，Management 管治理与聚合。保留四应用五角色。Group 控制技术和资源边界，Maison 控制授权内商业规则。默认拒绝，禁止假成功。
- [main 决策记录](../DECISIONS.md) 中的兼容窗口、渐进校验不能放宽已确认的权限门禁。先核对活跃调用方和公共契约。遇到无法兼容的核心决策、重大契约或数据模型变更，列出差异、受影响调用方和选项，交 Tech Lead 与产品负责人裁决，继续独立任务。

## 首轮分工与交接

| 开发作者 | 立即开始 | 从旧 Core 承接的代码责任 | 交接对象 |
|---|---|---|---|
| [Platform](PLATFORM.md) · Astra A · [#1](https://github.com/JUNSI/commerce_engine/issues/1) | main 启动、迁移与有效 CI | 交易入口、命令幂等、报价、订单、Outbox、Payment、Integration、连续性执行及交易追踪事实 | 给其他两人版本号、交易/支付/连接契约和故障样本 |
| [Governance](GOVERNANCE.md) · Astra B · [#2](https://github.com/JUNSI/commerce_engine/issues/2)、[#3](https://github.com/JUNSI/commerce_engine/issues/3) | 身份、Admin 和 Inbox 测试 | 归属与鉴权、隔离收口、Admin 读写、Inbox 全部实现与测试、搜索投影、追踪聚合和脱敏、审批发布、政策与允许动作 | 给 Platform 已验证的身份和策略接口，给 Frontend 授权与决策样例 |
| [Frontend](FRONTEND.md) · 原同事 · [#4](https://github.com/JUNSI/commerce_engine/issues/4) | 恢复前端构建，优先办理交易和 Console 联调 | 合成业务数据初始化、Commerce 购物篮及拆分、共享前端路由/会话/API、销售界面和浏览器验收 | 给 Platform 可结账行及并发测试，给 Governance 权限/会话回归 |

所有 SQL 版本、根 POM、工作流、公共 OpenAPI/Proto 与事件清单由 Platform 单人落文件，业务字段由提供方提出，消费者确认后再改。领域 SQL 由对应作者按已登记的应用和版本提交。Governance 独占公共身份与 Inbox，Frontend 独占 Console 和篮领域，Platform 独占订单写入与 Outbox。共享测试文件先在 Issue 确认唯一作者。每个交付只有一名代码作者，跨域联调分开交 PR。Platform 排定版本后，Governance 先交身份范围，Frontend 再交可结账行，Platform 最后接报价订单。遇到接口争议由提供方在原 Issue 给出方案和负例，Core 在审核中检查结果。

## 集成顺序和放行条件

MIG 是迁移索引，沿用 P0、VS、FE 和原 AC。顺序表示依赖，不要求同时等待。未就绪可并行做契约样本、负例和组件，禁止把预研算作集成。

| 检查点 | 可并行项与收口顺序 | Core 必查证据 |
|---|---|---|
| 首批 · MIG-01、MIG-02、MIG-03、MIG-05、MIG-06 | 四份计划落地。Platform 复验工程基础，Governance 盘点身份与 Admin，Frontend 先修构建和关键浏览器回归。Platform 对齐原台账校验，旧计划保留 | main 上可复现的基线、差异来源、真实启动及失败列表。禁止用旧分支绿灯代替 |
| W1 · VS-01～04 · MIG-04～09 | 01 → 02 → 03，01 → 04，03+04 → 05，04+05 → 06，06 后收口 07。08 依赖 03+04，09 依赖 01+04，10 依赖 09 可并行 | 四应用五角色、MySQL 升级、同线程隔离、旧下单回归、100 并发、RabbitMQ 重投、搜索恢复。W1 原始范围为 P0-01～04，适用的启动和交易回归单独举证，05～10 按本次顺序推进，不改原 Wave |
| M1.0 · VS-05～08 | Frontend 交合成数据和 11，Platform 按 07+09+11 交 12，Frontend 接真实交易页 | 注册客户部分结账，报价到订单、原单回读、刷新和重试。重复请求只有一次效果 |
| 治理 · VS-09～12 | Governance 在 04+06 后推进 14、15，09+10+14+15 后交 16，再到 17。Frontend 基于 14～17 交 18 | 真实提交、独立审批、激活、回滚、旧交易版本保持，管理离线仍可安全执行 |
| 集成支付 · VS-13～16 | Platform 在 04+06+08+10 后交 24，07+08+12+17 后交 21，09+10+21 后交 22。Frontend 接全景 | 双 OMS 映射、Payment 独占、错误与未知结果均无假成功 |
| 连续性 · VS-17～19 | 08+14+17+12+21+24 → 25。Governance 给决策和脱敏查询，Platform 持久化与追踪，Frontend 保留输入和允许操作 | 用原引用恢复，不无依据承诺库存，不把 UNKNOWN 当失败重做 |
| 后台和退出 · VS-20～24 | Console 可提前准备，按真实接口逐项集成。Frontend 交 VS-23，Core 复验 VS-24 | 同一 main SHA 连续三轮完整通过下表，各轮只用可重放初始化，不手改数据库 |

## 两次交付与积压 PR

从 [main 待审队列](https://github.com/JUNSI/commerce_engine/pulls?q=is%3Apr+is%3Aopen+base%3Amain) 获取实际状态。以下为审核优先级，独立项可并行。相互依赖的 PR 由作者提供精确组合及差异，Core 复跑后按依赖逐项合入。预览分支仅用于验证。

| 优先级 | 处理范围 | 放行前核对 |
|---|---|---|
| 首先 | [#14](https://github.com/JUNSI/commerce_engine/pull/14) 授权生成 | Governance 正式复核最新 HEAD。核准主体、方法、路径、默认拒绝与支付边界。Platform 说明未启用路径。旧版评论不能代替批准 |
| [#14](https://github.com/JUNSI/commerce_engine/pull/14) 合入后首批 | [#18](https://github.com/JUNSI/commerce_engine/pull/18) 台账、[#21](https://github.com/JUNSI/commerce_engine/pull/21) 事件契约 | 作者同步 main，复跑授权生成、台账和 64 个 Schema 的适用检查。分别交审 |
| 工程并行 | [#11](https://github.com/JUNSI/commerce_engine/pull/11) → [#13](https://github.com/JUNSI/commerce_engine/pull/13)、[#17](https://github.com/JUNSI/commerce_engine/pull/17)、[#19](https://github.com/JUNSI/commerce_engine/pull/19) → [#20](https://github.com/JUNSI/commerce_engine/pull/20)、[#31](https://github.com/JUNSI/commerce_engine/pull/31) | 空缓存构建、原覆盖率、真实迁移与 RabbitMQ、四应用五角色和根回归。逐项比对 [#31](https://github.com/JUNSI/commerce_engine/pull/31)，已合入补丁只计一次 |
| 前端并行 | [#22](https://github.com/JUNSI/commerce_engine/pull/22) 配套独立构建修复 → [#36](https://github.com/JUNSI/commerce_engine/pull/36) 编译与交易 → [#32](https://github.com/JUNSI/commerce_engine/pull/32)、[#33](https://github.com/JUNSI/commerce_engine/pull/33)、[#34](https://github.com/JUNSI/commerce_engine/pull/34) → [#35](https://github.com/JUNSI/commerce_engine/pull/35) | 五单已转 main，确认工作流实际执行。[#36](https://github.com/JUNSI/commerce_engine/pull/36) 联验 [#38](https://github.com/JUNSI/commerce_engine/pull/38)、[#39](https://github.com/JUNSI/commerce_engine/pull/39)，Platform 复核。Governance 复核审批和会话。共享文件逐单同步，见 [前端计划](FRONTEND.md) |
| 身份与交易 | [#7](https://github.com/JUNSI/commerce_engine/pull/7)、[#8](https://github.com/JUNSI/commerce_engine/pull/8)、[#16](https://github.com/JUNSI/commerce_engine/issues/16)、[#25](https://github.com/JUNSI/commerce_engine/pull/25)、[#28](https://github.com/JUNSI/commerce_engine/pull/28) → [#27](https://github.com/JUNSI/commerce_engine/pull/27)、[#37](https://github.com/JUNSI/commerce_engine/pull/37)、[#38](https://github.com/JUNSI/commerce_engine/pull/38)、[#39](https://github.com/JUNSI/commerce_engine/pull/39) | 先 P0-06 后 P0-07。核对旧入口及可信新链路的 HTTP/gRPC 下单、同键重放、原号回读、隔离与回滚，区分夹具和真实接线 |
| 消息与治理 | [#26](https://github.com/JUNSI/commerce_engine/pull/26) → [#29](https://github.com/JUNSI/commerce_engine/pull/29) → [#30](https://github.com/JUNSI/commerce_engine/pull/30)，另核 [#9](https://github.com/JUNSI/commerce_engine/pull/9)、[#15](https://github.com/JUNSI/commerce_engine/pull/15)、[#10](https://github.com/JUNSI/commerce_engine/pull/10)、[#12](https://github.com/JUNSI/commerce_engine/pull/12)、[#40](https://github.com/JUNSI/commerce_engine/pull/40) | 先 P0-09 后 P0-10。核对组合是否变化、真实搜索恢复、发布与回滚。去重重叠增量，按原 P0 依赖验收 |
| 安全并行 | [#23](https://github.com/JUNSI/commerce_engine/pull/23)、[#24](https://github.com/JUNSI/commerce_engine/pull/24) | 分类记录历史和新增告警，保留扫描失败与整改责任人，不绕过门禁 |

**阶段出口**

- **12/18** 核对首批工程 PR、前端可复现构建和首个浏览器结果。**12/20** 验工作区隔离，**12/22** 验合成数据与选行。**12/25** 验证注册客户选行、报价、下单、同键重试和原单回读。**12/28** 核对治理、支付、追踪及 OMS 故障联调，冻结新增功能，优先修缺陷。
- **12/30** 在 [#4](https://github.com/JUNSI/commerce_engine/issues/4) 验前端。按 FRONTEND.md 的检查表逐页记录实联、仅组件、失败或未执行。核心流程可操作，无阻断或严重缺陷。仅样本通过不能记实联，关键路径缺失就列为未达标。
- **12/31～01/04** 只做集成、修复、回归。对同一最终 main SHA 用可重复初始化连续跑三轮 S-AC01～12，覆盖真实 CE 与明确标记的外部模拟。任何失败修复后重新计轮，记录结果到 [#5](https://github.com/JUNSI/commerce_engine/issues/5)。不以 S0 通过关闭 P0-32。
- 任一检查点落后，在 #5 列出阻塞、责任人、最早复验时间及影响。除已批准的五类外，新增缩减须用户决定。

## PR、验收与恢复

1. [#5](https://github.com/JUNSI/commerce_engine/issues/5) 汇总进度。每个工作包在原 Issue 记录角色、来源 SHA、main 基线、写入路径、依赖、分支和下一验收。新领域工作可单开关联 Issue。角色名用于账号未映射时。恢复先核对评论、Git 差异、现存报告及进程。只重跑受变更影响的检查，保留集成门禁。
2. 只审基于最新可比 main 的小 PR。现有 [#6](https://github.com/JUNSI/commerce_engine/pull/6) 指向 dev-juli，保留历史。Governance 从 `30d4eb71` 和包含它的 `daf57079` 提取有效增量，提供替代 PR 与差异清单。原提交不重复引入。禁止整支合入、直接换目标带入无关历史或强推。
3. 按 D-13 分级。文档走差异与链接校验，功能走构建、单测、相关回归，契约和存储走消费者、真实设施及负例。交易、身份、共享架构等高风险变更由未参与实现的同行复核精确 SHA，再由 Core 终审。Platform 与 Governance 互审，交易篮由 Platform 审，审批界面由 Governance 审。作者有重叠时改请另一位合适的独立审核人。
4. 核验目标分支、实际合并结果的差异、每项检查的发现数/通过数/失败数/跳过数、风险和回退。作者修复冲突或检查失败。若 HEAD 改变，重审新增差异和受影响门禁。要求遵守 [AGENTS.md](../../../AGENTS.md)，检查 `./mvnw clean compile -Dmaven.test.skip=true`、`make harness-check` 和适用的 `./mvnw -B -ntp verify`、扫描、契约及浏览器报告。编译不证明测试通过。跳过、零断言、仅容器存活或被吞掉的错误不得记通过。
5. 只有 Core 按仓库权限和审核规则合并已批准的 PR 到 main。禁止绕过保护。缺权限时标记待维护者合并并附证据。合入后核对远端 SHA，复跑受影响模块和消费者，波次执行完整回归。失败停止受影响的下游，作者提交修复或回退 PR，Core 复核。不改生产、不外传代码与原始日志。
6. 每次可验证步骤在原 Issue/PR 追加一行，格式为 `VS / P0-AC | 状态 | base → head → main SHA | 测试与脱敏证据 | 阻塞及责任人 | 下一步`。状态用待开发、可执行、开发中、阻塞、已验证、已合入、已复验、待人工验收。集成、启用和整项验收分别记。需要人工决策时写问题、影响与推荐方案。高风险业务缺口禁止临时放宽。

## 逐项核对表

P 为 Platform，G 为 Governance，F 为 Frontend，C 为 Core。任务编号直达原需求编号、模块和逐条验收标准。主责人负责汇集其他作者的接口和测试证据。C 只负责最终验证。原始需求编号及全部 AC 见上方固定台账。依赖列省略 P0 前缀。以下是验收清单，无进度推断。

| 任务 | 验收对象 | 主责 | 前置 | S0 范围 |
|---|---|---|---|---|
| [P0-01](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L8-L41) | 统一数据库迁移入口，解决版本冲突 | P | 无 | 基础迁移复验 |
| [P0-02](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L124-L160) | 有效 CI 质量门禁 | P | 01 | 基础迁移复验 |
| [P0-03](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L306-L341) | 四应用五角色装配骨架 | P | 01、02 | 基础迁移复验 |
| [P0-04](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L417-L454) | 主体、授权关联与交易快照 | G | 01 | 基础迁移复验 |
| [P0-05](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L516-L555) | 可信身份与防伪造Header | G | 03、04 | 基础迁移复验 |
| [P0-06](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L628-L667) | 查询写入缓存异步隔离 | G | 04、05 | 完整 AC |
| [P0-07](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L675-L715) | 统一请求和命令幂等 | P | 04、05、06 | 完整 AC |
| [P0-08](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L723-L766) | 类型化连接器结果与故障分类 | P | 03、04 | 基础迁移复验 |
| [P0-09](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L841-L880) | 可靠Outbox发布 | P | 01、04 | 基础迁移复验 |
| [P0-10](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L979-L1019) | Inbox幂等与乱序投影 | G | 09 | 完整 AC |
| [P0-11](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1027-L1067) | 购物车拆分与完整数据 | F | 04、06、07 | 完整 AC |
| [P0-12](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1075-L1120) | 可信报价与订单写入 | P | 07、09、11 | 完整 AC |
| [P0-13](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1128-L1171) | 消除Admin BFF交易双写 | G | 03、06、12、21、22、23 | 仅 S 切片 |
| [P0-14](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1179-L1219) | 配置定义继承和Group硬约束 | G | 04、06 | 完整 AC |
| [P0-15](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1227-L1267) | 可信审批与职责分离 | G | 05、06、14 | 完整 AC |
| [P0-16](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1275-L1314) | 不可变发布与协调激活 | G | 09、10、14、15 | 完整 AC |
| [P0-17](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1322-L1359) | 运行时固定版本与配置故障兜底 | G | 16 | 完整 AC |
| [P0-18](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1367-L1409) | 最小配置治理UI | F | 14、15、16、17 | 完整 AC |
| [P0-19](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1417-L1456) | 可恢复Worker状态机 | P | 03、07、09、10、17 | 仅 S 切片 |
| [P0-20](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1464-L1505) | 真实动作与补偿 | P | 08、19、12、21、22、23、24 | 仅 S 切片 |
| [P0-21](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1513-L1552) | 支付创建路由查询 | P | 07、08、12、17 | 目标路径 |
| [P0-22](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1560-L1598) | 回调核验与支付收敛 | P | 09、10、21 | 目标路径 |
| [P0-23](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1606-L1646) | 退款额度与非实时支付闭环 | P | 15、21、22 | 留 M，不开工 |
| [P0-24](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1654-L1696) | OMS库存接口和可售投影 | P | 04、06、08、10 | 完整 AC |
| [P0-25](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1704-L1742) | 按操作决策的连续性策略 | G | 08、14、17、12、21、24 | 目标路径 |
| [P0-26](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1750-L1788) | 安全库存与兜底接单额度 | P | 07、24、25 | 留 M，不开工 |
| [P0-27](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1796-L1837) | 查询核对与恢复 | P | 10、19、20、22、26 | 留 M，不开工 |
| [P0-28](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1845-L1886) | 前端降级状态与继续操作 | F | 12、24、25、26 | 仅 S 切片 |
| [P0-29](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1894-L1933) | 最小异常处理入口 | G | 06、15、27 | 留 M，不开工 |
| [P0-30](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1941-L1981) | 业务连续性指标追踪告警 | P | 09、19、25、27 | 仅 S 切片 |
| [P0-31](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1989-L2033) | 目标部署和数据库权限 | P | 03、06、13、17、19 | 仅 S 切片 |
| [P0-32](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L2041-L2115) | P0集成验收退出门禁 | C | 01～31 | S 单列，整项保留 |

上游仅交付 S 切片时，不释放完整依赖。缺少 M 前置的 13、28、30、31 等只验证已满足依赖的 S 入口。若无法安全隔离，记为阻塞。原分支的七项 integrated 仅为来源证据。

## VS-24 退出记录

| 场景 | 每一轮均须观察到的结果 | 提供证据 |
|---|---|---|
| S-AC01 | 切换两个 Maison，含同号数据、跨范围直访、缓存及迟到响应，交易与配置不串读写。 | G + F + P |
| S-AC02 | Group 分配能力，未获授权的品牌无法启用或调用。 | G + F |
| S-AC03 | 同商品与客户对比三个渠道，返回差异及原因，禁止客户端强行选择受限操作。 | G + F |
| S-AC04 | 修改支付政策，草稿与线上隔离。 | G + F |
| S-AC05 | 比较正式和草稿决策，无副作用，自批经 UI 及直接 API 拒绝，独立身份可审批。 | G + F |
| S-AC06 | 准备后激活，新交易使用新版本，旧交易不变，回滚产生新发布。 | G + P |
| S-AC07 | 多行购物篮部分结账，核对主篮余量、结账行及引用。 | F + P |
| S-AC08 | 篡改金额无效、过期重新报价、正常下单及重复提交仅一个订单。 | P + F |
| S-AC09 | 测试 PSP 成功、拒绝、未知、重复及非法回调，核对一次有效支付记录。 | P + F |
| S-AC10 | 切换已授权的两个 OMS，查实际调用、统一结构、来源和版本。 | P + F |
| S-AC11 | 明确缺货、超时和鉴权失败走不同分支，保留进度，恢复可查，无虚假承诺。 | G + P + F |
| S-AC12 | 用原交易引用追溯报价、规则、发布、连接、决策和结果，无敏感数据泄露。 | P + G + F |

记录三轮的环境、初始化方式、合并 SHA、每项实测结果和脱敏证据位置。任何轮次失败都交作者修复，对最终版本重跑。单列模拟边界、未执行和人工验收。S0 通过后报告完整 P0、后续 M 与客户实联差距并保留 Goal。未经确认不进入 M，不将 S0 通过标为 P0-32 完成。
