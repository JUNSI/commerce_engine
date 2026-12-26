# Commerce Engine 架构图对照代码审核与功能完备性评估

- **日期**: 2026-12-26
- **审核基线**: `fbe737bf`（`frontend/fe01b-approval-chain`）
- **审核依据**: 用户提供的 Commerce Engine 业务/集成架构图（零售与线上 DTC 触点、Marketplace、Social/MyAccess/OCP、CRM/Payment/Anti-fraud/Product Customization/Carrier/Notification/Documents、OMS 双向数据流）
- **审核方法**: 静态代码、迁移、契约、部署清单与既有验证结果交叉核对；未在本轮修改业务代码
- **结论**: **核心交易底座和外部集成骨架已较完整，但在"架构图每个业务闭环端到端接线"的标准下仍存在若干 P0/P1 缺口。** 当前仓库的 37/37 真栈脚本、314 Playwright、512 单元测试证明的是已实现 API/契约/H2+Mock 链路；它们没有覆盖下列未接线的业务流。

---

## 1. 总体结论

| 维度 | 评估 |
|---|---|
| 4 Runtime + Admin BFF 模块化单体 | **基本成立（本地/默认 Helm）**：Helm 默认只启用 4 个 Runtime（API/Worker）+ admin-bff；旧服务在 Helm `enabled:false`、compose 归入 `profiles:[legacy]` |
| 交易主链路（购物车→报价→订单→支付→履约→RMA/改单/预订单） | **本地真栈已闭环**，但部分外部节点仍停留在 API/契约层，未接入主流程 |
| 外部 Spoke 治理（OMS/CRM/OCP/Carrier/Fapiao/Marketplace2） | **框架完整**：统一 HTTP Spoke、签名/幂等/失败分类、Readiness/Telemetry/Operation 审计；但实际厂商适配器和部分业务触发未完成 |
| 数据归属与安全治理 | **本地能力完整**：ownership manifest、租户/Maison 强制隔离、JWT/PDP/step-up/高风险审批/审计链/隐私/密钥轮换均有代码与验证；真实 MySQL/staging/真实 IdP/PSP 仍需 D-02/E-02 |
| 架构图业务节点完整度 | **主要缺口见第 3 节**：CRM 客户身份校验未接入下单、Notification 未接入业务事件、Carrier 仅接入 RMA 取件、Documents 证书/零售单据未进入 active runtime、Fapiao 旧查询仍指向 legacy service、SFY 定制无专用适配器、OMS inventory feed/order status 只暴露端点未被消费 |

---

## 2. 架构图节点 × 代码证据 × 完备度

图例：✅ 基本完备（本地可验证）｜🟡 部分完备/仅 API 或默认关闭｜🔴 缺口/仅遗留服务 ｜ ⛔ 真实环境阻塞

