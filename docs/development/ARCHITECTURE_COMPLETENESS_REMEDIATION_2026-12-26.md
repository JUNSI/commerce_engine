# Commerce Engine 架构完备性审核整改记录（2026-12-26）

- **输入审核**: `docs/development/ARCHITECTURE_COMPLETENESS_AUDIT_2026-12-26.md`（基线 `37ea7f31`）
- **整改版本**: 基于 `37ea7f31` 的未提交工作区（tag `v2026-12-26-pre-architecture-remediation` 为整改前快照）
- **原则**: 保持 4 Runtime + Admin BFF 模块化单体、既有 REST 路径/字段/权限/租户与 Maison 作用域不变；高风险新能力默认关闭（`@ConditionalOnProperty`/默认 `false` 配置）；不修改既有 plan 文件；真实环境依赖继续如实标记 BLOCKED。

## 1. P0 缺口关闭

| 审核项 | 实现与接线 | 默认开关 | 验收与证据 |
|---|---|---|---|
| P0-1 Fapiao 旧查询依赖 legacy `fapiao-service` | `admin-bff` `FapiaoQueryController` 改为调用 integration-runtime `/api/v1/integrations/fapiao/requests`，正确转发认证与租户/Maison scope，映射字段/状态并按 `fapiaoNo` 过滤；移除 `application.yml` 的 `service.fapiao.url`、compose 与本地栈的 `SERVICE_FAPIAO_URL`；`FapiaoLifecycleController` list/get 允许 `oc:order:view` | 无（修复既有查询路径） | `FapiaoQueryControllerTest` 重写通过；新真栈步骤验证 admin 查询按 orderNo 与 fapiaoNo 均读到 active runtime 发票；`verify-transformation.mjs` 40/40 PASS |
| P0-2 CRM 客户身份校验未接入下单 | `CommerceOrderAcceptanceService` 在订单接收时调用 `CommerceIntegrationClient.crmIdentityVerify`（mock/真实 CRM spoke），未验证/缺失/调用失败时 fail-closed（`DETECTION_RISK_REJECT`），记录 `crmIdentityVerified/crmIdentityId/reason` 于订单（V45 additive migration）并在 DTC/订单响应与 trace 暴露事实 | `ce.order.crm-identity-verify.enabled` / `CE_ORDER_CRM_IDENTITY_VERIFY_ENABLED=false` | 单元测试覆盖拒绝不落单与成功记录事实；真栈 DTC 正常订单 `crmIdentityVerified=true`、`UNVERIFIED-CUST-1` 被 422 `DETECTION_RISK_REJECT` 拒绝且不创建订单 |
| P0-3 Notification 未接入业务事件 | 新增 `OrderNotificationService`：事务提交后（`afterCommit`）通过短时 service JWT 调用 management-runtime `/api/v1/notifications/send`，携带模板/引用/租户 scope/幂等上下文；仅在订单显式携带 `notificationChannel/notificationRecipient` 时发送，绝不虚构收件人；管理端失败 fail-soft 仅记录日志，不回滚订单；接入订单接收、履约状态与 OMS 状态路径 | `ce.notifications.events.enabled` / `CE_NOTIFICATIONS_EVENTS_ENABLED=false` | 单元测试覆盖默认关闭、无收件人不发送、提交后才发送、失败 fail-soft；真栈验证订单后自动生成 `ORDER_ACCEPTED` 通知并 `SENT` 到显式收件人 |
| P0-4 Documents/certificates 无 active runtime 承载 | integration-runtime 新增单写入方聚合 `RetailDocument` + `RetailDocumentService` + `RetailDocumentController`（issue/list/get/verify/void/download），HMAC-SHA256 内容哈希与核验码、水印审计下载、作废后核验失效、非法类型 400、跨租户 404；V18 migration；ownership manifest 登记；OpenAPI active 契约与 SDK/console contracts 重新生成；Admin Console `FapiaoTab` 新增 Documents & Certificates UI（列表/签发/核验/下载/作废）与 mock 路由 | 无（active runtime 能力，受既有权限/租户 scope 约束） | `RetailDocumentServiceTest` + 真栈 Documents 全生命周期步骤 + 新增 Playwright 文档用例；全量 Playwright 316 passed |
| P0-5 Carrier 未接入正常履约 | `FulfillmentProcessService` 在 OMS handoff 后可选执行 Carrier 步骤：地址校验→费率→面单→取件预约（复用 external action ledger、outbox `order.carrier.booked.v1`、持久化 booking/label/tracking/status/error，提供重试与 carrier-status 查询）；RMA 取件路径保持不变 | `ce.order.carrier-fulfillment.enabled` / `CE_ORDER_CARRIER_FULFILLMENT_ENABLED=false` | 真栈验证履约步骤调用 `/carrier/address/validate`、`/carrier/rates/quote`、`/carrier/labels`、`/carrier/pickups`，持久化 `BOOKED` 与单号/轨迹并查询 live tracking `IN_TRANSIT` |
| P0-6 OMS inventory feed / order status 未消费 | `IntegrationSyncService.runOmsInventorySync` 带 checkpoint/失败重试/幂等 upsert 到 `InventorySellableProjection`（source=`OMS_FEED`，allowed domains 增补 `stock` 读取）；controller/调度/reset/status 接入；`CommerceIntegrationClient.omsStatus` + `FulfillmentProcessService.refreshOmsStatus` + `GET /api/v1/orders/{orderNo}/fulfillment/oms-status` | `ce.integrations.sync.oms-inventory.enabled` / `CE_INTEGRATIONS_SYNC_OMS_INVENTORY_ENABLED=false`；`ce.order.oms-status-query.enabled` / `CE_ORDER_OMS_STATUS_QUERY_ENABLED=false` | `IntegrationSyncServiceTest` + 真栈 OMS feed 同步投影（items=2, source=OMS_FEED, qty/available 断言）与订单 OMS 状态查询（`ALLOCATED`→`FULFILLMENT_IN_PROGRESS`）步骤；OCP stock 投影读取已纳入真栈断言 |

