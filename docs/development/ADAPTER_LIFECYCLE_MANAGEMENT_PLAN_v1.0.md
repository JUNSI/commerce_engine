# 适配器全生命周期管理规划 v1.0（上线 / 下线 / 编辑 / 切换 / 配置）

- 状态：Phase 1 + Phase 2 已落地（D-145）；Phase 3（Payment 域协同）仍另立项
- 日期：2026-12-23
- 关联决策：D-131/D-132（连接器单语法）、D-141（按类型子菜单）、D-142（声明式配置编辑器）、D-143（卡片级配置入口）
- 范围：Integration Runtime 拥有的适配器类型 `oms / logistics / sap / crm / channel`。**支付（payment）连接器归 Payment Runtime 所有，本规划不改动其只读边界**（支付上下线/配置在交易管理·支付域治理）。

## 0. 现状盘点（先纠正"只有只读"的印象）

| 能力 | 现状 | 入口 |
|---|---|---|
| 查看/监控 | ✅ 已实现 | 目录卡片、运行与治理、连接器监控详情页 |
| 编辑/配置（字段级） | ✅ 已实现（声明式 validate→apply，开关门控） | 卡片「配置」、详情抽屉「配置」 |
| 新建连接器 | ✅ 已实现（声明式 CREATE，开关门控） | 目录「新建连接器」 |
| 切换（OMS 绑定切换） | ✅ 已实现（健康门+确认+审计） | OMS 绑定矩阵/运行行「切换」 |
| 健康探测 | ✅ 已实现（开关门控） | 运行「探测」/「探测全部」 |
| **上线/下线（启用/停用）** | ❌ **缺失**：无独立生命周期字段与端点；`status='disabled'` 仅被识别为健康态，配置 apply 可写 status 但把"健康"与"启停"混在一起 | 无 |
| 退役/归档 | ❌ 缺失（连接器无 retire 语义；服务目录归档是契约元数据，非连接器） | 无 |
| 批量操作 / 操作历史（启停） | ❌ 缺失 | 无 |

结论：平台**并非只读**；缺的是"启停/退役"这一层生命周期治理，以及把已有编辑/切换/配置能力在每类适配器页面上组织成完整操作面。

## 1. 目标能力矩阵（按类型）

| 操作 | oms | logistics | sap | crm | channel | payment |
|---|---|---|---|---|---|---|
| 查看/监控 | ✅ | ✅ | ✅ | ✅ | ✅ | ✅(只读) |
| 编辑/配置 | ✅ | ✅ | ✅ | ✅ | ✅ | ❌(Payment 域) |
| 新建 | ✅ | ✅ | ✅ | ✅ | ✅ | ❌ |
| 上线（启用） | ✅ | ✅ | ✅ | ✅ | ✅ | ❌ |
| 下线（停用） | ✅ | ✅ | ✅ | ✅ | ✅ | ❌ |
| 切换（绑定） | ✅(OMS) | — | — | — | — | ❌ |
| 探测 | ✅ | ✅ | ✅ | ✅ | ✅ | ❌ |
| 退役/归档 | Phase 2 | Phase 2 | Phase 2 | Phase 2 | Phase 2 | ❌ |

## 2. 数据模型与迁移（幂等）

新增 **生命周期字段，与健康状态分离**：
- `connector_instances.enabled BOOLEAN NOT NULL DEFAULT TRUE`（按环境启停；一个连接器多实例可分别启停）
- `connector_instances.lifecycle_changed_at / lifecycle_changed_by`（审计冗余，便于列表展示）
- 可选 `connectors.retired BOOLEAN DEFAULT FALSE`（Phase 2 退役；退役后只读、不可启用）
- 迁移 `V10__connector_lifecycle.sql`：`ALTER TABLE ... ADD COLUMN IF NOT EXISTS ...`（H2/MySQL 幂等写法），回填 `enabled=TRUE`。
- 语义：`enabled=false` ⇒ landscape `effectiveStatus='disabled'`、`healthGate=DISABLED`、不可切换/不可探测（跳过）、目录显示「已停用」徽标；`enabled=true` 不改变健康结论（健康仍由探测/种子决定）。
- **不**复用 `status` 表达启停，避免健康与生命周期混淆；`status` 继续表示健康/存储健康态。

## 3. 后端 API 设计（Integration Runtime）

权限：复用 `ic:adapter:config`（启停属配置治理）或新增 `ic:adapter:lifecycle`（推荐新增，便于细分授权；Role 矩阵同步）。开关：`ce.integration.lifecycle.enabled`（默认 false，fail-closed）。

