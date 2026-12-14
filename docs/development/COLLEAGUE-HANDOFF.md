# Commerce Engine · CE-Frontend · Version S 前端与交易页面交接单

2026-12-14 · [团队与协作](TEAM.md) · [FE-01A #3](https://github.com/JUNSI/commerce_engine/issues/3) · [FE-01B #4](https://github.com/JUNSI/commerce_engine/issues/4)

## 直接启动

在自己的完整 clone 用最新 `dev-juli` 阅读本单。原分支可能没有最新文档，切回后沿用这里的范围。本人操作或将下段交给开发助手，已有任务上下文直接续用。

```text
我是 CE-Frontend。按 JUNSI/commerce_engine 的 dev-juli 上 docs/development/TEAM.md、COLLEAGUE-HANDOFF.md 与 admin-console/UX.md 执行。先在 #3、#4 分别核对原分支及审核反馈，依次补交，保留原始历史。随后 FE-02，集成后推进 FE-03、VS-08 交易界面、FE-05、04、06。用合成样例验证组件，和 Core 联调真实 API，分开提交浏览器证据。推自己的任务分支，向指定审核人交精确 SHA，需求或字段缺口直接在工作单联系提供方。不得合入 dev-juli、main，不改后端生产逻辑或总台账。
```

请先做 FE-01，在两个原分支分别追加修正并回传证据。交审后可继续 FE-02。FE-02 通过集成后再基于更新的 dev-juli 开始后续组件。接口未就绪可用合成数据验展示，遇到阻塞记录原因并继续独立工作。

先看[界面规范](../../admin-console/UX.md)和[版本计划](VERSION-S.md)中对应工作包。P0 原始验收见[任务台账](tasks.json)。原 FE 包 9–14 人日，已确认可额外投入 VS-08 交易界面。各行使用 JUNSI/commerce_engine 下同名分支，禁止直接推送 dev-juli 或 main。

| 顺序与估算 | 对应范围 | 交付分支 |
|---|---|---|
| FE-01 共 1–2 日 | VS-04 / P0-10 AC1、AC2 测试 | [contrib/p0-10-inbox-acceptance](https://github.com/JUNSI/commerce_engine/tree/contrib/p0-10-inbox-acceptance) |
| FE-01 同上 | VS-12 / P0-18 审批展示 | [contrib/p0-18-governance-ui](https://github.com/JUNSI/commerce_engine/tree/contrib/p0-18-governance-ui) |
| FE-02 2–3 日 | VS-20 控制台框架 | `contrib/vs-fe-02-console-foundation` |
| FE-03 2–3 日 | VS-21/22 工作空间与渠道矩阵 | `contrib/vs-fe-03-workspace-capability` |
| VS-08 追加投入 | 最小销售页、Basket → Quote → Order 及失败恢复 | `contrib/vs-fe-08-checkout` |
| FE-05 1–2 日 | VS-12 政策模拟及比较 | `contrib/vs-fe-05-policy-simulator` |
| FE-04 1–2 日 | VS-14 集成全景与详情 | `contrib/vs-fe-04-integration-landscape` |
| FE-06 1 日 | VS-19/23 交易追踪和界面回归 | `contrib/vs-fe-06-trace-ux` |

### 如何开始

请使用自己的干净 clone。FE-01 两次分别切到表中原分支，以下以 Inbox 为例。若本地有未提交工作、分叉或远端出现未知提交，先保留现场并核对。不要重建、重置或强推原分支。

```sh
git status --short --branch
git fetch origin
git switch contrib/p0-10-inbox-acceptance
git merge --ff-only origin/contrib/p0-10-inbox-acceptance
git rev-parse HEAD
```

FE-02～06 和 VS-08 每包首次开工时从最新已集成基线单独建分支，替换下例分支名。记录起点，避免带入其他尚未审过的工作。已存在的分支按上面的方式续做。

```sh
git fetch origin refs/heads/dev-juli
git switch -c contrib/vs-fe-02-console-foundation FETCH_HEAD
git rev-parse HEAD
```

## FE-01A · Inbox 幂等和乱序验收

**范围。** P0-10 属于 CE-05，对应 NFR-T-14、NFR-T-7、NFR-T-16、NFR-T-18、OD-9、OD-31、IR-016。本次负责 AC1 和 AC2 的测试证据及缺失断言。消费器、事务、消息重试、数据库迁移和 AC3 搜索投影由现有负责人维护。若测试揭示实现缺陷，交回失败断言、输入和预期持久化结果，由负责人修复。

**本次补交。** 保留原候选基线 `6d15d79a5aa9695d68747f2543e8f152dd682637`，从已交的 `4d25539dcb4974ea9e4c7530d26bacae99c7bbdb` 续做。更新原测试报告。重点补齐下表第二行的完整版本序列、业务值与游标断言，以及第四行的原消息死信证据。仅有数据库层拒绝断言不足以证明 Rabbit 入口正确处理类型不符。用消息 ID 和载荷核对死信，排除其他测试残留。

允许修改 `platform/common-event/src/test/java/com/deepcommerce/platform/consumer/` 中现有的 `InboxAtomicityMySqlTest.java`、`InboxRabbitIngressTest.java`。先按下表记录现有测试方法与具体断言。已有等价断言时直接引用。若业务断言全部覆盖，交付测试报告与 SHA 即可，无需造一个提交。

| 场景 | 要在真实执行中观察到的结果 |
|---|---|
| 同一事件并发投递 | 同一 tenant/consumer 只有一次已提交的业务变更；另一合法 consumer 可独立处理。核对业务行、消费记录和返回结果。 |
| 乱序后继续前进 | 同一范围内先应用 v12，再送 v11 和另一条 v12，业务状态保持不变；随后送 v13，业务状态和数据库游标均推进到 13。先查已有套件是否已覆盖完整序列。 |
| 处理器中途失败，再以原 ID 重试 | 首次业务写入、消费记录和游标一起回滚；重试成功一次，再投递仍只有一次业务效果。 |
| 事件类型不符 | 消费器拒绝消息，业务数据及成功消费记录不变；在 Rabbit 入口验证原消息进入既有死信队列。 |

**在自己的测试环境执行。** 使用 JDK 17、仓库 Maven Wrapper、可运行 Testcontainers 的 Docker（MySQL、RabbitMQ）。从仓库根目录执行以下命令；Docker 29 使用项目已验证的 API 兼容参数。这里运行相关模块及其构建依赖，避免按类筛选时上游模块零测试。

```sh
./mvnw -pl platform/common-event -am -Dapi.version=1.44 clean test
python3 scripts/ce_harness.py junit platform/common-event/target/surefire-reports --suite InboxAtomicityMySqlTest
python3 scripts/ce_harness.py junit platform/common-event/target/surefire-reports --suite InboxRabbitIngressTest
```

记录两套测试各自执行数、失败数、跳过数和对应测试名。关注每个要求的用例实际执行；仅容器启动或 H2 通过不足以验收。若构建在上游停止，写出失败模块和未运行的测试。AC3 和 P0-10 整体验收继续由协调人负责。

## FE-01B · 配置治理的审批链展示

**范围。** P0-18 对应 NFR-P-3、NFR-P-5、NFR-P-6（均为 Platform Management）、NFR-M-1、CK-12。本次负责 AC2 的前端展示部分及 AC3 的审批状态展示部分。AC1 真实草稿到生效、AC2 服务端拒绝自批、AC3 准备/激活结果仍需要对应服务与真实浏览器到 API 的联调证据。

**本次补交。** 从 `d4a4791441b71810eb5178a45575ef4b780c03a4` 续做。补明确的 rejected 文案与拒绝原因归属，覆盖同一组件重新渲染、多个组件步骤 ID 相同、切换语言后状态更新。旧原因不得残留或出现在另一实例。使用生产组件、真实中英文词条及角色和可访问名称验证，避免只验证 fixture 的英文标签。

- **现在做。** 在 `admin-console/src/components/ApprovalChainViewer.tsx` 使用已有 props 展示审批步骤、当前步骤和职责分离阻断原因。核对 pending、approved、rejected、escalated 是否能由用户和辅助技术辨别。状态与阻断原因应属于正确的步骤，已批准的步骤不能显示为配置已生效。优先补真实组件测试，只修复可观察到的展示缺口。
- **可改文件。** 上述组件、必要的既有中英文词条、既有 `admin-console/e2e/components/approval-chain.component.spec.ts` 及其专用 fixture。参照相邻的 `masked-field.component.spec.ts` 挂载生产组件。保留原有页面冒烟测试；fixture 仅使用合成数据。
- **后续联调。** Governance 负责真实审批 API、自批拒绝及发布持久化，Core 负责路由、身份和接线，Frontend 联调浏览器。组件可单独审核。原降级矩阵、商品及客户抽屉不在本次范围。
- **范围边界。** 本次不改变后端权限、审批规则、公共 API、数据库、全局 CI 或依赖。不要用浏览器本地开关、默认身份或模拟成功响应补齐真实业务流程。

## FE-02～06 · 页面组件及验收

工作目录为 `admin-console/`。先复用现有组件，新增业务组件放在 `src/components/business/` 下表所列子目录。只调整相关 `src/i18n/locales/{en,zh}.json` 词条、`e2e/components/<feature>.component.spec.ts` 和专用 `e2e/fixtures/` 样本。各包通过类型化 props 接收可见数据，通过回调提交用户意图。交付时说明所需字段、状态和事件。若现有契约缺字段，交出最小示例和影响，不自行新增公共契约。

| 包与入口 | 本次实现 | 必验行为 |
|---|---|---|
| FE-02 · `src/components/layout/`、`src/components/AppMenu.tsx`、`src/index.css` 和必要的 `src/components/ui/` | 设计变量、顶部栏、可收起导航、授权工作空间选择、环境及语言标识、加载/空/受限/局部失败态。 | 无授权入口不可见，选择时发出正确范围，切换后不残留旧选择。键盘可操作，语言切换不丢输入。 |
| FE-03 · `workspace/`、`capability/` | 依赖 FE-02。Group / Maison 总览、品牌列表和资源授权展示、Web/CRC/Retail 矩阵、详情抽屉和唯一编辑入口回调。 | 区分未授权、继承、停用、受限、暂不可用和不支持。显示来源、版本和原因。集团视图不泄露品牌交易，抽屉关闭恢复焦点与筛选。 |
| FE-05 · `policy-simulator/` | 依赖 FE-02 和 VS-11 决策样例。输入品牌、渠道、客户类型、金额及版本，展示线上与草稿、三渠道结果、命中原因和限制。 | 改输入后标识旧结果失效。覆盖冲突、无匹配及失败。模拟只发模拟意图，无发布或交易动作。审批引用已审核组件。 |
| FE-04 · `integration-landscape/` | 依赖 FE-02 和 VS-13 连接样例。展示连接、操作、来源、版本及详情，必要时复用现有 `@xyflow/react`。 | 验证两个 OMS 的切换、错误范围、授权限制、超时和恢复。模拟来源明确，健康状态取自输入，绝不出现密钥。 |
| FE-06 · `trace/` | 依赖 VS-17～19 输出样例，汇总前序组件回归。以时间线展示报价、政策、版本、连接、结果和允许动作。 | 时间及引用来自输入，区分明确缺货、超时、待确认、支付未知和成功。无权限或缺失记录时不补造事件。提交关键视口和双语证据。 |

## VS-08 · 交易页与浏览器验收

FE-02 集成后，沿用真实控制台的设计变量与交互组件。先向 [Core #5](https://github.com/JUNSI/commerce_engine/issues/5) 取得身份、篮行、报价、原单回读、错误及允许动作样例。确认写入路径，在 `src/pages/` 复用销售页或新增最小页面，业务组件放 `src/components/business/checkout/`，测试与样本沿用 `e2e/` 布局。不要另建演示应用。新工作单注明 VS-08、关联 P0-11/12 和 S-AC07/08。

| 路径 | 浏览器中应看到的结果 |
|---|---|
| 注册客户选商品、改数量、部分结账 | 主篮余量、选行、VAS、门店、Basket/Checkout 引用按服务端返回更新。缺价拒绝，无零价替代 |
| 可信报价与订单 | 展示真实 Quote、订单号和金额。过期保留输入可重报，REVIEW/失败不可显示已通过。重复提交、刷新、原订单号回读仅有一单 |
| 切 Maison、异常与恢复 | 未授权直访被拒，迟到响应不污染新范围。保留同一业务意图与重试标识，UNKNOWN 不诱导重付，待确认不承诺库存。不得在切换用户后泄露前一用户输入 |
| 联调 | VS-05～07 就绪后与 Core 走真实页面 → API → 持久化 → 回读，核对合成数据、关键引用和一次业务效果。VS-16～19 就绪再验支付、超时及追踪 |

Frontend 实现页面、表单、交互、组件和浏览器测试。Core 负责共享路由 `src/App.tsx`、会话、缓存隔离、API Client 和真实交易接线。Governance 给配置、模拟、审批和政策结果，Platform 给连接、库存及支付事实。缺字段发 REQUEST，禁止客户端自算交易资格、价格、库存或支付状态。禁止更改全局测试配置、生成文件、依赖、CI、后端生产代码、任务台账或检查点。

## 前端验证 · FE-01B、FE-02～06 与 VS-08

使用 Node 20，从 `admin-console/` 执行。下例为 FE-01B，其他包将两处 spec 名替换为对应文件。共享组件及最终回归还需执行 `npm run test:ui:components -- --fail-on-flaky-tests`。

```sh
npm ci
npm test
npm run check:api-data
npm run build:prod
npm run test:ui:install
npm run test:ui:list -- approval-chain.component.spec.ts
npm run test:ui -- --project=chromium-components approval-chain.component.spec.ts --fail-on-flaky-tests
npm run test:ui:smoke -- --fail-on-flaky-tests
```

确认列表中包含本包用例，执行数非零，失败、跳过和重试单列。冒烟套件不能代替新增组件测试。若报告的通用元数据仍写 MaskedField，按实际文件和用例名举证，并告知协调人。FE-01B 至少核对当前步骤、批准与拒绝状态、阻断原因只出现在对应步骤、切换输入后旧状态消失。交付实际测试名和结果，并将组件测试、模拟响应和真实 API 联调证据分别标明。后续页面接入时补真实联调；组件测试通过只代表本次展示范围。

## 推送、审核、合并

1. 一项交付一个分支。开始前记录 base SHA，只修改分配的文件；如主线已覆盖该工作，提供等价断言或提交证据即可。需要改共享接口或生产逻辑时先记录原因，交协调人处理。
2. 在任务分支提交后执行 `git diff --check <base-SHA> HEAD` 并核对 `git diff --stat <base-SHA> HEAD`。用 `git branch --show-current` 确认分支与表中一致，从该分支执行 `git push -u origin HEAD`，返回分支链接和完整 HEAD SHA。仅推送自己的任务分支，保留提交历史。P0-10 的 base 尚未集成时，使用分支和固定 SHA 交审，可避免针对 dev-juli 的 PR 混入整条候选历史。
3. **交付消息**写明任务/AC、基线与 HEAD、改动文件、场景 → 测试名 → 业务断言、运行环境和命令、执行/失败/跳过数、仍待联调的范围。只附必要的失败摘录或可访问报告位置，不提交缓存、构建目录、凭据或真实客户数据。
4. **按领域审核，Core 集成。** #3、VS-08 交 Core，#4、FE-05 交 Governance，FE-04 交 Platform，其他按 TEAM 选择对应负责人。正常 PR 明确以 dev-juli 为目标。审核人核实远端 SHA，只审本次差异，在独立工作树复跑相应测试。需修改时同事在原分支追加提交，回复新 SHA，再审。通过后由 Codex 记录批准的 SHA，确认所有将被带入的提交都属于已审核范围，再由 Core 按既有流程合入本地 `codex/ce-integration`。P0-10 基线未就绪时保留候选，或仅将获审测试移植到对应候选并复审新 SHA。不得整合来源备份或 main 分支。
5. Core 在合并结果上复跑相关检查，记录集成 SHA、结果和遗留门槛，再按既有流程快进备份到 `dev-juli`。遇到冲突或门禁失败，记录影响并修正复验。只有协调人更新 `tasks.json` 与检查点；局部交付不关闭整项 P0。

可直接复制以下格式交审。两条 FE-01 分支分别回复。

```text
任务 / AC / 分支链接
起点 SHA / 交付 HEAD / 改动文件
场景 → 测试名 → 业务断言 → 实际结果
环境、命令、执行 / 失败 / 跳过 / 重试数
证据链接（组件样本、真实基础设施、真实 API 分开）
阻塞、待接入字段及下一步
```