| 架构节点 / 数据流 | 代码/证据 | 状态 | 审核结论与缺口 |
|---|---|---|---|
| **DTC 触点** website / Mini-program / CRC / Retail / Pop-up / Family sales | `apps/commerce-runtime/.../acceptance/DtcIngressController.java`（`/api/v1/dtc/{channel}/baskets|items|checkout|quotes|orders|payment-intents`）；`OrderChannelPolicy` 拒绝 marketplace 写；`ChannelIdentityService` 管理渠道客户端/设备 | 🟡 | `web/crc/retail` 默认可用；`mini_program/popup/family` 受 `ce.channels.extended-enabled=false` 默认关闭。统一 DTC API 存在，但**渠道客户端 secret/设备证书校验仅在 management-runtime 的 validate API，未在 DTC 入口或网关强制**；`bff-web/wechat/crc/pos/tmall` 均为静态 stub（只返回 `{id, source}`），不是真实触点 BFF |
| **Marketplace** Tmall / New.. | `IntegrationSyncService.runMarketplaceSync`（`marketplace2` 只读订单同步到 commerce `/api/v1/orders/marketplace-sync`）；`MarketplaceMirrorService` 售后/结算镜像；`OrderChannelPolicy`/`CommerceLegacyOrderController` 禁止 marketplace 写 | 🟡 | 只读同步、只读保护、镜像与结算差异已实现；但 **Tmall 专用 `adapters/tmall-adapter` 未纳入 integration-runtime 扫描/POM**，active 只有通用 `marketplace2` HTTP Spoke；`bff-tmall` 为 stub；真实 Tmall BQ Hub 连接属 E-02 |
| **Social platform / Social login** | `management-runtime/.../SocialLoginService.java`（OIDC authorization-code + PKCE/state/nonce + userinfo）、`SocialLoginController`（callback 可带 customerId 自动绑定）、`SocialAccountBindingService` | 🟡 | 通用 OIDC 社交登录与绑定完整；但默认关闭（`ce.identity.social-login.enabled=false`），默认 provider=`keycloak`，**无微信/Apple/社交平台专用适配器与厂商验签**；真实 IdP 属 E-02 |
| **MyAccess** Staff onboard/offboard | `StaffSyncService`（API/SCIM/Webhook/周期 reconcile + 吊销推送）、`StaffSyncController`、`ScimUserController`；五 Runtime 吊销校验此前已验证 | ✅（本地） | 入职/离职同步、角色漂移修复、吊销传播链路完整；真实 MyAccess/Keycloak 凭据属 E-02 |
| **OCP product master data / BTQ data** | `IntegrationSyncService.runOcpSync`：默认域 `product/store/customer/selling_entity/merchant/stock`，source=`OCP_BTQ`，版本/旧版本冲突/分页/checkpoint/stale；`MasterDataProjectionService` 供 commerce `ReferenceService` 的 Sales Workspace 参考数据 | 🟡 | 同步与 Sales Workspace 消费已实现；但同步默认关闭；`MasterDataProjectionService.ALLOWED_DOMAINS` **不包含 `stock`**，OCP stock 投影没有可读/可消费接口；真实 OCP/BTQ 连接属 E-02 |
| **Commerce Engine 核心交易** | commerce-runtime：cart/quote/order、`CommerceOrderAcceptanceService`、`FulfillmentProcessService`（库存预占/转单/OMS handoff/取消/改单/预订单/部分取消）、`RmaService`、`InventoryReservationService`、`CustomizationService`、`ContinuityService` | ✅（本地） | 交易主链路本地真栈与单测覆盖最完整；缺口主要在与其相连的外部节点未完全纳入同一流程（见 CRM/Carrier/Notification/Documents） |
| **CRM client identity validation** | `SpokeOperationsController /api/v1/integrations/crm/identity-verify` → `SpokeOperationsService.crmIdentityVerify`；`CommerceIntegrationClient.crmIdentityVerify` 已定义；`CrmCustomerService` 提供 CRM 360/consent 投影 | 🔴/🟡 | **未接线**：全仓仅 controller/service 定义，`CommerceIntegrationClient.crmIdentityVerify` 没有任何业务调用方；`CommerceOrderAcceptanceService` 只调用 `RiskGateService`，没有调用 CRM 客户身份校验。CRM 360/同意同步是独立管理/集成 API，不等于下单前身份校验 |
| **Payment** | payment-runtime + `PaymentIntentService`（intent/attempt/query/unknown）、`PaymentRefundService`（高风险审批/step-up）、PSP 回调验签（HMAC + 微信/支付宝 RSA）、`PaymentCallbackBindingPolicy`、`PspHttpTransport` 通用 live HTTP、`PspLiveGate` | ✅（协议/模拟）/⛔ | 支付主链路与回调安全完整；WeChat/Alipay/UnionPay 专用 `adapters/pay-*` 为 legacy 独立模块未嵌入 payment-runtime，当前 live 路径是通用 PSP HTTP endpoint；真实厂商 sandbox 证书/密钥/host 属 E-02 |
| **Anti-fraud** | `apps/commerce-runtime/.../acceptance/RiskGateService.java`：live HTTP fail-closed、simulator 默认关闭且显式标记、订单接受时调用；人工风控决策/SLA 接口存在 | ✅/🟡 | 业务调用已接入订单接收，失败不当作 PASS；但**未注册为 integration-runtime 的 Spoke readiness/telemetry/operation 账本**（`SpokeReadinessService` 只有 oms/crm/ocp/carrier/fapiao/marketplace2），而是 commerce 直连 `ce.spokes.antifraud.endpoint`，与统一集成治理不一致 |
| **Product Customization (SFY..)** | `CustomizationController/Service`（options/validate/confirm/compensate/requests）；`commerce-runtime` 通过 OMS `/customization/options` 获取外部选项；附件仅元数据校验+contentHash；UI Product Detail 接入 | 🟡 | 定制化配置/预览/篡改拒绝/补偿/OMS handoff hash 已实现（默认 `ce.customization.enabled=false`）；**无 SFY 专用集成端点/适配器**，选项完全依赖 OMS spoke；无真实附件上传/存储/签名下载；与图中直连 SFY 的语义不一致 |
| **Carrier** | `SpokeOperationsService`/`SpokeOperationsController`：address validate、rates、labels、pickups、cancel、tracking query；`CarrierCallbackService`：签名轨迹回调、去重/冲突/终态不降级/异常件；`RmaService.schedulePickup` 调用 `carrierPickup` | 🟡 | Carrier API/回调/异常运营完整；但**订单履约主流程未调用地址校验/费率/面单/取件/轨迹查询**（`carrierTracking` 无业务调用方），只有 RMA 预约取件调用 `carrierPickup`；正常发货链路与 Carrier 尚未闭环 |
| **Notification** | `NotificationService`（模板渲染、consent 校验、transport-wired fail-closed、provider HTTP、发送记录/重试）、`NotificationTemplateService`（maker-checker）、回执/投诉/退订撤销 consent、ops API/UI | 🟡 | 能力本身完整；但**没有任何 commerce/integration 代码调用 `/api/v1/notifications/send`，management-runtime 也没有 Rabbit/outbox 消费者**；订单/履约/RMA 事件不会自动触发通知。当前只有手工发送/运营 API |
| **Documents (fapiao / invoice / certificates)** | Fapiao：`integration-runtime` 新增完整 lifecycle（apply/retry/red-flush/reissue/download/callback/red-flush 审批）；旧 `admin-bff` 只读查询 `FapiaoQueryController` 默认调用 `service.fapiao.url=http://fapiao-service:8092`；`services/retail-document-service` 独立 legacy 服务（无 active runtime 接入） | 🔴/🟡 | **Fapiao 生命周期在新 integration runtime 已实现，但旧发票查询/UI 仍指向未在 Helm/本地栈部署的 `fapiao-service`**，默认环境下 `/admin/api/v1/fapiao` 会 503；**certificates/retail-document 没有进入 4 Runtime 或 admin-bff active API**，`retail-document-service` 只是 legacy 模块且迁移/实体字段不一致（V1 仅建少量列），图中 certificates 能力缺失 |
| **OMS — Order info / Order status** | `OmsCallbackService`（HMAC 签名/时间窗/租户/payload hash 去重/冲突/转发）+ `CommerceCallbackClient` + commerce `OmsCallbackController` + `FulfillmentProcessService.handleOmsCallback` | ✅ | 双向回调主链路已接线，支持幂等/冲突/乱序/终态单调；这是集成侧最完整的一条链 |
| **OMS — Stock val / rev / res / can** | `SpokeOperationsService` availability/feed/reserve/release/convert/restock/reservation-status；commerce `InventoryReservationService` + `FulfillmentProcessService` 调用 availability/ATP/reserve/convert/release/restock；`OMS` callback/库存对账 | ✅（本地） | 订单级库存预占、释放、转单、回补、可用量查询与对账已接入主流程；真实 OMS feed 仍属 E-02 |
| **OMS — Pre-order** | `FulfillmentProcessService.preorder/convertPreorder/expirePreorder` 调 `CommerceIntegrationClient.omsPreorder/omsPreorderCancel`；预订单 TTL/outbox/trace；V43 迁移 | ✅ | 已接线并验证创建/转换/过期释放流程 |
| **OMS — Order cancel / return / exchange** | `FulfillmentProcessService.cancel` → OMS cancel；`RmaService` → OMS return/exchange、carrier pickup、payment refund、restock；EXCHANGE 创建替换订单 | ✅（本地） | 主链已接线；Carrier tracking 查询本身仍未接入订单履约；真实 OMS 凭据属 E-02 |
| **OMS — Order modify** | `FulfillmentProcessService.modify/partial-cancel` → `omsModify` 外部操作账本 + 库存部分释放/金额更新 | ✅ | 已接线；部分取消与 OMS 修改幂等账本存在 |
| **OMS — Order query** | 本地订单查询 API/UI；`SpokeOperationsController GET /api/v1/integrations/oms/orders/{orderNo}` → `SpokeOperationsService.omsStatus`；`CommerceIntegrationClient` 无 `omsStatus` 调用 | 🟡 | 本地查询完整；**OMS 实时查询端点没有接入订单详情/对账/补偿流程**（无业务调用方），当回调和本地状态不一致时缺少主动查询兜底 |
| **OMS — Stock init / regular / update** | `IntegrationSyncService` OCP `stock` 域同步；`SpokeOperationsController /oms/inventory/sync`（CE→OMS 库存更新，被 `InventoryReservationService.adjust` 调用）；`GET /oms/inventory/feed`（OMS→CE） | 🟡 | **库存更新（adjust）已接**；但 OMS `inventory/feed` 只暴露 controller，`CommerceIntegrationClient.omsInventoryFeed` 无任何业务调用方/无定时消费/无 checkpoint，OMS 侧“初始化/常规库存”未真正进入 CE 投影或对账；OCP `stock` 投影又没有读取 API |
| **Runtime/治理/安全底座** | 4 Runtime + admin-bff；`ownership.yaml` + harness；PDP/delegation/access review；OIDC/SCIM/revocation；高风险审批/审计链/隐私/Feature flags/对账/异常中心/DR/契约与 SDK；D-02/E-02 记录 | ✅/⛔ | 本地治理能力最完整；默认 Helm 只启用 active Runtime；仍需 D-02（MySQL/Testcontainers）与 E-02（真实厂商/IdP/staging），不得宣称生产验收通过 |

