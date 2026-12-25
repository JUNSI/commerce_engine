# Commerce Engine 平台核心能力补全改造执行记录 v1.0

- **Plan**: `PLATFORM_CORE_TRANSFORMATION_PLAN_v1.0.md`（冻结基线，实施过程中未修改计划文件）
- **Baseline**: `81f0e898`（基线标签 `v2026-12-25-pre-platform-transformation`）
- **Started / Completed**: 2026-12-25
- **Status**: Completed（本地、单元、mock 数据、mock 外部 API、Web E2E、真栈 H2 smoke 全部通过；生产外部凭证/真实沙箱地址仅需环境注入，不在仓库内）

## 1. 进度清单（全部完成）

| 工作包 | 状态 | 实施要点 | 验证证据 |
|---|---|---|---|
| A-01 权限目录单一事实源 | DONE | `contracts/permissions/catalog.yaml`（66 键，含风险/step-up/模块）；`PermissionCatalog` Java 元数据；`PermissionController` 返回 risk/stepUpRequired；`scripts/check_permission_catalog.py` 纳入 harness 校验 Role/前端/控制器/Java 高风险列表一致性 | catalog 校验 OK；`make harness-check` PASS；`PermissionCatalogStepUpTest` |
| A-02 高风险操作 Step-up / MFA | DONE | 新增 `RequireStepUp` 注解 + `PermissionCatalog.requiresStepUp` 自动判定；Runtime/Admin BFF/Integration PermissionInterceptor 对 20 个高风险权限强制 JWT `acr=mfa` / `amr`；非 MFA 返回 403 `STEP_UP_REQUIRED` | `PermissionCatalogStepUpTest`、`IntegrationPermissionStepUpTest`；真栈 non-MFA integrator token → 403 `STEP_UP_REQUIRED`，MFA admin → 放行 |
| A-03 员工生命周期与即时失效 | DONE | 管理运行时 SCIM 2.0 Users（GET/POST/PATCH/DELETE）、HMAC 签名 Webhook、离职调 admin-bff 内部吊销（内部 token + 可选 HMAC 签名）；admin-bff `revoked_identities` 表 + 认证拒绝；幂等迁移 `V10__identity_revocations.sql`；SIEM 审计失败事件 | `StaffSyncServiceTest`、`StaffSyncScimWebhookTest`；真栈 SCIM/签名 webhook/离职后原 JWT 立即 401 |
| A-04 服务间零信任 | DONE | `InternalServiceAuth` HMAC-SHA256 canonical 签名（serviceId/scope/method/path/timestamp/body哈希、时间窗、scope 校验）；内部吊销端点启用签名开关默认 false 校验；`ServiceScopeGrants` 扩展 `sync:write`/`identity:sync`/`event:replay` 与 worker 角色；所有权过滤器仅豁免显式内部路径且控制器强制 token | `InternalServiceAuthTest`；真栈开启 `CE_INTERNAL_AUTH_SIGNING_ENABLED=true` 离职吊销成功；篡改/缺 scope 拒绝 |
| A-05 PII / 审计 / 导出保护 | DONE | `PiiMasker` 升级支持自由文本内嵌手机号/邮箱/证件号脱敏及嵌套 Map/List（列表/详情/搜索响应统一由现有 `PiiMaskingAspect` 处理）；审计/导出脱敏沿用 `SensitiveDataRedactor` 并补充负例测试；导出/重放权限沿用既有独立权限矩阵 | `PiiMaskerTest`、`AuditRedactionTest`；`masked-field.spec.ts`；harness 权限目录校验 |
| A-06 权限运营体验与 CI 门禁 | DONE | admin-bff `GET /admin/api/v1/permissions/effective`；权限页显示有效角色/MFA/有效权限数/step-up 权限与风险标签；新控制器 `@RequirePermission` 纳入 `ControllerAnnotationCoverageTest`；目录校验纳入 harness | 新 Playwright spec 权限用例；`ControllerAnnotationCoverageTest`；`npm run verify` PASS |
| B-01 外部 Spoke 真实 HTTP Transport | DONE | `SpokeHttpTransport`：live+wired 真实 HTTP、`env:/config:/secret:` 凭证解析、超时、幂等重试、按 spoke 熔断、trace 传播、SIEM 审计、Micrometer + 内存遥测；`SpokeTelemetry` + `GET /api/v1/integrations/spokes/telemetry`；live 未配置/未接线继续 503 fail-closed | `SpokeHttpTransportTest`（成功/重试/非2xx/熔断/未接线/模拟模式）；真栈 6 spoke live 对 mock 外部服务 telemetry 增长 |
| B-02 OMS 全链路接入 | DONE | `SpokeOperationsController` 新增 OMS handoff/cancel/modify/status/inventory-sync/preorder/fapiao（绑定当前 OMS 连接器、作用域、幂等键、操作事件/审计、simulated 显式标记）；OMS handoff 透传定制属性；live 失败 503；fake 成功不返回 | `SpokeOperationsServiceTest`；真栈 OMS 正常 + 幂等重放 + mock 收到定制属性；`oms/fapiao` 返回 ISSUED |
| B-03 Marketplace 只读同步 | DONE | 集成运行时 `IntegrationSyncService` 增量拉取 Marketplace feed（游标/分页/失败 checkpoint/stale）；短时服务 JWT (`sync:write`) 调 Commerce Runtime `POST /api/v1/orders/marketplace-sync`；Commerce 只接受 marketplace 渠道，写入 `sourceSystem=MARKETPLACE_SYNC` 只读订单与行、所有权、追踪；重复同步幂等；confirm/cancel 403 | `IntegrationSyncServiceTest`、`MarketplaceOrderSyncServiceTest`；真栈同步 2 单、二次同步 idempotent=2、Admin 列表 readOnly/channelGroup=MARKETPLACE、confirm 403、上游 500 → 503 + checkpoint FAILED/stale |
| B-04 OCP/BTQ 主数据增量同步 | DONE | `IntegrationSyncService` OCP 拉取（分页游标/checkpoint/来源 `OCP_BTQ`/版本/失效 `STALE` 标记/幂等 upsert）；`integration_sync_checkpoints` 表幂等迁移 `V14__integration_sync.sql`；同步 run/status 端点受权限/作用域门控，默认关闭 | `IntegrationSyncServiceTest`；真栈两次 OCP 同步 7 条、商品 3 条不重复、版本 v3 更新、checkpoint SUCCESS/lastSyncedAt 可查 |
| B-05 Payment 真实 PSP Transport | DONE | `PspLiveGate` 增加 `transport-wired`（默认 false）；`PspHttpTransport` 实现支付尝试/原引用查询/退款/退款查询（凭证引用、超时返回 UNKNOWN、非 2xx fail-closed、幂等键）；`PaymentIntentService`/`PaymentRefundService` live 路径接线，`toView` simulated 按真实 attempt 反映；保留回调验签/对账；默认 simulated 行为不变 | `PspHttpTransportTest`、`PspLiveGateTest`、`PspLiveGateAspectTest`、`PaymentRefundServiceTest`、`PaymentIntentServiceTest`；真栈 live mock：UNKNOWN → 查询 SUCCEEDED（simulated=false）→ 订单 PAID → 部分退款 SUCCEEDED → 对账 MATCHED |
| B-06 DTC 触点统一入口 | DONE | `DtcIngressController`：`/api/v1/dtc/{channel}/baskets`、items、checkout、quotes、orders、payment-intents；支持 web/crc/retail 与开关控制的 mini_program/popup/family，拒绝 marketplace 403；强制 `Idempotency-Key`（幂等重放修复 `IdempotencyRecordRepository` 事务）；所有权作用域/价格簿校验/服务 token scope；支付意向经 payment-runtime 代理 | `DtcIngressChannelPolicyTest`；真栈 DTC web 全链路 basket→checkout→quote→order→payment intent、幂等重放同 cartNo、mini_program 开关开启可用、tmall 403、risk REVIEW → 202 pending |
| B-07 CRM 身份与反欺诈真实门控 | DONE | `SpokeOperationsService` CRM identity verify 经真实 transport；RiskGateService live mode 真实 HTTP mock，REVIEW/RPC_ERROR 不进入可支付订单；缺配置/非 2xx fail-closed | 真栈 CRM verified/unverified、CRM 上游 500 → 503；真栈反欺诈 live mock REVIEW → order 202 PENDING_REVIEW，reset 后 PASS → DRAFT |
| B-08 Notification Provider Transport | DONE | `NotificationService` 新增 `transport-wired` 真实 HTTP provider（凭证引用/超时/重试/模板 `{{var}}` 渲染/consent 检查）、仅 provider 2xx+providerReference 才标 SENT、失败 FAILED + 原因、按原 notificationNo 重试；`notification_preferences` 表 + API；迁移 `V10__notification_provider_and_preferences.sql`；默认关闭/未接线保持 PENDING | `NotificationServiceTest`、`NotificationProviderTransportTest`；真栈 opt-out 403、模板渲染 SENT、provider 500 → FAILED → 重试 SENT、status readyForDelivery |
| B-09 Carrier / Fapiao / Documents | DONE | 新增 Carrier address validate/pickup booking/tracking 端点走真实 transport；OMS fapiao passthrough 端点；既有 fapiao 只读查询页面/服务保持；retired retail-document 等不复活（lifecycle 校验） | 真栈 Carrier 三操作 + mock 500 fail-closed；OMS fapiao ISSUED；现有 `fapiao-query.component.spec.ts` 全量 Playwright PASS |
| B-10 Product Customization 透传 | DONE | OMS handoff 校验/透传 `customization` 属性（数量/键值长度），报价/订单已有 customization 持久化与回显；无定制不影响普通订单 | 真栈 OMS mock 请求日志确认收到 `customization.engraving=A&B`；既有 `CustomizationOrderEchoTest`/`CustomizationQuoteTest` PASS |
| B-11 Social Login | DONE | 管理运行时 `SocialLoginService`/Controller：enabled 默认 false；status/authorize(PKCE S256+state+nonce)/callback（一次性 state 防重放+token exchange+userinfo 校验）；`social_login_states` 表幂等迁移 V11；缺配置 503，失败不伪造登录 | `SocialLoginServiceTest`；真栈 status ready、authorize URL 含 PKCE、callback subject=social-user-1、state 重放 403 |
| B-12 事件一致性与运维 | DONE | 复用并验证 Outbox/Inbox/DLQ 现有幂等消费/乱序/失败测试（排除仅 Docker 的 MySQL 容器测试）；改造验收总览聚合各 Runtime actuator messaging 指标 + pending-events summary；无数据保持 null/不可用，不伪造 | `common-event` 24 非 Docker 测试 PASS；`commerce-runtime` inbox 测试 PASS；真栈 readiness `events.runtimes` 5 个真实 target + pending summary |
| C-01 治理一致性门禁 | DONE | `scripts/check_transformation_governance.py` 纳入 harness：校验 Helm 新开关默认 false/非 live、修复 `CE_SPOKES_FAPIO_MODE` 拼写、runtime yml 默认配置、dependencies lifecycle/唯一性/新依赖、active runtime Istio 策略存在、mesh-operations allow 规则；补齐 integration-runtime Istio 策略与 commerce-runtime marketplace-sync 规则 | `make harness-check` PASS；脚本校验 19 开关默认值、runtime 配置、lifecycle/mesh |
| C-02 Spoke 遥测与告警 | DONE | SpokeTelemetry 输出 Micrometer `ce_spoke_requests_total`/`ce_spoke_retries_total`/`ce_spoke_circuit_open_total`/`ce_spoke_latency_ms`；Prometheus 规则新增 `SpokeFailureRateWarning`、`SpokeCircuitOpen`；SLO 文档补外部 Spoke 行 | `SpokeHttpTransportTest` 计数断言；真栈 telemetry 实际增长；告警 YAML 解析通过；harness P2 校验 PASS |
| C-03 改造验收总览与权限体验 | DONE | admin-bff `GET /admin/api/v1/platform/transformation-readiness` 聚合 spokes 就绪+遥测、sync checkpoints、模块开关、通知/MyAccess/社交状态、事件消息健康、权限目录摘要（依赖不可用显式标注）；新增 `PlatformReadinessPage`（`/dc/readiness`，运维监控侧边栏入口、zh/en、响应式、无伪造）；权限页有效权限面板与风险/step-up 标签 | `npm run verify` PASS（i18n 4611 parity）；新 Playwright spec 6 用例通过；全量 Playwright 282 passed；真栈 UI smoke 通过（系统管理步骤含 readiness/effective 断言） |
| C-04 运行演练与退场 | DONE（本地静态/mock 范围） | 核对既有 chaos/DR/密钥轮换/归档 runbook 与 P2 assets 仍通过 harness；本地 mock 故障注入（CRM/ Marketplace 500、通知 500、PSP unknown、风险 REVIEW、无效 webhook 签名、非 MFA step-up、跨租户/只读渠道）全部 fail-closed；未伪造 staging 集群演练结论 | `make harness-check`；真栈 transformation verify 13/13；现有 `docs/operations/*` 通过治理资产校验 |
| D-01 Mock 外部 API 服务 | DONE | `scripts/mock-external-services.mjs` 单进程覆盖 OMS/CRM/OCP/Carrier/Fapiao/Marketplace2/PSP/Notification/IdP/Risk，另提供 `/health`、`/admin/scenario`（状态/延迟/响应体注入）、`/admin/requests`、`/admin/reset`，幂等缓存与租户/凭证头记录（不记录密钥） | `node --check`；真栈 13 项验证全部经过该 mock 服务完成 |
| D-02 自动化验收 | DONE | `scripts/verify-transformation.mjs` 13 项真栈+mock 外部 API 验证；`scripts/run-transformation-verify.sh` 一键以默认关闭开关的 Helm 等价参数启动本地栈并验证；`run-local-h2-verify.sh` 支持外部注入所有新开关；`run-ui-smoke.mjs` 增加 readiness/effective 断言 | 真栈 `scripts/run-transformation-verify.sh` **13/13 PASS**；默认栈 `npm run smoke:ui` **13 steps PASS**；全量 Playwright **282 passed**；`make harness-check` PASS；`npm run verify` PASS |

