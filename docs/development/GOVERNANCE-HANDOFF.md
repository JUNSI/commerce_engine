# CE-Governance · Astra B 开工单

[认领 #2](https://github.com/JUNSI/commerce_engine/issues/2) · [协作规则及首次建分支](TEAM.md) · [计划](VERSION-S.md) · [台账](tasks.json) · [门禁](EXECUTION.md)

## 启动指令

独立电脑、账号与 clone。6.3 Astra、Standard，常规 Medium，当前权限隔离、发布安全及关键独立审核用 High。已有本角色 Goal 时直接续用。首次可复制：

```text
/goal 作为 CE-Governance 在 JUNSI/commerce_engine 按 dev-juli 的 AGENTS.md、docs/development/TEAM.md 和 GOVERNANCE-HANDOFF.md 开发 Version S。先认领 #2，比对 P0-06 Management 现有候选与集成差异，和 Core 对齐写入范围，实际补缺、测试和交审。按依赖继续配置、审批、发布、政策及连续性决策。独立审核 Core 交易增量与 #4 审批组件。获准在本仓库推自己的分支，直接创建和回复 Issue、PR，请求审核并互审。检查点查增量，阻塞即记录并继续独立项。角色交付及审核完成后汇报；仅余外部阻塞时列明解锁条件。不得代 Core 集成、改总台账、碰生产或扩大业务范围。
```

## 第一包 · VS-03 / P0-06

用最新 `origin/dev-juli` 新建 `contrib/governance/vs-03-management-scope`。先在 #2 回复实际基线，向 [Core #5](https://github.com/JUNSI/commerce_engine/issues/5) 确认在审增量。读 [CHECKPOINT](CHECKPOINT.md) 的当前结果。检查旧候选仅用于识别缺口，**不要将 dev-juli-checkout 合进任务分支**。

```sh
git fetch origin
git rev-parse origin/dev-juli origin/dev-juli-checkout
git diff --stat origin/dev-juli...8b4a2b7c -- services/admin-bff-service
git show --stat d52ca02d 018079b9 84e8d4e6
python3 scripts/ce_harness.py show P0-06
```

上列候选可从已知 `dev-juli-checkout@c7554361` 的历史核对。缺少提交时先查 fetch 范围，向 Core 获取限定差异。不要从过期基线重写已有实现。

| 入口 | 先复用什么 | 仅对缺口举证和修改 |
|---|---|---|
| `services/admin-bff-service` | `d6b43a02 → 8b4a2b7c` 的 DataPermissionService、PermissionInterceptor、Review Mode 和 `d52ca02d` 线程测试由 Core 先审集成 | AC2 空范围、缺失/空白权限声明、Group 不默认读业务数据，检查保护路径和绕过方式 |
| `apps/management-runtime`、`services/configuration-service` | `018079b9` 草稿授权、`84e8d4e6` 精确分配。检查 configuration、authorization、orders、reporting | AC1 同键跨租户、越权读写、导出、切换范围后的缓存及异步隔离。覆盖拒绝和故障，不凭参数授予身份 |
| 身份与出口 | Core 本地 `7a0ab722` 已验证三应用订单详情 HTTP 同一工作线程 A → B → 匿名 → A | AC3 检查其他入口是否仍有上下文残留。引用已覆盖断言，不重写订单 E2E，不以此关闭完整 06 |

先把入口、已覆盖断言、缺口与拟改路径回复在 #2，认领与 Core 无重叠的最小修复。需要尚未集成的代码时先补独立负例、准备契约样例或审 #4。Core 维护共同认证、原候选、跨应用 E2E 和迁移分配。不得放宽 checkout 授权。

## 验证与交审

JDK 17、Maven Wrapper、Docker/Testcontainers、本地 MySQL 8 和 RabbitMQ。Docker 29 可加 `-Dapi.version=1.44`。按实际影响选择：

```sh
make harness-doctor
./mvnw -B -ntp -pl services/admin-bff-service -am test
python3 scripts/ce_harness.py junit services/admin-bff-service/target/surefire-reports --suite VerifiedAdminRequestTest
./mvnw -B -ntp -pl apps/management-runtime -am test
python3 scripts/ce_harness.py junit apps/management-runtime/target/surefire-reports --suite ManagementRuntimeStartupTest
```

记录实际执行的方法、通过/失败/跳过及前置缺失。原服务测试通过不证明新候选入口已执行。对受影响的权限增加直调、伪造范围、空授权及撤销验证。Platform 独立审，授权和跨域契约交 Core 终审。审核自己参与的实现时换独立人选。

## 后续按依赖放行

1. VS-09 / 14 在 04、06 后。Group 约束、Maison 继承、授权覆盖、未设置与关闭，服务端拒绝越权。向 Frontend 提供 VS-21/22 三渠道矩阵的类型、来源及异常样例。
2. VS-10 / 15 在 05、06、14 后；16 在 09、10、14、15 后；17 在 16 后。验证草稿无线上影响、UI 与 API 自批拒绝、基线变化重审、就绪才激活、回滚新版本、管理离线或重启时固定既有交易版本。
3. VS-11/12 / 18 在 14～17 后正式接入。向 Platform 和 Core 提供支付资格、决策依据和版本，向 Frontend 提供正式与草稿比较、审批状态。模拟不得扣款、锁库、建单。复验 S-AC02～06。
4. VS-17/19 / 25 在 08、14、17、12、21、24 后。消费 Platform 的外部事实，返回已批准的操作、策略版本及原因，交 Core 执行。严格区分缺货、超时、未知和鉴权失败。S 不启用限额接单、自动恢复或伪造成功。参与 S-AC01、11、12。