---

## 3. 关键缺口（按优先级）

### P0 — 阻塞业务闭环 / 生产可用性

1. **Fapiao 旧查询指向未部署 legacy 服务**
   - 证据：`services/admin-bff-service/.../FapiaoQueryController.java` 默认 `service.fapiao.url=http://fapiao-service:8092`；`deploy/helm/commerce-engine/values.yaml` 的 `services` 没有定义/启用 `fapiao-service`；`scripts/run-local-h2-verify.sh` 只启动 4 Runtime + admin-bff。
   - 影响：默认栈/Helm 下 `GET /admin/api/v1/fapiao` 返回 503；前端 Invoice Query 的旧只读页不可用（新 Fapiao lifecycle 页面走 integration-runtime 可用，但旧的本地查询路径仍是断链）。
   - 建议：让 `FapiaoQueryController` 查询 integration-runtime 的 `integration_fapiao_requests`（或提供 active-runtime 查询 facade，正确转发认证与租户 scope），并移除对 legacy `fapiao-service` 的默认依赖；新增默认栈真实查询验收。

2. **CRM client identity validation 未接入下单主链**
   - 证据：`CommerceIntegrationClient.crmIdentityVerify()` 定义但全仓无调用方；`CommerceOrderAcceptanceService` 只做 `RiskGateService.assess`；`CrmCustomerService` 仅有 customer 360/consent API。
   - 影响：架构图要求的 CRM 客户身份校验只是可调用端点，不是订单/报价准入控制；换发/黑名单/身份不匹配不会阻断交易。
   - 建议：增加可配置开关（默认关闭或按灰度）在订单接收/支付前调用 identity-verify，采用 fail-closed 与明确错误结果；补充成功/拒绝/不可用/超时/重复幂等测试，并记录到决策。