## 2. 关键实现说明

### 2.1 权限与零信任
- 权限目录是元数据/step-up 单一事实源；角色默认授权仍由 `Role.java` 维护，脚本强制两边及前端/控制器完全一致（含新增 `ic:adapter:operate` 权限给 OPS_LEAD/ECOMM_MGR/INTEGRATOR）。
- 高风险操作（退款、政策发布/审批/激活、适配器配置/切换/生命周期、审计导出、DLQ 重试、证书/Webhook 管理等 20 项）要求 MFA/step-up；普通读权限不受影响。
- 内部服务调用新增可选 HMAC 签名模式（默认关闭，避免破坏既有调用）；MyAccess 离职吊销真实使用该签名模式完成真栈验证。
- `OwnershipEnforcementFilter` 仅豁免 `/admin/api/v1/internal/**`，由 `InternalRevocationController` 自行强制 internal token + 可选 HMAC scope 校验。
- PII 脱敏支持自由文本内嵌手机号/邮箱/证件号；`PiiMaskingAspect` 继续覆盖所有 admin-bff 响应。

### 2.2 外部接入与同步
- 外部 Spoke 的所有真实调用仅通过 `SpokeHttpTransport`；live 且 `transport-wired=false` / 缺 endpoint / 缺凭证引用继续 503 fail-closed，绝不回退模拟。
- `SpokeOperationsService` 的 simulated 分支只在 `ce.integration.simulator.allowed=true` 时返回并显式标记 `simulated=true`。
- Marketplace 同步写入只读订单，权限/渠道双层拒绝 DTC/外部写入；确认/取消/支付状态修改对 marketplace 订单 403。
- OCP 投影按 `(tenant,maison,domain,sourceId)` 幂等 upsert，来源 `OCP_BTQ`，失效源标记 `STALE`；checkpoint 保留 cursor/error/staleBefore/lastSyncedAt。
- DTC 入口强制 `Idempotency-Key` 并复用 `@Idempotent` 重放（修复了 `IdempotencyRecordRepository.complete` 缺事务导致 500 的问题）；扩展渠道受 `ce.channels.extended-enabled` 门控；价格由服务端 PriceBook 决定。