## 2. P1 缺口与边界收敛

| 审核项 | 关闭方式 | 证据 |
|---|---|---|
| P1-7 SFY Product Customization 边界 | **边界确认**：Product Customization 的权威配置/选项由 OMS spoke `/customization/options` 代理 SFY，commerce-runtime 通过既有 OMS 适配路径消费，不新增直连 SFY 厂商适配器；附件在 CE 侧校验元数据+contentHash 并随 OMS handoff 透传。真实 SFY 厂商凭据与直连需求归入 E-02，不在本地伪造厂商验签 | 既有 customization 真栈步骤（options/validate/preview hash/tamper 409/confirm/compensate）继续通过；决策见 D-185 |
| P1-8 Tmall 专用适配器 | **边界确认**：active 集成路径为 integration-runtime 通用只读 `marketplace2` HTTP spoke，`adapters/tmall-adapter`/`bff-tmall` 为 legacy-retired；Helm 中 stub BFF 保持 `enabled:false`（`bff-web` 显式关闭，其余未部署），harness 新增门禁禁止 stub/legacy BFF 默认启用；真实 Tmall BQ Hub 属 E-02 | Marketplace 只读同步/镜像真栈步骤保持通过；`check_runtime_governance_assets.py` 新门禁 PASS |
| P1-9 DTC 入口未强制渠道/设备身份 | 新增 `DtcChannelIdentityClient`（短时 service JWT + scope headers 调 management-runtime `/api/v1/identity/access/validate|devices/validate`）；`DtcIngressController` 在 `ce.dtc.channel-identity-enforcement.enabled=true` 时对全部 DTC 写接口强制客户端 secret/channel/storeScope/scope/quota/吊销校验，对 CRC/RETAIL（含映射到 RETAIL 的 popup/family）强制设备 ID+证书指纹绑定校验；失败 fail-closed（403/429/503），默认关闭 | 新增 `DtcChannelIdentityClientTest`；真栈新步骤验证合法零售客户端+设备 201、缺失客户端 403、越门店 403、缺失设备 403、指纹篡改 403、吊销后 403、配额 429、Marketplace 写 403 |
| P1-10 Anti-fraud 未纳入统一 Spoke 治理 | `SpokeReadinessService` 注册 `antifraud` spoke（含 transport-wired 默认 false/模式/endpoint/credential-ref），`SpokeOperationsService/Controller` 新增 `/api/v1/integrations/antifraud/evaluate` 经统一 transport/telemetry/审计调用，`CommerceIntegrationClient.antifraudEvaluate`；`RiskGateService` 在 `CE_ORDER_ANTIFRAUD_VIA_INTEGRATION_ENABLED=true` 时经 integration spoke 调用并保持 fail-closed | `SpokeReadinessServiceTest` 7 spokes + 真栈 readiness `antifraud:live`、telemetry 记录、风险决策路径通过 |
| P1-11 Legacy 残留与健康/配置引用 | `InfrastructureHealthService` legacy 探测保持默认关闭（`ce.admin.health.probe-legacy-services=false`）并纳入门禁；active runtime 配置与本地栈/compose 移除 legacy fapiao 引用；`check_transformation_governance.py` 新增“active 配置不得引用 legacy service URL”门禁；新增新特性开关在 Helm values 默认 false 的全量治理校验；`check_runtime_governance_assets.py` 校验 stub BFF 不得默认部署/启用 | `make harness-check` PASS（含新增门禁） |
| P1-12 OCP stock 投影无读取消费路径 | 明确库存实时权威为 OMS availability/reservation；OCP `stock` 作为只读主数据投影进入 `MasterDataProjectionService` allowed domains（`/api/v1/integrations/master-data/stock`），供运营/对账只读消费，不参与订单 ATP 扣减；真栈在 OCP 同步后断言 stock 投影可读且含 sourceId/version | 真栈 OCP 步骤 `items=8 stock=1` + stock 投影读取断言通过 |

