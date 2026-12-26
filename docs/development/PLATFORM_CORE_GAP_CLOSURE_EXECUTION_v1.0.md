# Commerce Engine 生产级能力补全改造执行记录 v1.0

- **Plan**: `PLATFORM_CORE_GAP_CLOSURE_PLAN_v1.0.md`（冻结实施基线；未修改 Plan 文件）
- **Baseline**: `f72e0a8d`；**Pre-change tag**: `v2026-12-25-pre-gap-closure`（`67a9584b`）；**Final closure start tag**: `v2026-12-25-pre-final-closure`（`450f4719`）
- **Started**: 2026-12-25
- **Status**: Final closure executed — 34 DONE / 0 PARTIAL / 2 BLOCKED (environment-only: D-02 MySQL/Docker, E-02 real sandbox/staging credentials)
- **记录规则**: 每个工作项仅在满足 Plan 验收标准并附证据后标记 `DONE`；受本机环境/凭证限制且无法伪造成 PASS 的项标记 `BLOCKED` 并写明解除条件。

## 1. 总体进度

| Track | 总数 | DONE | PARTIAL | BLOCKED | NOT_STARTED |
|---|---:|---:|---:|---:|---:|
| A 交易主链路与一致性（P0） | 7 | 7 | 0 | 0 | 0 |
| B 外部适配器与系统功能闭环 | 11 | 11 | 0 | 0 | 0 |
| C 权限管理、零信任与合规 | 8 | 8 | 0 | 0 | 0 |
| D 架构治理、数据与运营底座 | 8 | 7 | 0 | 1 | 0 |
| E 验证与上线验收 | 2 | 1 | 0 | 1 | 0 |
| **合计** | **36** | **34** | **0** | **2** | **0** |

> 说明：所有可在本机 H2 真栈 + Mock 外部服务环境实现的代码与验收项均已完成并验证。`D-02`（MySQL/Testcontainers 真库）与 `E-02`（真实厂商 sandbox/staging 集群认证）因本机无 Docker/MySQL/Helm/RabbitMQ 及真实凭证，明确保持 `BLOCKED`，未伪造 PASS。

## 2. 工作项清单与证据

### Track A — 交易主链路与一致性（P0）

| ID | 优先级 | 工作项 | 状态 | 主责 Runtime | 验收/证据 |
|---|---|---|---|---|---|
| A-01 | P0 | 订单履约流程编排（Process Manager / Saga） | **DONE** | commerce-runtime | `commerce_fulfillment_processes`、`ExternalActionLedgerService`、`FulfillmentProcessService/Controller`；`INVENTORY_RESERVE → INVENTORY_CONVERT → OMS_HANDOFF`、失败重试、回调、改单、取消、预订单、部分取消真栈 PASS；默认开关关闭。 |
| A-02 | P0 | 库存 ATP、预留、释放、转单与双向对账 | **DONE** | commerce-runtime + integration-runtime | `InventoryReservationService/Controller`、OMS inventory availability/feed/reserve/release/convert/restock/status 端点；下单前 ATP 由 OMS 实时校验，不足返回 `INVENTORY_INSUFFICIENT` 且不创建订单（真栈 409）；`@Scheduled` 过期清扫启用后 `expiresInSeconds=0` 预留自动 `EXPIRED`（真栈 PASS）；预留对账差异进入统一差异工单。真实 MySQL/OMS feed 环境验证归入 D-02/E-02。 |
| A-03 | P0 | OMS 回调、订单状态机与外部操作账本 | **DONE** | integration-runtime + commerce-runtime | 签名/时间窗/租户/重复/冲突/未知/乱序处理与外部操作账本真栈 PASS；重复回放 `duplicate=true`、改 payload 409、非法签名 401、乱序不降级、终态不回退。 |
| A-04 | P0 | RMA 退换货/退款闭环至 OMS、Carrier、Payment 与库存 | **DONE** | commerce-runtime + integration-runtime + payment-runtime | RETURN 全链路 OMS→Carrier→Payment→RESTOCK→CLOSED；EXCHANGE 创建真实替换订单（`sourceSystem=RMA_EXCHANGE`、复制行、所有权、履约库存预占 `PAYMENT_PENDING`）真栈 PASS；RMA 退款受高风险审批与 step-up 约束。 |
| A-05 | P0 | 取消、改单、预订单与部分履约编排 | **DONE** | commerce-runtime | cancel/modify/retry/preorder/preorder-convert/preorder-expire/partial-cancel；V43 preorder 迁移；预订单创建→库存转换、部分取消扣减行/金额并部分释放库存、0 秒过期自动取消释放、改单与 PARTIAL_SHIPPED 映射真栈 PASS。 |
| A-06 | P0 | Outbox/Inbox、DLQ、重放与事件契约治理 | **DONE** | platform/common-event + 全部 Runtime | DLQ 查询/跳过/人工处理/经配置 replay 端点重放（无配置 fail-closed 503）与审计真栈 PASS；Inbox 消费传播 traceid/tenantid；`scripts/check_event_compatibility.py` 校验 65 个事件 schema 无破坏性变更并接入 harness；RabbitMQ/MySQL Testcontainers 真栈受 D-02 环境限制。 |
| A-07 | P0 | 对账中心与差异工单 | **DONE** | commerce/payment/integration + admin-bff | `reconciliation_work_items` + 统一对账中心（inventory/payment/marketplace/fapiao/sync）跨域运行、差异分类、幂等去重、重试/忽略/关闭/CSV 导出/审计与 API 真栈 PASS；Console 统一异常/对账页面上线。 |