- `POST /api/v1/integrations/connectors/{connectorId}/lifecycle`
  - body：`{ instanceId?, environment?, action: 'enable'|'disable', reason: string(必填,≤500), acknowledgeUnhealthy?: boolean }`
  - 校验：租户/Maison scope；连接器存在且非 payment/非 retired；instance 归属校验；`reason` 必填。
  - **启用健康门**：`action=enable` 时若最近探测非 healthy 且非 simulated，要求 `acknowledgeUnhealthy=true`（与 OMS 切换同语义），否则 409 `HEALTH_ACK_REQUIRED`；simulated 连接器允许启用但标记 simulated。
  - **停用保护**：若该 instance 是当前 OMS 绑定（bound）且 `action=disable`，拒绝 409 `BOUND_CANNOT_DISABLE`（需先切换），防止把在用绑定下线。
  - 幂等：重复 enable/disable 返回当前状态 + `idempotent:true`，不重复写审计。
  - 审计：`CONNECTOR_LIFECYCLE`（ENABLE/DISABLE）写 IntegrationAuditBridge + SIEM；记录 actor/reason/traceId。
  - 响应：`{ connectorId, instanceId, environment, enabled, effectiveStatus, healthGate, idempotent, operatedBy, operatedAt }`
- `GET /api/v1/integrations/connectors/{connectorId}/lifecycle/history?limit=`（Phase 2；Phase 1 可复用 operations 事件）
- landscape 视图补充字段：`enabled`、`lifecycleChangedAt/By`；`storedStatus` 保持健康语义。
- 配置 apply 兼容：声明式 payload 增加可选 `enabled`（默认 true）；apply 时同步 lifecycle 字段并审计（与 lifecycle 端点同一审计动作类型）。

## 4. 前端设计（每类适配器子菜单 = 完整操作面）

每个类型页（OMS 融合页 / 支付除外的类型页）工具栏 + 卡片操作：
- 卡片操作（Maison、有权限）：`配置`（已有）、`上线/下线`（按 enabled 切换文案）、`探测`、`切换`(仅 OMS)、`查看详情`、`监控`。
- 状态徽标：`已启用/已停用`（生命周期）+ 健康徽标（healthy/unhealthy/未探测/模拟）分离展示；停用卡片灰化但保留查看/监控。
- 过滤器：新增 `全部/已启用/已停用`（与现有健康过滤并列）。
- 确认对话框：下线需填 reason；启用若非健康需勾选"知晓未健康仍启用"；展示影响（绑定/探测/切换将被跳过）。
- 集团工作空间：启停按钮禁用 + tooltip（同 D-143 配置禁用态）；无权限隐藏。
- 开关关闭（lifecycle flag=false）：启停按钮禁用 + 提示 `CE_INTEGRATION_LIFECYCLE_ENABLED`；配置/切换/探测不受影响。
- 操作成功后刷新 landscape + 顶部成功横幅（复用 actionMessage）+ 操作时间线出现 CONNECTOR_LIFECYCLE 事件。
- 运行与治理行：同步增加 上线/下线 快捷操作（Maison）。

## 5. 权限 / 开关 / 租户 / 回滚

- 权限：`ic:adapter:lifecycle`（新增）加入 Role 矩阵（integrator/sys_admin 等）；前端 `usePermission` 门控；后端 `@RequirePermission`。
- 开关：`ce.integration.lifecycle.enabled` 默认 false；Helm values 默认 "false"；本地验证脚本可开启做真栈自检。
- 租户：所有端点 `TransactionScopeContext.require()`；instance/connector 归属校验；集团只读。
- 回滚：flag 关闭即隐藏/禁用启停；迁移为 additive（ADD COLUMN IF NOT EXISTS），revert 代码不破坏数据。

## 6. 分期落地

- **Phase 1（已落地）**：V10 迁移 + lifecycle 端点 + landscape enabled 字段 + 前端卡片/运行行 上线/下线 + 过滤器 + 确认/健康门/绑定保护 + 审计 + i18n + mock/e2e/smoke + 决策记录。
- **Phase 2（已落地）**：退役/归档（retired 只读）、启停历史（连接器监控页）、批量启停（带逐条结果）、配置 apply 的 enabled 同步与 retired 拒绝。
- **Phase 3（跨域，另立项）**：Payment Runtime 连接器的上下线/配置协同（交易管理·支付域），不在本规划改动只读边界。

## 7. 验收与测试

- 后端：lifecycle 端点单测（启用健康门/ack、绑定保护、幂等、审计、权限、scope、flag fail-closed）；integration-runtime 全量测试绿。
- 前端：e2e（Maison 启用/停用+确认+徽标+过滤；集团禁用；无权限隐藏；flag 关闭禁用；payment 无启停；OMS 绑定不可下线）；a11y/溢出扫描含新按钮。
- 真栈 smoke：默认 flag 关闭回归 + 开启后 启用→停用→启用 闭环（含审计横幅），仅故意 mock 403。
- 视觉：双空间截图确认 已启用/已停用 徽标与操作面。

## 8. 风险与缓解

- 误下线在用绑定 → 绑定保护 409 + 确认文案明示。
- 启用未健康连接器 → 健康门 + 显式 ack（与切换一致）。
- 健康/生命周期混淆 → 字段分离 + 徽标分离 + 文档。
- 权限过宽 → 新增 lifecycle 权限细分 + 默认 flag 关闭渐进暴露。
