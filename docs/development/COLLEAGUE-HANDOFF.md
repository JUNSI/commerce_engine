# Commerce Engine 同事开发交接

从 P0-10 开始。两项交付分别推到 JUNSI/commerce_engine 下表中的分支。遇到阻塞时，提交已取得的证据及具体阻塞，继续另一项可独立执行的工作。主线按原顺序收口 W1。完整的任务状态、需求和验收项以 [tasks.json](tasks.json) 中对应 ID 为准。

| 交付 | 可开始的工作 | 推送位置 |
|---|---|---|
| P0-10 Inbox AC1 / AC2 | 现在可运行候选测试、核对断言、补实际缺口 | `origin/contrib/p0-10-inbox-acceptance` |
| P0-18 审批链展示 | 现在可做只读组件和浏览器测试。P0-14/15/16/17 集成、真实数据契约可用后，再由协调人释放页面接入 | `origin/contrib/p0-18-governance-ui` |

## 交付一 · Inbox 幂等和乱序验收

**范围。** P0-10 属于 CE-05，对应 NFR-T-14、NFR-T-7、NFR-T-16、NFR-T-18、OD-9、OD-31、IR-016。本次负责 AC1 和 AC2 的测试证据及缺失断言。消费器、事务、消息重试、数据库迁移和 AC3 搜索投影由现有负责人维护。若测试揭示实现缺陷，交回失败断言、输入和预期持久化结果，由负责人修复。

**起点。** 在自己的 clone 中执行。固定提交是 P0-10 候选，已存在于远端备份分支历史中。使用这个 SHA 可以避开该备份上后续的 checkout 工作。

```sh
git fetch origin refs/heads/dev-juli-checkout
git switch -c contrib/p0-10-inbox-acceptance 6d15d79a5aa9695d68747f2543e8f152dd682637
```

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

## 交付二 · 配置治理的审批链展示

**范围。** P0-18 对应 NFR-P-3、NFR-P-5、NFR-P-6（均为 Platform Management）、NFR-M-1、CK-12。本次负责 AC2 的前端展示部分及 AC3 的审批状态展示部分。AC1 真实草稿到生效、AC2 服务端拒绝自批、AC3 准备/激活结果仍需要对应服务与真实浏览器到 API 的联调证据。

从远端开发集成备份开始。若开始时分支已前移，记录实际起点。使用独立 clone 或工作树。

```sh
git fetch origin refs/heads/dev-juli
git switch -c contrib/p0-18-governance-ui FETCH_HEAD
git rev-parse HEAD
```

- **现在做。** 在 `admin-console/src/components/ApprovalChainViewer.tsx` 使用已有 props 展示审批步骤、当前步骤和职责分离阻断原因。核对 pending、approved、rejected、escalated 是否能由用户和辅助技术辨别。状态与阻断原因应属于正确的步骤，已批准的步骤不能显示为配置已生效。优先补真实组件测试，只修复可观察到的展示缺口。
- **可改文件。** 上述组件、必要的既有中英文词条、新的 `admin-console/e2e/components/approval-chain.component.spec.ts` 及其专用 fixture。参照相邻的 `masked-field.component.spec.ts` 挂载生产组件。保留原有页面冒烟测试；fixture 仅使用合成数据。
- **契约就绪后再做。** 与协调人确认已发布的响应字段、实际页面入口及责任范围后，再接入 `admin-console/src/pages/sc/index.tsx`。由服务端提供权限、审批与发布状态；核对拒绝后的原因显示，以及批准、准备、生效之间的区别。使用真实开发 API 验证自批被拒和重新加载后状态一致。服务未就绪时，组件交付可以单独审核。降级规则矩阵、商品／客户抽屉仍按原计划留到各自模块。
- **范围边界。** 本次不改变后端权限、审批规则、公共 API、数据库、全局 CI 或依赖。不要用浏览器本地开关、默认身份或模拟成功响应补齐真实业务流程。

在自己的 clone 中，使用 CI 同版 Node 20，从 `admin-console/` 执行：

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

验收至少核对当前步骤、批准与拒绝状态、阻断原因只出现在对应步骤、切换输入后旧状态消失。交付实际测试名和结果，并将组件测试、模拟响应和真实 API 联调证据分别标明。后续页面接入时补真实联调；组件测试通过只代表本次展示范围。

## 推送、审核、合并

1. 一项交付一个分支。开始前记录 base SHA，只修改分配的文件；如主线已覆盖该工作，提供等价断言或提交证据即可。需要改共享接口或生产逻辑时先记录原因，交协调人处理。
2. 在任务分支提交后执行 `git diff --check <base-SHA> HEAD` 并核对 `git diff --stat <base-SHA> HEAD`。有代码交付时从对应分支执行 `git push -u origin HEAD`，返回分支链接和完整 HEAD SHA。仅推送自己的任务分支，保留提交历史。P0-10 的 base 尚未集成时，使用分支和固定 SHA 交审，可避免针对 dev-juli 的 PR 混入整条候选历史。
3. **交付消息**写明任务/AC、基线与 HEAD、改动文件、场景 → 测试名 → 业务断言、运行环境和命令、执行/失败/跳过数、仍待联调的范围。只附必要的失败摘录或可访问报告位置，不提交缓存、构建目录、凭据或真实客户数据。
4. **Codex 审核，Codex 合并。** 协调人核实远端 SHA，只审本次差异，在独立工作树复跑相应测试。需修改时同事在原分支追加提交，回复新 SHA，再审。通过后由 Codex 记录批准的 SHA，确认所有将被带入的提交都属于已审核范围，再按既有流程合入本地 `codex/ce-integration`。P0-10 基线未就绪时保留候选，或仅将获审测试移植到对应候选并复审新 SHA。不得整合来源备份或 main 分支。
5. 协调人在合并结果上复跑相关检查，记录集成 SHA、结果和遗留门槛，再按既有流程快进备份到 `dev-juli`。遇到冲突或门禁失败，记录影响并修正复验。只有协调人更新 `tasks.json` 与检查点；局部交付不关闭整项 P0。