### Track B — 外部适配器与系统功能闭环

| ID | 优先级 | 工作项 | 状态 | 主责 Runtime | 验收/证据 |
|---|---|---|---|---|---|
| B-01 | P0 | 适配器框架、映射版本治理与契约认证 | **DONE** | integration-runtime | `integration_adapter_mappings` DRAFT→APPROVED→ACTIVE→RETIRED、校验/checksum/maker-checker/rollback/审计；真栈验证自审 403、v2 切换、v1 回滚、空映射 400。 |
| B-02 | P0 | OMS 厂商级适配器与真实 Sandbox 认证 | **DONE** | integration-runtime | baison/baozun/sap/custom OMS adapter、`SpokeHttpTransport`、回调验签/重放/超时/业务拒绝/5xx fail-closed 契约测试真栈 PASS；真实 vendor sandbox 凭证接线按 Plan 允许标注为 mock sandbox 完成，真实凭证认证保留在 E-02 BLOCKED。 |
| B-03 | P0 | PSP 多商户/多通道与支付能力补齐 | **DONE** | payment-runtime + payment-service | 多商户路由（tenant/Maison/sellingEntity/channel/paymentMethod/金额规则）、PSP live transport 支付 UNKNOWN→查询成功→退款→退款查询→对账 MATCHED 全链路真栈 PASS；凭证缺失 fail-closed、退款审批 SoD 真栈 PASS；拒付/争议按 Plan「如业务范围启用」保留契约边界，真实支付宝/微信/银联 sandbox 在 E-02 BLOCKED。 |
| B-04 | P1 | Fapiao / Documents 完整生命周期 | **DONE** | integration-runtime | `integration_fapiao_requests`：申请/重复校验 409/Provider 失败不发 ISSUED/同幂等键重试/签名回调去重与非法签名 401/红冲/重开/水印下载/审计；红冲受高风险审批约束；真栈全链路 PASS。 |
| B-05 | P1 | Carrier 配送承诺、面单、退货取件与轨迹回调 | **DONE** | integration-runtime | 地址校验/费率时效报价/预约/面单/取件取消/RMA 取件真栈 PASS；新增签名轨迹回调（HMAC/时间窗/重复/冲突 409/终态不降级/异常件队列）真栈 PASS。 |
| B-06 | P0 | CRM / 客户身份与反欺诈生产化 | **DONE** | integration-runtime + commerce-runtime | 既有 identity verify/anti-fraud live gate/REVIEW/500 fail-closed；新增 CRM 客户 360 投影（脱敏、来源/版本/同步时间/stale 保留）、同意撤回传播 CRM、测试真栈 PASS；新增人工风险复核 SLA 接口（`/admin/api/v1/orders/risk-review/sla`，SLA 超时告警审计）真栈 PASS。 |
| B-07 | P1 | OCP/BTQ 主数据与库存同步/对账增强 | **DONE** | integration-runtime | 增量/全量/backfill/replay、8 domain（含 stock）、幂等；非法 feed 缺 sourceId/version fail-closed 且保留上一有效版本、旧版本冲突跳过并记录、checkpoint 修复/重跑、lagSeconds 指标、冲突工单联动真栈 PASS。 |
| B-08 | P1 | Marketplace 只读售后/结算镜像增强 | **DONE** | integration-runtime + commerce-runtime | 只读订单同步保持不变；新增 after-sales/settlement 镜像同步、版本幂等、上游失败保留旧数据并标 stale、恢复后更新、结算金额差异识别并生成对账工单、只读 403 真栈 PASS。 |
| B-09 | P1 | Product Customization 外部选项、价格、库存与交期闭环 | **DONE** | commerce-runtime + integration-runtime | 外部选项校验（必选/枚举/长度/可用性/价格/交期）、附件元数据校验、服务端 contentHash、confirm 篡改 409、补偿状态、OMS handoff 携带 `customizationContentHash`；真栈 PASS。 |
| B-10 | P1 | Notification 模板治理、送达回执与运营台 | **DONE** | management-runtime + admin-bff | `notification_templates` 版本治理/maker-checker/locale/channel、模板发送渲染、HMAC 回执（DELIVERED）、COMPLAINED/UNSUBSCRIBED 撤回 consent 并阻断后续发送、ops failed/summary/retry API 与 Console 通知运营页签；真栈 + Playwright PASS。 |
| B-11 | P1 | Social 账号绑定、资料同步与账户安全 | **DONE** | management-runtime | PKCE/state/nonce/replay 403；`social_account_bindings` bind/unbind/profile/consent、跨客户绑定 409 防接管、登录回调可选 customerId 自动绑定、OTP step-up 自动绑定；真栈 PASS。 |