3. **Notification 未接入订单/履约事件**
   - 证据：全仓对 `/api/v1/notifications/send` 的调用仅存在 management-runtime 自身 controller/ops；commerce/integration/payment 无通知客户端；management-runtime 无 `@RabbitListener` 业务消费者。
   - 影响：订单确认、支付、发货、RMA、发票等事件不会自动生成通知；通知只能手工调用，架构图中 CE → Notification 的自动流缺失。
   - 建议：消费 commerce/payment/integration outbox 事件（或由 commerce worker 调用 notification API，带内部服务身份和幂等键），模板渲染/consent 校验/失败入 DLQ/重试与回执闭环；补事件重复/乱序/撤回同意负例。

4. **Documents 的 certificates/零售单据能力缺失 active runtime 承载**
   - 证据：`services/retail-document-service` 仅是 legacy 独立服务，不在 4 Runtime POM/扫描中；无任何 active controller 通过 admin-bff 暴露；V1 迁移只创建 `id/status/created_at/updated_at`，与 `RetailDocument` 实体大量字段不一致；Fapiao 之外无 certificate/document issuance/download/void 流程。
   - 影响：架构图 Documents（fapiao/invoice/certificates）中发票生命周期已有，但 certificates/零售文档无生产可用归属模块。
   - 建议：明确产品范围：若 certificates 属 S0，则在 active runtime（建议 management-runtime 或 integration-runtime）建立单写入方 aggregate、迁移、API/权限/UI/审计与 OMS/SAP 对接；若不属于，则在决策与架构图中明确 de-scope/owner 签字，避免被误认为已覆盖。

