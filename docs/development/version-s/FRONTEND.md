# CE-Frontend · 购物篮、销售界面、Console 与浏览器验收计划

[CORE](CORE.md) · [PLATFORM](PLATFORM.md) · [GOVERNANCE](GOVERNANCE.md) · **FRONTEND**

2026-12-15 · Version S / S0 · 基线 [main@acea2802](https://github.com/JUNSI/commerce_engine/commit/acea2802f22263cdcdff89140440e147943264ec) · 开工以最新 `origin/main` 为准。

**前端同事接管完整 Console、购物篮领域和交易界面。** 原 FE-01 两项补交保留，新增承担 VS-05 合成业务数据与 VS-06 拆篮后端。Java 和 UI 分 PR 提交。Platform 独立审核购物篮事务及交易契约，Governance 审核权限和审批。Core 负责最终审核、合并和复验。

## 直接启动

> 从 JUNSI/commerce_engine 的 main 读 docs/development/version-s/FRONTEND.md。先在 [#3](https://github.com/JUNSI/commerce_engine/issues/3) 和 [#4](https://github.com/JUNSI/commerce_engine/issues/4) 核对原测试增量，按 main 实际缺口各自交付。继续 FE-02 和交易界面，可先用合成样本准备。前置通过再提交购物篮后端和真实 API 联调。每步给出分支、SHA、执行结果、阻塞和下一个可验证动作。仅推自己的分支，由 Core 终审和合并。

首支建议 `frontend/fe01a-inbox-tests`。原分支保留历史，后续按独立任务从 main 开分支。遇到 Java 环境或 API 未就绪，明确交给哪位负责人解决，同时推进可独立验收的组件。参考 [UX 规范](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/admin-console/UX.md) 和 [旧用例明细](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/COLLEAGUE-HANDOFF.md)，只复用尚未覆盖部分。

## 首批交付

| 工作包 | 范围与接力 | 可验收条件 |
|---|---|---|
| MIG-07 · FE-01A · VS-04 · P0-10 AC1/2 | 对照 [4d25539d](https://github.com/JUNSI/commerce_engine/tree/4d25539dcb4974ea9e4c7530d26bacae99c7bbdb) 及 main 的 `platform/common-event/src/test/java`。与 Governance 确认 `InboxAtomicityMySqlTest`、Rabbit 入口测试的写入边界。生产逻辑和 AC3 给 Governance | 真实 MySQL 断言并发重复一次副作用、不同消费者独立、回滚后重试、v12→v11→另一 v12→v13 和类型不匹配隔离。查业务状态及游标。仅容器存活不算。已有覆盖直接交方法名与复跑证据，P0-09 未就绪时不关闭 10 |
| MIG-06 · FE-01B · VS-12 · P0-18 展示 | 对照 [d4a47914](https://github.com/JUNSI/commerce_engine/tree/d4a4791441b71810eb5178a45575ef4b780c03a4)。修 `admin-console/src/components/ApprovalChainViewer.tsx` 和 `e2e/components/approval-chain.component.spec.ts`。逐项恢复 main 中五个跳过的用例 | 真实组件验证 pending、approved、rejected、escalated、阻断原因、ARIA 归属。多实例重复步骤 ID、重渲染、语言切换不残留。批准不等于激活。不得通过删断言或改为静态 fixture 过关 |
| FE-02 · VS-20 | 独占 `admin-console` 路由、`src/App.tsx`、`src/main.tsx`、`src/contexts/ConsoleContext.tsx`、`src/services/api.ts`、缓存与 Playwright 配置。保留 main 现有 TopBar、布局及环境标识 | 服务端确认授权。切换工作空间或退出后清缓存、取消或丢弃迟到响应。A→B→无身份→A、同号数据、跨范围直访均有效。可区分无权、加载、空、局部失败和降级。S-AC01 |

## 优先交付 M1.0

1. **VS-05 · 合成数据。** 按 P0-04/05/06 和 Governance 的身份约定，提供可重复的非生产初始化入口与清理说明。两个 Maison、三个渠道、各至少一店、注册和 VIC 身份、商品、明示的测试价格来源、销售主体、商户、货权与 OMS A/B。Platform 提供价格和外部边界，Governance 提供授权样例。两次运行不重复造数，不写真实客户数据或生产凭据。
2. **VS-06 · P0-11 · 购物篮后端。** 04、06、07 通过后，在 `services/cart-service` 的 `CartService`、`CartItem`、领域事务和相应 HTTP/gRPC 消费路径提取 [c7554361](https://github.com/JUNSI/commerce_engine/tree/c7554361508a67803a7fb24e6f5802f99b9ca164) 中可复用的主篮与选行能力。先和 Platform 在 [#5](https://github.com/JUNSI/commerce_engine/issues/5) 对齐结账行引用、数量、版本与错误，SQL 版本找 Platform 登记。报价、订单、支付写入都留给 Platform。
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
| FE-06 · VS-18、VS-19 · P0-28/30 切片 | Platform 交真实交易轨迹，Governance 交理由和允许动作。接 `TracePage`、`TraceTimeline`、`OutcomePanel` | 原引用能追到报价、发布、原因、连接、外部结果和状态。失败可恢复，脱敏展示。禁止用静态时间线作为验收。完整额度、告警和自动恢复留 M。S-AC11、S-AC12 |
| VS-23、VS-24 | 向 Core 提交三轮联验所需的脚本、数据版本、断言和截图 | 中英文、键盘、Escape、抽屉焦点返回、筛选状态和 1440/1366/1280/1024 视口。合成组件、真实 API 和浏览器端到端证据分列，失败和跳过如实保留 |

## 可复验命令

- 项目根目录使用 JDK 17，分别执行 `./mvnw -B -ntp -pl platform/common-event -am verify` 和 `./mvnw -B -ntp -pl services/cart-service -am verify`。准备隔离的 MySQL/RabbitMQ，检查 XML 中目标断言实际执行。
- `admin-console/` 下用 Node 20 和锁文件执行 `npm ci`、`npm test -- --run`、`npm run build:prod`。本地启动 `npm run preview -- --port 4173` 后运行 `npx playwright test --project=chromium-components --fail-on-flaky-tests`。先确认真实挂载和浏览器路径，解决 main 对单机 Chrome 路径的依赖。
- 对可用的非生产服务另跑 `npx playwright test --project=chromium --fail-on-flaky-tests`。验证使用实际 CE 请求、合成授权会话、可核对的数据库事实，禁止把 setup、跳过或模拟当作实联。账号状态、trace 原件和完整日志留本机。

## 需求和验收直达

下表只索引本角色主责或协作的任务。点击编号查看原始文件、依赖和分项 AC。S 切片按上文范围执行，完整依赖保留。

| 原任务 | 工作项 | 对应需求 |
|---|---|---|
| [P0-06](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L628-L667) | 查询写入缓存异步隔离 | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-S-17、NFR-S-18 |
| [P0-10](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L979-L1019) | Inbox幂等与乱序投影 | NFR-T-14、NFR-T-7、NFR-T-16、NFR-T-18、OD-9、OD-31、IR-016 |
| [P0-11](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1027-L1067) | 购物车拆分与完整数据 | CK-1、CK-2、RB-6、RB-10、RB-11 |
| [P0-12](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1075-L1120) | 可信报价与订单写入 | CK-1、CK-2、RB-6、RB-10、RB-11、PM-4、OD-9、OD-37 |
| [P0-18](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1367-L1409) | 最小配置治理UI | NFR-P-3（平台管理）、NFR-P-5（平台管理）、NFR-P-6（平台管理）、NFR-M-1、CK-12 |
| [P0-28](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1845-L1886) | 前端降级状态与继续操作 | NFR-T-18、CK-1、CK-2、IR-001 |
| [P0-30](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json#L1941-L1981) | 业务连续性指标追踪告警 | NFR-T-7、NFR-T-9、NFR-T-16、NFR-T-18、NFR-O-1 |

## 工作方式与提交

- 以 [CORE.md](CORE.md) 的依赖表、主干顺序及 S-AC 为共同检查表。[原任务台账](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/tasks.json) 保留 priority、requirements、files、depends_on 和全部 AC。[Version S](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/VERSION-S.md) 与 [执行准则](https://github.com/JUNSI/commerce_engine/blob/fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e/docs/development/EXECUTION.md) 提供产品与技术约束。以本版分工和 main 为准，不沿用旧分支目标、旧 owner 或已验收状态。
- 各用自己的账号和副本。恢复先查 `git status -sb`、`git diff`、远端分支和 Issue/PR 的最新回复、已跑报告及进程。新任务从最新 `origin/main` 开一条短分支，已有任务继续原现场。候选按 SHA 和路径提取并注明来源，禁止整支合入、强推或覆盖他人工作。
- 开工在原 Issue 留角色、基线 SHA、分支、写入路径、前置和下一验证。依赖请求写明接收角色、字段或失败样本、影响与并行项。每次可验证步骤更新状态、SHA、结果、阻塞及下一步。提交 PR 到 main，关联 VS/P0/AC、实测数量、失败与跳过、风险和回退。仅贴脱敏摘要，完整日志留本机。
- [仓库规则](../../../AGENTS.md) 适用。验证包含 `git diff --check`、JDK 17 下 `./mvnw clean compile -Dmaven.test.skip=true`、`make harness-check` 和本计划要求的有效测试。编译不计测试，核对报告中的实际执行数。风险高的改动要求独立复核精确 SHA，作者修冲突并复测，Core 负责终审、合并和合入后复验。不得直接推 main。
- 只做 CE 的 S0。无就绪任务时记录解锁条件，继续独立工作。重大契约、架构或业务变更先交决策。只用非生产合成数据，不使用客户凭据。禁止扩大到 OMS/SAP 实现、M 功能或生产部署。