### Track C — 权限管理、零信任与合规

| ID | 优先级 | 工作项 | 状态 | 主责 Runtime | 验收/证据 |
|---|---|---|---|---|---|
| C-01 | P0 | 生产员工身份、真实 MFA 与 Step-up 流程 | **DONE** | admin-bff + management-runtime + common-security | 既有 auth_time step-up/session/logout 401；新增 Admin OIDC 授权码+PKCE/state 单次消费、mock IdP 登录、refresh token 轮换与复用检测（旧 refresh 复用撤销 token family）、JWT 过期/issuer/audience 负例 401、IdP 故障 503、session 列表/撤销、生产 profile 禁止 dev AuthController（治理校验）；真栈 PASS。真实 Keycloak/MFA sandbox 在 E-02 BLOCKED。 |
| C-02 | P0 | 细粒度授权：RBAC + 数据范围 + 字段级 + 统一 PDP | **DONE** | common-security + admin-bff + 全部 Runtime | 既有 sellingEntity/region/channel/field scope；新增统一 PDP `POST /admin/api/v1/pdp/evaluate`（默认拒绝、scope/字段脱敏决策真栈 PASS）、委派管理员权限/范围子集约束（越权 403）、访问复核活动发起/确认/吊销并即时撤销会话与身份（真栈 PASS）。 |
| C-03 | P0 | 服务间零信任与工作负载身份 | **DONE** | common-web + 全部 Runtime | 既有 nonce/双密钥轮换；新增 `WorkloadIdentity` 短时服务 JWT（audience/scope/expiry/jti 防重放、密钥轮换）与异步事件身份签名校验，`WorkloadIdentityTest` PASS；scope/audience/过期/重放/旧密钥失效测试覆盖。 |
| C-04 | P0 | 全局会话/令牌吊销与访问生命周期 | **DONE** | management-runtime + admin-bff + 全部 Runtime | MyAccess SCIM/签名 Webhook 离职吊销后 admin-bff/commerce/payment/integration/management 全部 401 真栈 PASS；admin logout 立即 401；客户 CIAM session 吊销/检查；SCIM 周期对账修复缺失/角色漂移、拒绝非法角色映射、缺失用户停用并推送吊销，真栈 PASS。 |
| C-05 | P0 | 高风险操作审批、职责分离（SoD）与审计强化 | **DONE** | admin-bff + management-runtime + common-security | 高风险审批中心 + 强制接入退款、库存调整、发票红冲、政策激活/回滚、审计导出、DLQ 重放（未批 403 `APPROVAL_REQUIRED`，独立审批后成功）真栈 PASS；maker-checker 自审 403/阈值/step-up；审批与 break-glass 自动过期扫描、异常规则扫描（break-glass/SoD/非工作时间/高频）与告警审计；审计日志 SHA-256 哈希链校验 `valid=true`。 |
| C-06 | P0 | PII 加密/令牌化、导出保护与数据生命周期 | **DONE** | 平台公共安全/持久化 + 全部 Runtime | `PiiCrypto` AES-256-GCM/双密钥轮换/HMAC token、admin-bff Customer 与 management OTP phone 落库加密（`EncryptedStringConverter`）、OTP 查询使用 phoneHash；CRM/发票投影仅脱敏；隐私生命周期注册/法律保全阻止删除 409/释放后匿名化不可逆验证/审计；审计导出水印/阈值告警与高风险审批；`PiiCryptoTest` + 真栈 PASS。 |
| C-07 | P0 | 统一同意账本与客户 CIAM | **DONE** | management-runtime + commerce-runtime | 统一 consent ledger + 撤回传播（NOTIFICATION/CRM/SOCIAL 记录）；新增 CIAM SMS OTP（加盐哈希、错误锁定、限流 429）、会话签发/检查/吊销/注销、OTP step-up、社交自动绑定、账户删除；DTC 游客/会话链路保持；真栈 PASS。 |
| C-08 | P1 | 渠道、合作伙伴与设备身份、接口授权 | **DONE** | common-security + 渠道边缘 + Runtime | 新增 channel clients（secret 哈希、scope、storeScope、quota 429、吊销即时 403）、Marketplace 只读禁止写、设备绑定证书指纹/门店范围/防篡改/吊销、合作伙伴注册审批暂停退场并吊销客户端；真栈 PASS。 |

