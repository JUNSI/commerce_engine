# External Spokes & Capability Roadmap v1.0

- **Date**: 2026-12-23
- **Status**: Proposed（待评审冻结后转 Confirmed）
- **Baseline**: `4791862e fix(trace): honest not-found outcome and traceId input guidance`
- **输入**: 目标架构图（DTC touchpoints / Marketplace / Social / MyAccess / OCP / CRM / Payment / Anti-fraud / Product Customization / Carrier / Notification / Documents / OMS）与当前平台匹配度分析（见会话结论与 `contracts/dependencies.yaml` lifecycle）。
- **原则**: 不拆微服务、不引入 Consul、不伪造健康/成功、不削弱租户/Maison 隔离；所有高风险变更默认关闭（feature flag / conditional service / module gate），渐进暴露、可回滚。

## 0. 现状结论（摘要）

- **结构匹配**：Commerce Engine 核心 = 4 Runtime + Admin BFF + adapter-framework + outbox/inbox；Integration Runtime 承担外部 spokes 枢纽。
- **主要缺口**：外部系统多为模拟/合成种子/已退役适配器（OMS、PSP、CRM、OCP/BTQ、Carrier、Anti-fraud）；Notification / Documents(fapiao) / Product Customization / Social login / MyAccess / 新渠道（mini-program、Pop-up/Family）/ 第二 Marketplace 未接入或未建模。
- **已具备（图上未画）**：治理面（政策发布/审批/配置/审计/RBAC）、连续性决策、RMA、对账、可观测性、K8s+GitOps+服务目录、多租户隔离。

## 1. 阶段与里程碑

| 阶段 | 目标 | 里程碑 | 预估 |
|---|---|---|---|
| Phase 0 决策与基线 | spokes 去留/接入方式冻结；模拟→真实验收标准 | M0 决策冻结 | 1 周 / 5 人日 |
| Phase 1 真实接入（P0） | OMS/PSP/主数据/CRM/反欺诈 真实接通 | M1 sandbox 全链路；M2 主数据+身份+风控 | 4–6 周 / 30–40 人日 |
| Phase 2 业务覆盖（P1） | 渠道/Marketplace/Social/MyAccess/通知/单据/定制/Carrier | M3 业务 spokes 齐备 | 4–6 周 / 35–45 人日 |
| Phase 3 治理与退役（P2） | retired 域去留、事件总线/DR/SLO 演练、文档同步 | M4 生产切换+演练闭环 | 2–3 周 / 12–18 人日 |

每个工作项统一走：`Plan → git tag 基线 → Implement → Compile → Test → Harness → Web E2E → Commit`；数据库迁移幂等（`IF NOT EXISTS`）；i18n parity + 响应式 + a11y；变更写入 `DECISIONS.md`。

## 2. Phase 0 — 决策与基线（不改业务代码）

| ID | 内容 | 产出 | 验收 |
|---|---|---|---|
| R0.1 | spokes 去留 ADR：notification / fapiao / retail-document / detection / customization / social / MyAccess / OCP / carrier → 「接入 / 嵌入 Runtime / 条件服务 / 退役」四选一 | DECISIONS 条目 + `dependencies.yaml` lifecycle 更新 | 评审通过；清单与图一致 |
| R0.2 | 模拟→真实接入清单与验收标准：sandbox 凭证、映射版本、对账口径、SLO、降级语义 | `docs/operations/INTEGRATION_LIVE_READINESS.md` | 每项有 sandbox→staging→prod 路径与回滚开关 |
| R0.3 | 模型扩展设计：渠道枚举（mini-program/pop-up/family）、social IdP（Keycloak broker）、MyAccess（SCIM/webhook）、定制旅程数据模型 | 设计评审记录 | 不破坏现有 web/crc/retail 与政策渠道模型 |

## 3. Phase 1 — 真实接入（P0）

| ID | 范围 | 开关（默认 false） | 关键验收 | 回滚 |
|---|---|---|---|---|
| R1.1 OMS live | Baison/Baozun 真实端点；handoff/sync/stock update/availability；BTQ/库存双向对账 | `ce.integration.oms.live-enabled` | sandbox 全链路；库存双向一致；来源标记非模拟；审计完整 | flag 关→回模拟并显式标记 |
| R1.2 PSP live | 支付宝/微信/银联 production 凭证引用（`secret:`）；回调验签+幂等；退款/对账 | `ce.payment.live-enabled` | sandbox 支付/退款/对账通过；未知结果走连续性决策 | flag 关 |
| R1.3 OCP/BTQ 主数据 | 增量同步+幂等 upsert；只读投影；来源标记 OCP/BTQ | `ce.masterdata.ocp.enabled` | 投影来源非 SYNTHETIC；同步延迟 SLO；失败显式降级 | flag 关→合成种子显式标记 |
| R1.4 CRM 身份 live | 客户身份校验真实返回；失败明确降级 | `ce.integration.crm.live-enabled` | 身份校验真实；降级不伪造 | flag 关 |
| R1.5 Anti-fraud | 按 R0.1 决策：外接 detection live 或内部 risk 加固（去掉生产模拟 PASS 默认） | `ce.risk.live-enabled` / 内部加固无开关 | 生产默认非模拟；风控不可用→明确拒绝/待确认 | flag 关 / revert |