## 3. 新增/调整配置开关（默认全部关闭）

- `CE_ORDER_CRM_IDENTITY_VERIFY_ENABLED=false`
- `CE_ORDER_CARRIER_FULFILLMENT_ENABLED=false`
- `CE_ORDER_OMS_STATUS_QUERY_ENABLED=false`
- `CE_ORDER_ANTIFRAUD_VIA_INTEGRATION_ENABLED=false`
- `CE_NOTIFICATIONS_EVENTS_ENABLED=false`
- `CE_DTC_CHANNEL_IDENTITY_ENFORCEMENT_ENABLED=false`
- `CE_INTEGRATIONS_SYNC_OMS_INVENTORY_ENABLED=false`
- `CE_SPOKES_ANTIFRAUD_TRANSPORT_WIRED=false`

以上开关均写入 runtime yml、Helm values（commerce/integration API+Worker）并纳入 `check_transformation_governance.py` 默认关闭门禁；验证栈由 `scripts/run-transformation-verify.sh` 显式开启以执行真栈验收。

## 4. 验证结果（2026-12-26）

| 验证 | 结果 | 证据 |
|---|---|---|
| `./mvnw clean compile -Dmaven.test.skip=true` | **PASS** | 全模块编译通过（`/tmp/mvn-clean-compile-arch.log`） |
| `make harness-check` | **PASS** | 权限目录 66/20、OpenAPI 74 active paths、SDK 238 ops、ownership、SLO/governance、新增开关/legacy 配置/stub BFF 门禁、迁移、secrets（`/tmp/harness-arch3.log`） |
| 后端单元测试（排除无 Docker 用例） | **PASS 522 tests** | common-security 16、common-web 36、common-event 24、admin-bff 119、configuration 29、payment-service 69、payment-runtime 13、management 23、commerce 79、integration 114；0 failures/errors |
| `bash scripts/run-transformation-verify.sh` | **PASS 40/40** | 新增 CRM 拒绝/接受、自动通知、Carrier 履约、OMS feed/status、Documents 生命周期、DTC 渠道/设备强制、active Fapiao 查询、OCP stock 读取等真栈步骤（`/tmp/gap-arch-verify5.log`） |
| `cd admin-console && npm run verify` | **PASS** | i18n 4992 keys、hygiene、contracts、tsc、Vitest 33、生产构建（`/tmp/npm-verify-arch2.log`） |
| 全量 Playwright | **PASS 316 passed** | 新增 Documents & certificates UI 用例（`/tmp/playwright-arch.log`） |
| 默认栈 UI smoke | **PASS 13 steps** | 仅预期 403 控制台日志（`/tmp/ui-smoke-arch2.log`） |
| UI 可用性监测 `npm run monitor:ui` | **PASS 56 checks** | 50 OK / 6 GATED / 0 FAIL（`/tmp/ui-monitor-arch.log`） |

## 5. 仍为 BLOCKED 的真实环境项（不伪造 PASS）

- **D-02**：本机无 Docker/MySQL/mysqld，MySQL/Testcontainers 真实迁移升级/回滚与跨租户容器级测试仍 BLOCKED；H2 MySQL 模式与静态迁移门禁已通过。
- **E-02**：真实 OMS/PSP/CRM/Fapiao/Carrier/OCP/Marketplace/SFY/Tmall BQ Hub/IdP/MyAccess 凭据与 staging 集群不可用，真实 sandbox 契约认证、staging 多实例/RabbitMQ/MySQL/Vault/SIEM/Chaos/DR 演练与上线签字仍 BLOCKED；本地协议 mock/H2 真栈结果不等同于生产验收。