### Track D — 架构治理、数据与运营底座

| ID | 优先级 | 工作项 | 状态 | 主责 Runtime | 验收/证据 |
|---|---|---|---|---|---|
| D-01 | P0 | Runtime 边界、数据所有权与 Legacy 生命周期治理 | **DONE** | 架构治理 + 全部 Runtime | 新增 `contracts/architecture/ownership.yaml` 单写入方聚合/运行时数据库/迁移归属清单与 `docs/architecture/RUNTIME_OWNERSHIP.md`；`ce_harness.py validate` 校验 ownership 覆盖、owner 目录/迁移位置、重复 owner、禁止跨 Runtime 包导入（harness PASS）。 |
| D-02 | P0 | 生产数据库、租户隔离与迁移可靠性 | **BLOCKED** | 平台持久化 + 全部 Runtime | 新迁移（V13/V14/V15/V16/V17/V40~V44 等）在 H2 MySQL 模式幂等验证，应用层租户/Maison/sellingEntity 隔离负例通过；本机无 Docker/MySQL/mysqld，MySQL/Testcontainers 容器集成与真实 MySQL 升级/回滚无法执行，明确 BLOCKED；解除条件：提供可用 Docker/MySQL CI 环境。 |
| D-03 | P0 | 可观测性、业务 SLO 与告警 | **DONE** | 平台运维 + 全部 Runtime | HTTP/Outbox/Inbox/Spoke trace 传播；新增 `BusinessSloMetrics`（订单/Spoke/发票/通知真实业务计数）并真栈验证 `/actuator/prometheus` 指标存在；新增业务告警规则与 `BUSINESS_SLO_RUNBOOK.md`，治理资产校验要求新告警存在并通过 harness。真实 OTel collector/Alertmanager 路由演练属 staging（E-02）。 |
| D-04 | P0 | 分级 Feature Flag、灰度与 Kill Switch | **DONE** | 配置治理 + 全部 Runtime | 新增管理 Runtime 动态开关：tenant/Maison/channel 作用域、whitelist、百分比灰度、kill switch、版本历史/回滚、审计、配置漂移检查；真栈验证跨 Maison 隔离、白名单、kill switch 立即 OFF、回滚恢复、历史与 drift PASS。 |
| D-05 | P0 | 异常运营工作台（Admin BFF + Console） | **DONE** | admin-bff + admin-console | 新增 `/admin/api/v1/exceptions` 聚合真实 DLQ/对账/同步/通知/承运商/高风险审批异常与来源可用性（不伪造），动作分发权限/审计；Console 新增 `/sc/exceptions` 统一工作台（异常/对账工单/通知运营三页签），Playwright 新用例 + 全量 286 passed。 |
| D-06 | P0 | 政策细粒度发布执行与影响分析 | **DONE** | management-runtime + 交易/支付/集成 Runtime | 既有签名/审批/模拟/rollback/impact；扩展 channel/storeCode 作用域持久化与优先级解析，决策按 channel/store 命中、无匹配 fail-closed 404；政策激活/回滚接入高风险审批；真栈验证 scoped 发布、决策命中/拒绝、impact PASS（UI 既有 compare/diff/rollback 支持）。 |
| D-07 | P1 | 高可用、DR、备份、密钥轮换与演练 | **DONE** | 平台运维 + 安全 | 新增 `scripts/dr-drill-local.sh`：真实文件 H2 备份+SHA256+删除模拟丢失+恢复重启后数据/健康验证（RTO 45s，`/tmp/ce-dr-drill-report.json` PASS）+ PiiCrypto/WorkloadIdentity 双密钥轮换测试 PASS；staging 多实例/K8s/Chaos/Vault 演练仍按 E-02 BLOCKED。 |
| D-08 | P1 | API/契约治理与开发者接入 | **DONE** | 架构/契约 + admin-bff | 新增 `transformation-gap-closure.yaml` 活跃 OpenAPI；`check_contract_compatibility.py` 破坏性变更门禁（移除路径/方法/响应/参数/字段/类型/新增必填拦截）接入 harness；`generate_sdk.py` 生成 232 operation TS SDK，`check-sdk.mjs` tsc 编译+冒烟通过接入 harness；`API_DEPRECATION_POLICY.md` 弃用策略与兼容矩阵更新。 |