5. **Carrier 仅接入 RMA 取件，未接入正常订单履约**
   - 证据：`CommerceIntegrationClient.carrierPickup` 只在 `RmaService.schedulePickup` 调用；`carrierTracking` 无调用方；地址校验/费率/面单无 commerce 侧调用；`FulfillmentProcessService` 无 carrier 调用。
   - 影响：正常发货的地址校验、运费/时效、面单、取件预约、轨迹查询没有通过 CE 编排；Carrier callback 只做被动的轨迹入库/异常队列。
   - 建议：在履约 Process Manager 中增加可选 Carrier 步骤（地址校验→费率/面单→取件→轨迹查询，失败按外部账本+补偿处理），或明确由 OMS 独占并记录边界；补端到端验收。

6. **OMS inventory feed / 实时 order status 仅暴露端点，未形成消费闭环**
   - 证据：`GET /api/v1/integrations/oms/inventory/feed` + `CommerceIntegrationClient.omsInventoryFeed` 无业务调用方/无定时任务/无 checkpoint；`GET /api/v1/integrations/oms/orders/{orderNo}` + `SpokeOperationsService.omsStatus` 无业务调用方；`CommerceIntegrationClient` 没有 `omsStatus` 方法。
   - 影响：OMS 侧库存初始化/常规库存变化、订单状态主动查询无法自动进入 CE 投影/对账；仅有被动回调与单次 API 调用。
   - 建议：实现带 checkpoint/失败重试/幂等投影的 OMS 库存 feed 消费任务；将 OMS 状态查询接入订单详情/对账/回调缺失补偿流程；用契约 mock 与失败场景验证。

### P1 — 架构节点完备性 / 治理一致性

7. **SFY Product Customization 缺专用适配器/附件存储**
   - 当前 options 通过 OMS spoke `/customization/options` 获取；无 SFY 直连配置/验签/厂商映射；附件只校验元数据不含对象存储与签名访问；默认开关关闭。
   - 建议：确认 Product Customization 的权威边界（若 OMS 代理 SFY，则文档化并补 OMS 契约；若 CE 直连 SFY，则新增 SFY spoke 适配器、重试/超时/幂等与附件存储）。

8. **Marketplace Tmall 专用适配器未嵌入 active runtime**
   - `adapters/tmall-adapter` 与 `contracts/integrations/tmall-bqhub.yaml` 存在，但 integration-runtime 只扫描 4 个 OMS adapter；`bff-tmall` 为 stub。当前只读 Marketplace 依赖通用 `marketplace2` HTTP spoke。
   - 建议：要么将 Tmall adapter/BQ Hub 契约纳入 integration-runtime 的 marketplace spoke，要么正式声明仅通过通用 protocol 接入并在 E-02 认证；归档 stub BFF。

9. **DTC 入口未强制渠道客户端/设备身份**
   - `ChannelIdentityService.validateClient/validateDevice` 仅在 management-runtime 暴露验证 API；`DtcIngressController` 只验 service JWT + channel path + tenant scope；`ChannelClient` 的 scopes/storeScope/quota/设备指纹未在 DTC 请求入口调用。
   - 影响：渠道/设备身份治理是"登记+可调用验证端点"，不是入口强制控制。
   - 建议：在 API 网关或统一入口过滤器强制 channel client/device 校验，传递已验证 clientId/scope/storeScope；补跨渠道、越门店、只读 Marketplace 请求、配额/吊销负例。

10. **Anti-fraud 未纳入统一 Spoke 治理**
    - `RiskGateService` 直接用 `ce.spokes.antifraud.*` 端点调用；`SpokeReadinessService` 无 antifraud，`SpokeOperationsService` 无 antifraud operation/telemetry 账本。
    - 建议：注册 antifraud spoke（或经 integration-runtime）并统一 readiness/telemetry/超时/熔断/审计；保留 fail-closed。