横切：凭证仅非秘密引用（`env:/config:/secret:`）；映射配置版本化+声明式导入+审计；每个 spoke 增加 contract test + SLO 告警；E2E 覆盖 sandbox 与降级两态。

## 4. Phase 2 — 业务覆盖（P1）

| ID | 范围 | 开关 | 关键验收 |
|---|---|---|---|
| R2.1 渠道扩展 | mini-program / Pop-up / Family sales 进入渠道枚举、能力矩阵、政策渠道、销售工作区；幂等迁移 | `ce.channels.extended-enabled` | 旧三渠道行为不变；新渠道能力/政策可配置 |
| R2.2 Marketplace#2 + Social login | adapter-framework 新市场连接器；Keycloak social broker | `ce.marketplace.second-enabled` / IdP 配置 | 新市场订单/库存流沙箱通；social 登录走 SSO 审计 |
| R2.3 MyAccess | SCIM/webhook → RBAC/角色同步；入离职自动启停 | `ce.identity.myaccess.enabled` | 入职授权/离职回收自动；本地 RBAC 兜底 |
| R2.4 Notification | 嵌入 management-runtime 或条件服务；模板/渠道/重试/审计 | `ce.notification.enabled` | 关键事件通知可达；失败重试+DLQ 可观测 |
| R2.5 Documents/fapiao | 按决策接入 provider adapter+发票状态机，或退役并更新图/依赖/导航 | `ce.fapiao.enabled` | 接入：发票申请/状态/重复校验真实；退役：无残留入口 |
| R2.6 Product Customization | 定制选项→报价校验→订单行属性→OMS 传递 | `ce.customization.enabled` | 定制旅程沙箱通；价格/库存校验不绕过 |
| R2.7 Carrier live | 地址校验/取件预约/配送追踪真实端点 | `ce.carrier.live-enabled` | 预约/追踪真实；失败明确降级 |

## 5. Phase 3 — 治理与退役（P2）

| ID | 范围 | 验收 |
|---|---|---|
| R3.1 | retired 域去留执行（subscription/retail-document/scheduler/import-export），按 `LEGACY_SERVICE_ARCHIVAL_PLAN.md` | 导航/依赖/文档无残留；归档可恢复 |
| R3.2 | 事件总线生产启用演练（RabbitMQ outbox/inbox/DLQ + chaos） | 演练报告；DLQ 告警闭环 |
| R3.3 | SLO/告警/DR/密钥轮换演练闭环 | 按 `RUNTIME_SLO_OBSERVABILITY.md` / `MULTI_CLUSTER_DR_AND_SECRET_ROTATION.md` 演练通过 |
| R3.4 | 架构图/依赖清单/服务目录/DECISIONS 同步 | 图与实现一致；服务目录 lifecycle 准确 |

## 6. 风险与缓解

- **外部凭证/合规**：仅非秘密引用 + 密钥轮换 runbook；sandbox 先行。
- **映射差异/库存一致性**：映射版本化 + 双向对账 job + 差异工单。
- **渠道模型迁移**：幂等迁移 + 旧渠道回归 E2E + flag 渐进。
- **通知/发票合规**：模板审计 + 税务校验；失败不伪造成功。
- **范围蔓延**：每阶段冻结 scope；新增 spoke 走 R0.1 决策流程。

## 7. 明确不做

- 不拆细粒度微服务、不引入 Consul/额外注册中心。
- 不伪造健康/成功/库存；模拟源始终显式标记。
- 不削弱租户/Maison 隔离与权限矩阵。
- 不在本路线内重写 Admin Console 信息架构（另见 UX/trim 决策）。

## 8. 验收矩阵（M4 出口）

- 所有 P0 spokes 真实接通或明确退役决策落地；生产无模拟默认 PASS。
- 渠道/市场/社交/员工/通知/单据/定制/Carrier 按决策齐备或退役。
- 事件总线/DR/SLO 演练通过；文档/图/依赖/服务目录一致。
- 全量 harness + Playwright + 本地 H2 smoke 通过；每个变更可 flag/revert 回滚。