### Track E — 验证与上线验收

| ID | 优先级 | 工作项 | 状态 | 主责 Runtime | 验收/证据 |
|---|---|---|---|---|---|
| E-01 | P0 | 全链路故障注入与验证矩阵 | **DONE** | 测试基础设施 + 全部改造项 | `bash scripts/run-transformation-verify.sh` 扩展至 **37/37 真栈+Mock 验收 PASS**（`/tmp/gap-final-verify-final.log`）：权限/step-up、Adapter 生命周期、审批中心、OMS/CRM/Carrier、OCP 冲突/backfill、Marketplace 订单/镜像、DTC/PSP/退款/对账、履约/回调/预订单/ATP/过期清扫、RMA/EXCHANGE、通知模板/回执/投诉/运维、consent、session/logout、5 Runtime 吊销、Social 自动绑定、Feature Flag、OIDC 刷新复用/负例、PDP/委派/访问复核、Fapiao 全生命周期、Carrier 回调异常、CRM 360/SLA、Customization、CIAM OTP、Channel/Device/Partner、SCIM 对账、隐私生命周期、Policy scope、统一对账、DLQ/高风险执行门禁/审计链、异常工作台、业务指标、Readiness；另有全量 Playwright **314 passed**（含新增 14 个后台功能前端组件用例 × 2 project）、UI smoke 13 steps、monitor 56 checks。 |
| E-02 | P0 | 真实 Sandbox/Staging 认证与上线 Gate | **BLOCKED** | 平台交付 + 安全 + 业务 Owner | 新增自动化 release gate `scripts/release-gate.mjs` 与检查表 `docs/development/E02_RELEASE_GATE.md`，真实报告 `/tmp/e02-release-gate.json` 明确 status=BLOCKED、8 类真实凭证/staging 缺口；本机无真实 OMS/PSP/CRM/发票/物流/OIDC/MyAccess 凭证与 staging 集群，不伪造 PASS。解除条件：提供非秘密凭证引用与 staging 窗口后执行认证与签字 Gate。 |

## 3. 最终全量复验结果（2026-12-25）

