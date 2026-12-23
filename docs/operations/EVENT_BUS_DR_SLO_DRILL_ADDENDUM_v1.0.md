# Event Bus / DR / SLO Drill Addendum v1.0

- **Date**: 2026-12-23
- **Status**: Proposed（演练需 staging/生产窗口，本地仅能做静态与单元级验证）
- **关联**: `EXTERNAL_SPOKES_AND_CAPABILITY_ROADMAP_v1.0.md` R3.2 / R3.3；`RUNTIME_SLO_OBSERVABILITY.md`、`CHAOS_DRILLS.md`、`HA_AND_BACKUP_RESTORE_RUNBOOK.md`、`MULTI_CLUSTER_DR_AND_SECRET_ROTATION.md`

## 1. 范围与前提

- 事件总线（RabbitMQ outbox/inbox/DLQ）生产启用演练；本地 H2 栈默认 `CE_RABBIT_TOPOLOGY_ENABLED=false / CE_INBOX_ENABLED=false / CE_OUTBOX_RELAY_ENABLED=false`，**本地不能代表生产事件路径**。
- DR/密钥轮换/SLO 告警闭环演练需 staging 或生产窗口；本文给出可执行 checklist 与出口标准，不伪造演练结果。

## 2. 事件总线启用演练（R3.2）

前置：staging 部署 RabbitMQ + 各 runtime `CE_INBOX_ENABLED=true / CE_OUTBOX_RELAY_ENABLED=true`；DLQ 告警规则已加载（`deploy/observability` SLO 规则）。

| # | 步骤 | 出口标准 |
|---|---|---|
| 1 | 基线快照：outbox pending / oldest age、inbox pending、DLQ unresolved 指标 | 指标存在且为 0 或已知基线 |
| 2 | 正常流：创建订单→支付回调→RMA，观察 outbox→inbox 投递 | 事件端到端可见；无重复副作用（幂等键生效） |
| 3 | 故障注入：暂停 consumer / 断开 RabbitMQ（chaos） | outbox 积压告警触发；恢复后自动补投；无丢失 |
| 4 | 毒消息：注入不可处理事件 | 进入 DLQ；DLQ 告警触发；人工重放流程可用 |
| 5 | 回滚：关闭 relay/inbox 开关 | 系统回到同步路径且显式标记降级；无静默丢事件 |

## 3. DR / 密钥轮换 / SLO 闭环（R3.3）

| # | 步骤 | 出口标准 |
|---|---|---|
| 1 | 备份→恢复演练（按 HA runbook） | RPO/RTO 达标；恢复后数据一致校验通过 |
| 2 | 多集群切换演练（按 DR runbook） | 切换后租户隔离/权限/审计完整；DNS/Service 指向正确 |
| 3 | HMAC/JWT/内部 token 轮换（按轮换 runbook） | 轮换期间无 401 风暴；旧 token 过期后拒绝 |
| 4 | SLO 告警闭环：注入延迟/错误率 | 告警触发→认领→处置→复盘记录完整 |
| 5 | 服务目录/依赖清单一致性核对 | lifecycle 与真实部署一致；无模拟冒充 live |

## 4. 本地可验证部分（已完成/可做）

- 单元/集成测试：outbox/inbox 幂等与补偿逻辑（既有测试，Docker 依赖项除外）。
- 静态：harness 治理资产校验、SLO 规则/仪表盘 provisioning 校验。
- 明确记录：本地无 Docker/RabbitMQ/集群，**演练结论不得在本地出具**。

## 5. 记录要求

每次演练产出：时间窗、环境、注入项、指标截图/导出、告警与处置时间线、结论与回滚验证；归档至 `docs/operations/drills/` 并在 DECISIONS 记录。