### 2.3 支付、通知、身份、社交
- PSP live 只有 `mode=live` + endpoint + credential-ref + `transport-wired=true` 才允许真实调用；超时返回 UNKNOWN 不重扣，原引用查询收敛；退款/对账继续以平台事实为准。
- 通知只有在 `transport-wired=true` + 解析凭证 + provider 2xx 且返回 providerReference 时才标记 SENT；默认/未接线保持 PENDING；新增 consent/preference 与重试 API。
- Social Login 使用一次性 state+PKCE S256+token exchange+userinfo，callback 重放 403，缺配置 503，默认 disabled。
- MyAccess SCIM/Webhook 幂等 upsert，角色仅接受 `Role.java` 已知角色，离职吊销 admin-bff 立即拒绝旧 token。

## 3. 最终验证记录

### 3.1 构建与门禁
- `export JAVA_HOME="$PWD/.jdks/jdk-17.0.14+7/Contents/Home" && ./mvnw clean compile -Dmaven.test.skip=true`：PASS
- `make harness-check`：PASS（Permission catalog OK 66 keys/43 controller refs/20 step-up；Transformation governance OK；OpenAPI coverage OK 74 S0 paths；Runtime governance assets OK；Schema consistency OK；No obvious secrets）
- `npm run verify`：PASS（i18n parity OK 4611 keys；hygiene OK；contracts OK；tsc OK；vitest 33 passed；prod build OK）