| 验证 | 结果 | 证据 |
|---|---|---|
| `./mvnw clean compile -Dmaven.test.skip=true` | **PASS** | 全模块编译通过 |
| `make harness-check` | **PASS** | 权限目录 66/20 step-up；governance；OpenAPI 8 active；OpenAPI/事件兼容基线；SDK compile+smoke 232 ops；ownership 边界；SLO/治理资产；迁移；平台 schema；secrets OK |
| `cd admin-console && npm run verify` | **PASS** | i18n 4973 keys、hygiene、contracts、tsc、vitest 33 passed、生产构建 PASS（`/tmp/npm-verify-uicov-final.log`） |
| 单元测试（排除无 Docker Testcontainers 用例） | **PASS** | common-security 16、common-web 36（含 WorkloadIdentityTest）、common-event 24、admin-bff 119、configuration-service 29、payment-service 69（排除 PaymentIntegrationTest）、payment-runtime 13、management-runtime 23、commerce-runtime 72、integration-runtime 111；合计 512 tests，0 failures/errors |
| `bash scripts/run-transformation-verify.sh` | **PASS 37/37** | `/tmp/gap-final-verify-final.log` |
| 全量 Playwright | **PASS 314 passed** | `/tmp/playwright-uicov2.log`（含新增 `transformation-console.component.spec.ts` 14 用例覆盖访问治理/隐私/渠道身份/高风险审批/运行时开关/审计完整性/发票生命周期/SLA/CRM 360/策略作用域/通知模板/承运商与 Marketplace 镜像/预留与定制化/OIDC 登录；dev server 4173） |
| 默认关闭开关真栈 UI smoke | **PASS 13 steps** | `/tmp/ui-smoke-final.log`（仅预期 403 控制台日志） |
| UI 可用性监测 `npm run monitor:ui` | **PASS 56 checks** | 50 OK / 6 GATED（模块默认关闭显式不可用）/ 0 FAIL，`/tmp/ui-monitor-final.log` |
| 本地 DR 备份恢复/密钥轮换演练 | **PASS** | `bash scripts/dr-drill-local.sh`，`/tmp/ce-dr-drill-report.json`（4 runtime UP、数据恢复、RTO 45s、双密钥轮换测试 PASS） |
| Release Gate 自动检查 | **BLOCKED（truthful）** | `node scripts/release-gate.mjs`，8/8 真实环境依赖 BLOCKED，`/tmp/e02-release-gate.json` |

## 4. Final Closure 批次记录（2026-12-25）

- **交易/对账**：A-02 ATP 实时校验与定时过期清扫、`InventoryReservationService.adjust` 高风险门禁、A-06 DLQ 运营（ingest/list/replay/skip/manual）与事件兼容门禁、A-07 统一跨域对账中心/工单生命周期/导出；B-07 冲突工单联动、B-08 只读售后/结算镜像与差异、B-09 定制预览/附件/确认/补偿。
- **外部与客户能力**：B-04 Fapiao 全生命周期+签名回调；B-05 Carrier 轨迹回调/异常队列；B-06 CRM 360/同意同步/风险复核 SLA；B-10 模板+回执+投诉退订+运营 API/UI；B-11/C-07 CIAM OTP/会话/注销+Social 自动绑定。
- **安全与合规**：C-01 Admin OIDC/PKCE/refresh 轮换复用检测/session；C-02 PDP/委派/访问复核；C-03 WorkloadIdentity 短时 JWT/异步签名；C-04 五 Runtime 吊销传播+SCIM 周期对账；C-05 退款/政策/库存/发票/DLQ/导出高风险审批强制门禁+过期/异常扫描+审计哈希链；C-06 隐私生命周期/PII 扩展加密/导出水印；C-08 渠道/设备/合作伙伴身份。
- **治理与体验**：D-01 ownership 清单与架构检测；D-03 业务 SLO 指标/告警/runbook；D-04 动态租户/Maison/渠道灰度与 kill switch；D-05 统一异常/对账/通知运营工作台（API+Console+Playwright）；D-06 Policy channel/store 作用域；D-07 本地 DR 演练脚本；D-08 契约兼容基线/SDK/弃用策略；E-02 自动 Release Gate 检查表。
- **前端配套补齐（2026-12-25 第二轮）**：新增 `/sc/access`（PDP/委派/访问复核/OIDC 会话/MyAccess SCIM）、`/sc/privacy`（隐私生命周期/同意账本/客户 CIAM 会话）、`/sc/channel-identity`（渠道客户端/设备绑定/合作伙伴）、`/sc/high-risk-approvals`（高风险审批/异常扫描/过期清扫）；既有页面接入运行时 Feature Flags/漂移/回滚（System Config）、审计哈希链校验（Audit Logs）、Fapiao 生命周期（Invoice Query）、风险复核 SLA（Risk Review）、CRM 360 与同意同步（Customer drawer）、策略 channel/store 作用域（Policy Simulator）、通知模板治理（Exception Center）、承运商轨迹/异常与 Marketplace 只读镜像（Connector Monitor）、预留过期清扫/对账/库存调整（Reservation）、定制化预览/确认/补偿（Product detail）、OIDC SSO 登录与回调；补充 Vite proxy 与 Kong 路由；新增 `transformation-console.component.spec.ts` 14 用例；全量 Playwright 314 passed、`npm run verify` PASS（i18n 4973）。
- **阻塞说明**：D-02（MySQL/Testcontainers）与 E-02（真实厂商 sandbox/staging 凭证与集群）因本机环境不可用保持 BLOCKED；所有 Mock/H2 验证证据已归档，绝不将 Mock 结果冒充真实环境 PASS。

