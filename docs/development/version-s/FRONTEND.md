# CE-Frontend · 购物篮、销售界面、Console 与浏览器验收计划

[CORE](CORE.md) · [PLATFORM](PLATFORM.md) · [GOVERNANCE](GOVERNANCE.md) · **FRONTEND**

2026-12-26 冻结版 · [总入口](../README.md) · [Goal 与整合顺序](../EXECUTION.md#候选整合) · [上版计划](https://github.com/JUNSI/commerce_engine/blob/819859ff80ba5404314167a4277fd35906a1fa23/docs/development/version-s/FRONTEND.md)

**立即冻结非必要开发。** 仅补[八个场景与七组页面](../VERSION-S.md#冻结范围)的启动、接入、关键缺陷及验收。S1 和外围扩展暂停。下文保留旧候选与 P0 的依赖及验收要求，禁止重开已被替代的工作。

[交付节点](../VERSION-S.md#交付节点)为 12/30 真实前端，1/4 同一最终 main SHA 连续三轮 S-AC01～12。保留部分结账、双 OMS、原始依赖与安全门禁。

**第一优先级是 12 月 30 日前端交付。** 保留 FE-01B、Console、VS-05 合成数据、VS-06 购物篮和 VS-08 交易界面。Java 和 UI 分 PR。原 FE-01A Inbox 测试全部转给 Governance，仅交接已有证据。Platform 审核购物篮事务，Governance 审核授权与审批，Core 终审、合并和复验。

## 直接启动

从 [#4](https://github.com/JUNSI/commerce_engine/issues/4) 恢复。固定 #32 产品表现和流程，暂停新增页面、公共后端和非核心视觉调整。

1. **12/26～27** 逐项比对 #33～36，向 Core 报告采用路径、已包含及缺口。分别交 Console 与篮的可验证增量。把公共契约、装配、订单、支付交 Platform，身份和治理交 Governance。交可重复初始化、真实工作区和无权限验证。
2. **12/28** 只用 Retail 销售工作台跑注册客户、多行部分结账、可信报价、下单、原单回读。Web、CRC 用同一工作台或真实接口比较。模拟服务器已提交但响应丢失，刷新后先恢复原引用，同一操作不能因版本变化再次拆篮。核实实际余量、订单及事件一次。
3. **12/29～30** 接真实规则与审批、支付查询、OMS 异常恢复和追踪。按七组页面逐项提供真实 API、生产构建和 Chrome 证据。区分浏览器合成响应与受控外部模拟。非核心详情复用现有控件，暂停新移动端适配，不删除既有测试。
4. **12/31～1/4** 补关键缺陷并参与同一最终 main 三轮验收。逐项交截图、交易引用、失败摘要和限制。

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

仅对缺失的构建修复另提小 PR，已有同类修复分支则复用。其余五单已转 main，沿用原 PR。遇到 Java 环境或 API 未就绪，明确交给哪位负责人解决，同时推进可独立验收的组件。参考 [UX 规范](../UX.md) 和 [旧用例明细](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/COLLEAGUE-HANDOFF.md)，只复用尚未覆盖部分。

## 前端交付清单

| 页面组合 | 必查实联结果 |
|---|---|
| Group 总览 | 仅显示授权技术和资源范围，实际分配能力。 |
| Maison 工作空间 | 登录和切换安全，旧响应不串写，未授权直访拒绝。 |
| 渠道矩阵 | 同条件比较三个渠道，返回实际值、来源和原因。 |
| 政策与审批 | 草稿隔离、无副作用比较、自批拒绝、独立审批、激活与回滚。 |
| 销售工作台 | 真实选客选品、部分结账、报价、下单与重放。 |
| 订单与支付 | 原号查询，已付不重付，UNKNOWN 查原支付，非法回调无效果。 |
| 集成与追踪 | 两个 OMS 来源与故障分支可辨，恢复可查原交易和允许动作。 |

优先 Chrome，覆盖中英文和 1440/1366/1280/1024px。逐页在 #4 记录实联、仅组件、失败或未执行。

**12/30 验收要求**　生产构建、TypeScript 和关键浏览器测试通过，零阻断和严重缺陷。登录、工作空间、配置、审批、销售、支付、订单、连接、故障与追踪的主要操作可完成，不得有白屏、死按钮、明显错位或遮挡、未捕获错误、跨品牌残留。按上述四个视口及双语验证刷新、重试、空数据、拒绝和服务不可用。逐页记录真实 CE 接入与组件样本。关键路径只有样本时保留失败项。

## 首批交付

| 工作包 | 范围与接力 | 可验收条件 |
|---|---|---|
| MIG-06 · FE-01B · VS-12 · P0-18 展示 | 对照 [d4a47914](https://github.com/JUNSI/commerce_engine/tree/d4a4791441b71810eb5178a45575ef4b780c03a4)。修 `admin-console/src/components/ApprovalChainViewer.tsx` 和 `e2e/components/approval-chain.component.spec.ts`。逐项恢复 main 中五个跳过的用例 | 真实组件验证 pending、approved、rejected、escalated、阻断原因、ARIA 归属。多实例重复步骤 ID、重渲染、语言切换不残留。批准不等于激活。不得通过删断言或改为静态 fixture 过关 |
| FE-02 · VS-20 | 独占 `admin-console` 路由、`src/App.tsx`、`src/main.tsx`、`src/contexts/ConsoleContext.tsx`、`src/services/api.ts`、缓存与 Playwright 配置。保留 main 现有 TopBar、布局及环境标识 | 服务端确认授权。切换工作空间或退出后清缓存、取消或丢弃迟到响应。A→B→无身份→A、同号数据、跨范围直访均有效。可区分无权、加载、空、局部失败和降级。S-AC01 |

## 优先交付 M1.0

1. **VS-05 · 合成数据。** 按 P0-04/05/06 和 Governance 的身份约定，提供可重复的非生产初始化入口与清理说明。两个 Maison、三个渠道、各至少一店、注册和 VIC 身份、商品、明示的测试价格来源、销售主体、商户、货权与 OMS A/B。Platform 提供价格和外部边界，Governance 提供授权样例。两次运行不重复造数，不写真实客户数据或生产凭据。
2. **VS-06 · P0-11 · 购物篮后端。** 可先修编译并在独立环境联验。04、06、07 通过后再做正式验收。在 `services/cart-service` 的 `CartService`、`CartItem`、领域事务和相应 HTTP/gRPC 消费路径提取 [c7554361](https://github.com/JUNSI/commerce_engine/tree/c7554361508a67803a7fb24e6f5802f99b9ca164) 中可复用的主篮与选行能力。先和 Platform 在 [#5](https://github.com/JUNSI/commerce_engine/issues/5) 对齐结账行引用、数量、版本与错误，SQL 版本找 Platform 登记。报价、订单、支付写入都留给 Platform。
3. **VS-06 出口。** 真 MySQL 验主篮与结账行双向追溯、部分结账余量、并发不重复扣量、失败原子回滚、缺价拒绝、不接受未知动作。保留 Guest 边界及注册客户、VAS、门店和渠道输入。证明同号跨范围不可访问。把真实 checkout 引用和自动化样例交给 Platform 的 P0-12。
4. **VS-08 · 销售页。** 组件可和前置工作并行。真实入口依赖 VS-05～07。只渲染 CE 返回的权限、金额、引用和允许动作。与 Platform 联验以下四个步骤，D 的连续性部分待 VS-17 就绪。

| 步骤 | 用户动作 | 浏览器和接口必须共同证明 |
|---|---|---|
| A | 选择授权工作空间、注册客户、商品，改数量 | 真实 Basket ID、门店、客户和行状态一致，切品牌后旧响应不污染 |
| B | 多行中选择部分结账并报价 | 主篮剩余量正确，Checkout 与 Quote ID 可追溯，篡改价格无效，失效报价保留篮并重新报价。S-AC07 |
| C | 创建订单，模拟响应丢失、刷新及重复提交 | 同一意图复用同键并查回相同 Order ID，不重复建单。拒绝与待审不显示成功。S-AC08 |
| D | 外部超时、明确缺货、鉴权失败、PSP 未知或恢复 | 保留输入和原引用，按后端允许动作重查。未持久化不提示已接收，待确认不承诺库存，支付未知不诱导重付。S-AC09、S-AC11 |

## 后台接入与退出

| 工作包 | 接口提供方与现有入口 | 验收条件 |
|---|---|---|
| FE-03 · VS-21、VS-22 | Governance · `WorkspacePage`、品牌列表、`CapabilityMatrix` | 两品牌三渠道对比，授权、启用、继承、停用、受限、暂不可用及未支持可区分。Group 不默认读品牌交易。S-AC02/03 |
| FE-05 · VS-12 · P0-18 依赖 14～17 | Governance · `PolicySimulatorPage`、比较、审批链。替换本地计时器和按 eligible 拼装的审批结果 | 草稿与正式结果均来自 CE。模拟无副作用。真实提交、禁止自批、双身份审批、准备、激活、刷新及回滚。S-AC04、S-AC05、S-AC06 |
| FE-04 · VS-14 | Platform · `IntegrationLandscapePage`、连接卡片及详情抽屉 | 授权连接随品牌刷新。能定位实际操作、版本、状态及故障，模拟来源清晰，禁止由页面生成健康结果。S-AC10 |
| FE-06 · VS-18、VS-19 · P0-28/30 切片 | Platform 交持久事实，Governance 交脱敏查询、理由和允许动作。接 `TracePage`、`TraceTimeline`、`OutcomePanel` | 原引用能追到报价、发布、原因、连接、外部结果和状态。失败可恢复，脱敏展示。禁止用静态时间线作为验收。完整额度、告警和自动恢复留 M。S-AC11、S-AC12 |
| VS-23、VS-24 | 向 Core 提交三轮联验所需的脚本、数据版本、断言和截图 | 中英文、键盘、Escape、抽屉焦点返回、筛选状态和 1440/1366/1280/1024 视口。合成组件、真实 API 和浏览器端到端证据分列，失败和跳过如实保留 |

## 可复验命令

- 购物篮 PR 在项目根目录用 JDK 17 执行 `./mvnw -B -ntp -pl services/cart-service -am verify`。检查真实 MySQL 事务和并发断言及 XML 中的执行结果。
- `admin-console/` 下用 Node 20 和锁文件执行 `npm ci`、`npm test -- --run`、`npm run build`、`npm run build:prod`。正常生产包单验测试入口不可达。另起专用组件测试环境，按实际端口配置 baseURL，再运行 `npx playwright test --project=chromium-components --fail-on-flaky-tests`。先确认真实挂载和浏览器路径，解决 main 对单机 Chrome 路径的依赖。
- 对可用的非生产服务另跑 `npx playwright test --project=chromium --fail-on-flaky-tests`。验证使用实际 CE 请求、合成授权会话、可核对的数据库事实，禁止把 setup、跳过或模拟当作实联。账号状态、trace 原件和完整日志留本机。

## 需求和验收直达

下表只索引本角色主责或协作的任务。点击编号查看原始文件、依赖和分项 AC。S 切片按上文范围执行，完整依赖保留。

| 原任务 | 工作项 | 对应需求 |
|---|---|---|
| [P0-06](../p0-tasks.json#L203-L244) | 查询写入缓存异步隔离 | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-S-17、NFR-S-18 |
| [P0-11](../p0-tasks.json#L419-L461) | 购物车拆分与完整数据 | CK-1、CK-2、RB-6、RB-10、RB-11 |
| [P0-12](../p0-tasks.json#L462-L509) | 可信报价与订单写入 | CK-1、CK-2、RB-6、RB-10、RB-11、PM-4、OD-9、OD-37 |
| [P0-18](../p0-tasks.json#L724-L768) | 最小配置治理UI | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-P-6（平台管理）、NFR-M-1、CK-12 |
| [P0-28](../p0-tasks.json#L1152-L1195) | 前端降级状态与继续操作 | NFR-T-18、CK-1、CK-2、IR-001 |
| [P0-30](../p0-tasks.json#L1238-L1280) | 业务连续性指标追踪告警 | NFR-T-7、NFR-T-9、NFR-T-16、NFR-T-18、NFR-O-1 |

## 工作方式与提交

- 以 [CORE.md](CORE.md) 的依赖表、主干顺序及 S-AC 为共同检查表。[原任务台账](../p0-tasks.json) 保留 priority、requirements、files、depends_on 和全部 AC。[Version S](../VERSION-S.md) 与 [执行准则](../EXECUTION.md) 提供产品与技术约束。以本版分工和 main 为准，不沿用旧分支目标、旧 owner 或已验收状态。
- 各用自己的账号和副本。候选按 SHA 和路径提取并注明来源。禁止强推、覆盖其他人的工作或整支合入旧候选。
- 开工在原 Issue 留角色、基线 SHA、分支、写入路径、前置和下一验证。依赖请求写明接收角色、字段或失败样本、影响与并行项。每次可验证步骤更新状态、SHA、结果、阻塞及下一步。提交 PR 到 main，关联 VS/P0/AC、实测数量、失败与跳过、风险和回退。仅贴脱敏摘要，完整日志留本机。
- [仓库规则](../../../AGENTS.md) 适用。验证包含 `git diff --check`、JDK 17 下 `./mvnw clean compile -Dmaven.test.skip=true`、`make harness-check` 和本计划要求的有效测试。编译不计测试，核对报告中的实际执行数。风险高的改动要求独立复核精确 SHA，作者修冲突并复测，Core 负责终审、合并和合入后复验。不得直接推 main。
- 只做 CE 的 S0。无就绪任务时记录解锁条件，继续独立工作。重大契约、架构或业务变更先交决策。只用非生产合成数据，不使用客户凭据。禁止扩大到 OMS/SAP 实现、M 功能或生产部署。
