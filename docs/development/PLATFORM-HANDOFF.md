# CE-Platform · Astra A 开工单

[认领 #1](https://github.com/JUNSI/commerce_engine/issues/1) · [协作规则与首次建分支](TEAM.md) · [计划](VERSION-S.md) · [原台账](tasks.json) · [门禁](EXECUTION.md)

## 启动指令

在本人独立 clone 的 Codex 中使用 6.3 Astra、Standard，常规 Medium，支付、隔离、架构或独立关键审核用 High。已有本角色 Goal 时直接续用。首次可复制：

```text
/goal 作为 CE-Platform 在 JUNSI/commerce_engine 按 dev-juli 的 AGENTS.md、docs/development/TEAM.md 和 PLATFORM-HANDOFF.md 开发 Version S。先认领 #1，核对 VS-01 的 Payment 启动与迁移，在自己的分支实际复现、修复、测试及交审。继续 Inventory、Adapter、CI、Integration 和 Payment 的已放行工作，独立审核 Governance。获准在此仓库推自己的任务分支，创建和回复 Issue、PR，直接沟通并互审。按检查点读增量，阻塞即记录并继续可执行项。完成角色范围及审核交接后汇报；仅余外部阻塞时列明解锁条件。不得代 Core 集成、改总台账、碰生产、改写历史或扩大业务范围。
```

## 先做 VS-01 · P0-01/02/03

从最新 `origin/dev-juli` 新建 `contrib/platform/vs-01-payment-startup`。在 #1 回复实际基线和修改范围。先读 [CHECKPOINT](CHECKPOINT.md) 顶部及与 Payment 相关的记录，向 [Core #5](https://github.com/JUNSI/commerce_engine/issues/5) 核对下列本机候选。异机看不到时先复现原门禁，无需等候或重新制作同一补丁。

| 顺序 | 入口与已知情况 | 交付标准 |
|---|---|---|
| 1. Payment | `services/payment-service`、`apps/payment-runtime`。旧通用 Flyway 路径 Payment 与 Adapter Framework 同占 V1，另有重复 V3。Core 本地 `3093aaa` 只修服务测试 | 先列受支持入口和消费者，按 D-10 复现原 HTTP 创建回读、预授权取消。保留退款待处理及原商户断言。真 MySQL 验空库、升级、重启、金额与关联不变、未知历史拒绝。区分旧 HTTP、目标运行时和未实现的 PSP 行为 |
| 2. Inventory | `services/inventory-service`、Commerce 库存投影。重复 V3、路径单复数与 ACTIVE/RESERVED 有差异。状态候选 `c1b1a63` | 对照冻结契约、现有消费者和 owner，保留回归。不能把 CE 变成库存分配/锁库方，不能只改期望值让旧测试通过 |
| 3. Adapter | `adapters/oms-sap-adapter`、`adapters/adapter-framework`、`apps/integration-runtime`。诊断 `bf85a21` 补驱动后仍缺 Outbox 列 | 先证明一个代表性启动、迁移及可靠 Outbox 一致，查清部署与调用方再扩展。禁止批量复制测试覆盖配置、关闭校验或调用真实供应商 |
| 4. 工程门禁 | 根 POM、构建、`.github/workflows/ci.yml`、依赖、Spectral、DAST 与覆盖率 | 可在阻塞时提前开独立 PR。当前 PR 目标缺 dev-juli，补受影响路径触发与失败可见性，验证文档、应用、迁移与契约变更的正反例，保留现有 push、全量和 30% 门禁。无 workflow 权限时交差异给 Core，不改账号授权 |

每项单独交审。Core 负责旧 Order 重复提交、历史告警的私下协调和迁移编号。扫描仅用脱敏证据，不传播凭据，不整类忽略，不改历史。变更已应用 SQL、公共契约或退休仍有消费者的入口前，将证据和影响交 Core。

## 本地验证起点

在自己的非生产环境使用 JDK 17、Maven Wrapper、Docker/Testcontainers、MySQL 8、RabbitMQ。Docker 29 可按仓库方式加 `-Dapi.version=1.44`。不同机器不要复制 Core 的绝对路径、缓存或凭据。

```sh
make harness-doctor
python3 scripts/ce_harness.py show P0-01
./mvnw -B -ntp -pl services/payment-service -am test
python3 scripts/ce_harness.py junit services/payment-service/target/surefire-reports --suite PaymentIntegrationTest
./mvnw -B -ntp -pl apps/payment-runtime -am test
python3 scripts/ce_harness.py junit apps/payment-runtime/target/surefire-reports --suite PaymentRuntimeStartupTest
```

逐条记录退出码、当前 SHA、实际发现的套件、跳过和首个失败。上游停止时不读旧报告冒充当次执行。必要时定向隔离排查，保留原完整门禁。涉及 SQL 增补真实升级及失败测试。现有护栏、负控和最终 clean verify 见执行规则。

## 后续工作

- VS-13/14/15：P0-24 依赖 04/06/08/10。先用 P0-08 的非生产边界准备两套 OMS 样例。向 Governance 发库存来源、有效期、货权、节点与故障分类，向 Frontend 发授权连接及操作状态样例。验证同 SKU 隔离、明确缺货、超时、错配、恢复与生产禁用模拟。
- VS-16：P0-21 依赖 07/08/12/17，22 依赖 09/10/21。Payment 独占 PSP。与 Core 对齐固定报价、商户、原引用，与 Governance 对齐资格。验签、重复回调一次效果、拒绝和 UNKNOWN 查询，不能要求重复支付。
- VS-17/19：提供外部事实及脱敏引用，Governance 决定政策，Core 执行。支持 S-AC09～12。按 [团队交审规则](TEAM.md) 交 Core 审，未经独立复核不得标记通过。