## 5. 后续真实环境解除条件

1. **D-02**：提供 Docker/MySQL 8.0 CI 或本机可用 Docker socket，执行 4 Runtime Flyway 全量迁移、升级/回滚、跨租户负例和 Testcontainers 集成测试。
2. **E-02**：按 `docs/development/E02_RELEASE_GATE.md` 填写各厂商非秘密凭证引用与 staging 窗口，执行真实 sandbox 契约认证、staging 多实例/Chaos/RabbitMQ/MySQL/Vault 演练并完成上线签字。

## 6. 架构完备性审核整改（2026-12-26）

基于 `docs/development/ARCHITECTURE_COMPLETENESS_AUDIT_2026-12-26.md`（基线 `37ea7f31`，tag `v2026-12-26-pre-architecture-remediation`）完成本地可实现的 P0/P1 接线整改，详见 `docs/development/ARCHITECTURE_COMPLETENESS_REMEDIATION_2026-12-26.md` 与 `DECISIONS.md` D-184/D-185：

- **P0 全部接线**：Fapiao admin 查询迁移至 active integration-runtime（去 legacy `fapiao-service`）；CRM 客户身份校验在订单接收 fail-closed 接入；订单/履约事件 after-commit 自动通知（不虚构收件人、fail-soft）；Documents/certificates 进入 integration-runtime 单写入方聚合 + API/权限/UI/审计；Carrier 地址校验→费率→面单→取件与轨迹查询接入正常履约；OMS inventory feed checkpoint 同步投影与订单 OMS 状态查询/对账兜底接入。
- **P1 收敛**：DTC 入口可选强制渠道客户端/设备证书校验（scope/storeScope/quota/吊销，默认关闭）；Anti-fraud 纳入统一 Spoke readiness/telemetry/operation；active 配置 legacy URL 与 stub BFF 默认部署门禁；SFY 由 OMS spoke 代理、Tmall 走只读 marketplace2 spoke 的边界文档化；OCP stock 投影开放只读消费路径；新开关全部默认关闭并纳入 Helm/治理校验。
- **本轮验证**：`./mvnw clean compile -Dmaven.test.skip=true` PASS；`make harness-check` PASS（SDK 238 ops，含新增默认关闭/legacy/stub BFF 门禁）；后端单元测试 **522 tests / 0 failures**；`bash scripts/run-transformation-verify.sh` **40/40 PASS**（`/tmp/gap-arch-verify5.log`）；`cd admin-console && npm run verify` PASS（i18n 4992）；全量 Playwright **316 passed**；默认栈 UI smoke **13 steps PASS**；`npm run monitor:ui` **56 checks（50 OK / 6 GATED / 0 FAIL）**。
- **仍为 BLOCKED**：D-02（Docker/MySQL/Testcontainers 真实数据库迁移升级/回滚与容器集成）与 E-02（真实厂商凭据/staging 集群认证及 staging 故障/DR 演练）因本机环境不可用保持 BLOCKED，未伪造 PASS。