### 3.2 单元测试（排除本机无 Docker 的 Testcontainers 用例）
| 模块 | 通过测试数 | 说明 |
|---|---|---|
| platform/common-security | 14 | 含权限目录/step-up 相关（随模块全量） |
| platform/common-web | 33 | `InternalServiceAuthTest` 等 |
| platform/common-event | 24 | 排除仅 Docker 可运行的 `InboxAtomicityMySqlTest` |
| services/admin-bff-service | 116 | 含 `PiiMaskerTest`、`PermissionCatalogStepUpTest`、控制器覆盖、权限/审计等 |
| apps/integration-runtime | 111 | 含 `SpokeHttpTransportTest`、`SpokeOperationsServiceTest`、`IntegrationSyncServiceTest`、`IntegrationPermissionStepUpTest` |
| apps/management-runtime | 23 | 含 `StaffSyncScimWebhookTest`、`NotificationProviderTransportTest`、`SocialLoginServiceTest` |
| apps/commerce-runtime | 72 | 含 `DtcIngressChannelPolicyTest`、`MarketplaceOrderSyncServiceTest` 及全量回归 |
| services/payment-service | 69 | 含 `PspHttpTransportTest`；排除 Docker `PaymentIntegrationTest` |
| apps/payment-runtime | 13 | 含 `PspLiveGateTest`、`PspLiveGateAspectTest` |