11. **Legacy 残留与部署/健康引用**
    - 根 reactor 仍包含全部 legacy services/adapters/BFF（Helm/compose 正确默认关闭/legacy profile）；但 `admin-bff` 的 `InfrastructureHealthService` 仍列出 `fapiao-service`、`retail-document-service` 等 legacy 地址；`FapiaoQueryController` 仍默认指向 legacy；`bff-*` 返回静态 stub 数据，若被误启用会提供假响应。
    - 建议：按 `LEGACY_SERVICE_ARCHIVAL_PLAN` 继续收敛，先从 active runtime 的默认调用/健康探测中移除 legacy 引用；harness 增加"active 配置不得引用 legacy service URL"门禁；stub BFF 归档或明确标记禁止部署。

12. **OCP stock 投影无读取/消费路径**
    - OCP 同步包含 `stock` domain，但 `MasterDataProjectionService.ALLOWED_DOMAINS` 无 `stock`；Sales Workspace/Quote 不读取 OCP stock 投影，库存实时校验走 OMS availability。需明确 stock 是经 OMS 还是 OCP 为权威，并在 projection API/消费者中统一，避免"同步了但没人用"。

### P2 — 真实环境与长期治理

13. D-02：真实 MySQL/Testcontainers 迁移升级/回滚/跨租户负例未执行；当前仅 H2 MySQL mode 与 harness 静态校验。
14. E-02：真实 OMS/PSP/CRM/Fapiao/Carrier/OCP/Marketplace/IdP/MyAccess 凭据与 staging 集群未认证；当前仅协议 mock/通用 HTTP transport 与本地演练。
15. 真实基础设施演练：staging 多副本、RabbitMQ/MySQL 故障、K8s 网络策略/Helm 渲染、Vault/SIEM、真浏览器 staging E2E，仍需目标环境。
16. 运营文档/架构图同步：`docs/development/PLATFORM_CORE_GAP_CLOSURE_EXECUTION_v1.0.md` 的 34 DONE 代表冻结计划项完成，不代表架构图所有业务流均已端到端接线；建议新增架构图节点追踪矩阵，逐项关联代码/测试/负责人，避免后续误判。

---

## 4. 已有优势（可复用基础）

- **交易与一致性底座扎实**：quote 快照/策略签名/幂等、order acceptance 风险闸门、fulfillment 外部操作账本、库存预占/释放/转单/回补、RMA RETURN/EXCHANGE、预订单、部分取消、Outbox/Inbox/DLQ/对账中心均有代码与 H2 真栈验证。
- **安全治理较完整**：统一 ownership/JWT/PDP/step-up/高风险审批/审计哈希链/吊销传播/SCIM 对账/隐私生命周期/PII 加密/Feature flags/DR 本地演练/契约/SDK 门禁均已落地。
- **外部 Spoke 框架可扩展**：统一 HTTP transport、回调验签/去重/冲突、readiness/telemetry/operation 审计、mock 外部服务与故障注入框架已具备；补齐新 vendor/业务触发主要是接线和契约工作，不需要重搭底座。
- **现有自动化门禁有效**：`run-transformation-verify.sh` 37/37、Playwright 314、`npm run verify`、512 个单元测试（排除 Docker）均作为回归基线；本轮审计发现的缺口多为"未接线/未触发/legacy 引用"，容易被现有门禁漏过。

---

## 5. 建议关闭顺序（验收驱动）

1. **先修 P0-1/2/3**：Fapiao 查询去 legacy、CRM identity 入口接线、Notification 事件触发——均为高影响且改动边界清晰，需各补"正常/拒绝/依赖不可用/幂等"真栈步骤。
2. **补 P0-4/5/6**：Documents/certificates 归属决策与实现、Carrier 正常履约编排、OMS feed/status 消费与对账补偿。
3. **再收敛 P1**：SFY/Tmall 边界确认、DTC 渠道设备强制校验、Anti-fraud spoke 治理、legacy 引用清理与 OCP stock 权威边界。
4. **最后执行 D-02/E-02 真实环境验收**：Docker/MySQL、真实厂商 sandbox/staging、RabbitMQ/Helm/Vault/SIEM/DR 演练；未具备环境前保持 BLOCKED，不伪造 PASS。

> 说明：本审核报告不修改任何既有 plan 文件；所有结论均基于当前基线静态代码与已有验证资产，未将 mock/H2 结果等同于真实 sandbox 或生产验收。