### 3.3 Mock 外部 API / 真栈 H2 / Web E2E
- `scripts/run-transformation-verify.sh`（启动 mock 外部 API + 本地 H2 真栈，开启 transformation flags，逐项调用真实服务）：**13/13 PASS**，覆盖：
  1. 权限有效视图/MFA/step-up 元数据
  2. 非 MFA token 高风险操作 403 `STEP_UP_REQUIRED`
  3. 6 spoke live 就绪
  4. OMS handoff/幂等重放/cancel/modify/status/inventory/preorder/fapiao + 定制属性透传
  5. CRM 身份验证/未验证、Carrier 地址/预约/轨迹、CRM 上游 500 → 503 fail-closed、telemetry 计数
  6. OCP 两轮增量幂等投影 + 版本 + checkpoint
  7. Marketplace 只读同步 + 幂等 + confirm 403 + 上游 500 → 503 + FAILED/stale checkpoint
  8. DTC web 全链路 + 幂等重放 + 扩展渠道 + marketplace 渠道 403 + risk REVIEW 202
  9. PSP live（mock）UNKNOWN→查询 SUCCEEDED→订单 PAID→部分退款→对账 MATCHED
  10. Notification consent/渲染/SENT/失败重试/status
  11. MyAccess SCIM、签名 webhook、离职吊销、旧 token 立即 401
  12. Social Login authorize/callback/replay 403
  13. Platform readiness 聚合真实 spokes/sync/modules/events/permissions
- 全量 Playwright：**282 passed**（含新增 3 个 spec ×2 projects：readiness 渲染、依赖不可用不伪造、权限页有效权限/风险标签）
- 默认栈（所有新开关关闭）`npm run smoke:ui`：**13 steps PASS**（含 readiness 页面与权限有效视图断言；仅预期 403 landscape mock 与两条资源 403 控制台日志）
- Mock 数据验证：既有 synthetic seed + OCP 模拟投影 + Marketplace 模拟订单 + DTC mock 数据 + 通知/身份/支付 mock 服务数据均走真实持久化/查询/UI 链路。

## 4. 默认开关与回滚核对
- 新增高风险开关在 Helm 与运行时 yml 默认值：`CE_CHANNELS_EXTENDED_ENABLED=false`、`CE_INTEGRATIONS_SYNC_OCP_ENABLED=false`、`CE_INTEGRATIONS_SYNC_MARKETPLACE2_ENABLED=false`、`CE_INTEGRATIONS_SYNC_SCHEDULER_ENABLED=false`、`CE_SPOKES_*.TRANSPORT_WIRED=false`、`CE_SPOKES_PSP_TRANSPORT_WIRED=false`、`CE_NOTIFICATION_TRANSPORT_WIRED=false`、`CE_IDENTITY_MYACCESS_REVOCATION_ENABLED=false`、`CE_IDENTITY_SOCIAL_LOGIN_ENABLED=false`、`CE_ADMIN_IDENTITY_REVOCATION_ENABLED=false`、`CE_INTERNAL_AUTH_SIGNING_ENABLED=false`、`CE_ADMIN_MODULES_*=false`。
- 验收脚本仅通过环境变量在本地验证时开启；默认 Helm/本地脚本不开启。
- 数据库迁移均幂等：`apps/integration-runtime/.../V14__integration_sync.sql`、`apps/management-runtime/.../V10__notification_provider_and_preferences.sql`、`V11__social_login_state.sql`、`services/admin-bff-service/.../V10__identity_revocations.sql`（`IF NOT EXISTS`/`ADD COLUMN IF NOT EXISTS`）。
- 回滚：关闭对应开关即回到原模拟/禁用/fail-closed 行为；或按提交 revert。生产环境接入真实外部系统时仅替换 endpoint/credential-ref 并将 mode/transport-wired 打开，无需改代码。

## 5. 环境/外部依赖说明（诚实声明）
- 本仓库不包含真实外部供应商凭证/sandbox 网络；因此本轮“真实 transport”验收使用本地 mock 外部 API 服务模拟 sandbox 协议（HTTP 路径、超时、5xx、401/403、未知结果、幂等与回调），代码路径与真实 HTTP 调用一致。
- staging 集群 DR/混沌/密钥轮换等演练仍按既有 runbook 在具备集群窗口时执行；本轮完成本地静态资产校验与故障注入验证，未伪造集群演练结果。

### 3.4 Web E2E 功能可用性监测（2026-12-25）
- 新增 `admin-console/scripts/monitor-ui-availability.mjs`（`npm run monitor:ui`），支持单次或周期巡检（`--iterations 0 --interval 60`）。
- 巡检结果：**56 项 = 50 OK + 6 GATED + 0 FAIL**（6 项 GATED 均为默认模块开关关闭的治理模块，页面明确展示未启用状态，非失败）。
- 覆盖：真实 UI 登录/会话、Maison 与 Group 工作空间切换、25+ 页面路由内容与关键 API 2xx、控制台/页面异常、零意外 4xx/5xx、策略模拟/版本页签、销售客户/门店选择、订单搜索、发票校验、OMS 接口清单、服务目录搜索；报告输出 `/tmp/ce-ui-availability-report.json`。
