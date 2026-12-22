# 平台后端架构合理性审查 v1.0

- **日期**：2026-12-21
- **审查基线**：`frontend/fe01b-approval-chain` @ `f4a92704`（回退 Version S 修复前的本地 HEAD；工作区除未跟踪的 `services/auth-forwarder-service/dump.rdb` 外干净）
- **对照计划**：`docs/development/VERSION-S.md`（S0 交付范围、VS-01～VS-24、退出条件 S-AC01～12）
- **审查范围**：`apps/`、`services/`、`platform/`、`adapters/`、`bff/` 的模块边界、安全与租户隔离、数据归属与迁移、事务/消息一致性、部署与 CI、契约与可观测性
- **审查方法**：静态代码与配置审查、部署清单/CI/网关/策略文件交叉核对；未修改任何业务代码，未进行运行时压测或生产环境验证
- **总体结论**：当前后端不是一套统一的 Version S 目标架构，而是"旧微服务 + 适配器 + BFF 完整保留"与"4 个 Runtime 通过重新扫描旧 service jar 拼接"的双轨架构并存。契约、数据归属、认证授权、Outbox/Inbox、跨服务事务和部署验证尚未收敛，直接阻塞 S-AC01/02/06/08/11/12 的成立。

## 0. 问题总览

| 编号 | 级别 | 问题 | 主要影响 | 对应 Version S |
|---|---|---|---|---|
| A-01 | P0 | 双轨部署与双权威写入入口 | 同领域两套库/两套写规则；旧入口未收口 | VS-01/02，S-AC01/06/08 |
| A-02 | P0 | 认证与授权非统一安全层，存在越权面 | 租户/工作空间隔离可被绕过 | VS-03/20/21，S-AC01/02 |
| A-03 | P0 | 数据归属不完整（Payment 无租户、Management 扫描缺表、BFF 自持领域数据） | 跨租户支付数据暴露、管理端 schema 不一致 | VS-03/09/16/19 |
| A-04 | P1 | Outbox/Inbox 事件架构未闭环 | 重复/丢失/租户丢失事件，异步路径不可验证 | VS-04/16/17，S-AC08/09/11 |
| A-05 | P1 | 外部 HTTP 调用位于数据库事务内，跨服务无契约客户端 | 长事务、故障放大、trace 断裂 | VS-16/17/19 |
| A-06 | P1 | 政策快照三套实现、对称共享密钥、pinned 历史过期失效 | 旧 quote/order 过期后无法验证；签名密钥扩散 | VS-10/11/12，S-AC06 |
| A-07 | P2 | 租户查询全量加载/内存过滤、内存配额、审计单线程队列 | 大数据量与多副本下错误/性能风险 | VS-19/24，NFR-P |
| A-08 | P2 | 迁移重复脆弱、Flyway 特例、Bean 冲突检测失效 | schema 漂移、启动依赖 override 掩盖问题 | VS-01/02 |
| A-09 | P2 | 调度重复执行、compose 端口冲突、Runtime 不进 CI | 上线不可复现、任务重复、缺少 Runtime 镜像与策略 | VS-01/24 |
| A-10 | P2 | OpenAPI/错误模型/追踪上下文与代码脱节 | 契约门禁失真、错误语义不一致、链路不可关联 | VS-19/24 |

---

## 1. P0 级：直接影响隔离、单一写入与安全边界

### A-01 双轨部署与双权威写入入口仍然存在

**现状与证据**

- `deploy/docker-compose.apps.yml` 仍包含 **61 个服务**：24 个旧业务服务、21 个 Adapter、5 个 BFF、4 套 Runtime（API + Worker）。
- Helm `deploy/helm/commerce-engine/values.yaml` 仍同时部署 **26 个服务**，旧服务与 Runtime 并存，而不是只部署目标架构。
- 4 个 Runtime 通过依赖旧 service jar 并重新扫描包/实体/仓库来拼接能力：
  - `apps/commerce-runtime` 的 `CommerceRuntimeApplication` 在 `scanBasePackages` 中包含 `cart.application/adapter.web/adapter.amqp`，在 `@EntityScan`/`@EnableJpaRepositories` 中包含 `cart`、`order`、`catalog`、`customer`、`inventory`、`campaign` 等领域，但 migration 只创建了其中一部分表；
  - 同时存在 `services/order-service/.../OrderController` 的 `/api/v1/orders` 和 `apps/commerce-runtime` 的 `CheckoutOrderEndpoint`、`CommerceLegacyOrderController` 的 `/api/v1/orders`；
  - `apps/payment-runtime` 扫描整个 `payment.adapter/application/infrastructure`，包含旧 `PaymentController`/`PaymentIntentController`；
  - `apps/management-runtime` 扫描整个 `com.deepcommerce.configuration` 包（仅排除启动类），并额外引入 `admin-bff-service`、`admin-domain-service` 依赖。
- 旧服务在 compose 中默认 `SPRING_JPA_HIBERNATE_DDL_AUTO=update`、`SPRING_FLYWAY_ENABLED=false`，各自连接旧库（`order_db`、`payment_db` 等）；Runtime 使用新库（`commerce_runtime`、`payment_runtime` 等）。同领域存在两套真源与两套写入规则。
- `services/admin-bff-service` 有 18 个 gRPC 客户端指向旧服务（订单、支付、配置项、审批、对账等）；compose 中 `ORDER_SERVICE_HOST=order-service` 仍指向旧服务，`run-local-h2-verify.sh` 才临时把 `SERVICE_ORDER_URL/SERVICE_PAYMENT_URL` 改到 Runtime。
- `.github/workflows/ci.yml` 的 `build-docker` 矩阵只包含旧 service、adapter、BFF，**不包含任何 `apps/*-runtime`**。
- `deploy/istio/authorization-policies/` 生成的全部是旧服务策略，没有任何 Runtime 的 AuthorizationPolicy。
- 旧服务与 Runtime 的网关路由并存：Kong 路由指向新 Runtime，但 compose/Helm/CI/旧 gRPC 依赖仍保留旧服务。

**影响**

- 直接违背 VS-01（工程收口）、VS-02（唯一权威写入口、旧入口退役、迁移归属）。
- S-AC01 的双 Maison 隔离、S-AC06 的版本切换、S-AC08 的重复提交仅一个订单，都可能被旧入口/旧库绕过或产生双份事实。
- 任何业务规则修改需要跨 Runtime/旧 service 两处同步，长期不可维护。

**建议**

1. 固化唯一目标拓扑：只保留 4 个 Runtime + admin-bff；旧服务从 compose/helm/CI/网关/授权策略中移除或显式禁用，并建立路径/gRPC/MQ 级别的退役清单。
2. 停止 Runtime 跨领域 `EntityScan`/`@ComponentScan`；若选择模块化单体，应固定模块边界与同名 Bean 约束，不再同时保留旧独立 deployable。
3. 将 `apps/*-runtime` 纳入 CI 镜像构建、集成测试、Istio 策略与 Helm 默认部署清单。

### A-02 认证与授权不是统一安全层，存在明显越权面

**现状与证据**

- 项目未引入 Spring Security，认证/授权完全依赖各模块手写拦截器与控制器逻辑，覆盖不一致：
  - `apps/commerce-runtime/.../trace/TraceController`（`GET/POST /api/v1/traces`）与 `continuity/ContinuityController`（`/api/v1/continuity/**`）不校验 `Authorization`，只信任 `X-CE-Tenant-Id`；
  - `QuoteController.priceBook()` 同样只依赖租户头；
  - `services/payment-service/.../PaymentController` 的 `GET /{id}`、`GET /`、`{provider}/initiate`、`{id}/close`、`{id}/refund`、`{id}/extend`、`{provider}/installments`、`installment/create`、`pay-by-link/*`、`split/*`、`order/{orderNo}` 等端点无身份校验（仅 `create`/`pay` 检查 internal token）；
  - `services/configuration-service/.../ApprovalController`、`CanaryController` 无任何认证，并被 `management-runtime` 扫描加载。
- `platform/common-web/.../OwnershipEnforcementFilter` 只检查无签名 `X-CE-Tenant-Id`/`X-CE-Maison-Id` 等请求头是否存在且格式合法，不把请求头绑定到 JWT claims；旧服务默认 `ce.ownership.mode=observe`。
- `apps/integration-runtime/.../IntegrationPermissionInterceptor`：
  - 方法/类上没有 `@RequirePermission` 时直接 `return true`（fail-open）；
  - `JwtVerifier` 使用 `requireTenant(false)`，且拦截器不校验 JWT tenant 与 `X-CE-Tenant-Id` 一致，持有 A 租户 token 的集成角色可携带 B 租户头操作 B 租户的集成治理；
  - 第 68 行在未配置 secret/JWKS 且 issuer 为默认 `ce-local-dev` 时，回退到硬编码密钥 `local-dev-hmac-secret-change-me-32bytes`。
- `WorkspaceTokenService` 只支持 HS256 共享密钥（没有 JWKS 路径）；切换工作空间时签发 `kind=SERVICE`、`scope="admin order:write policy:read"` 的 token，并与 commerce、payment、management、admin-bff 共用同一 HMAC secret；生产 Keycloak/JWKS 路径未覆盖工作空间切换。
- Kong `deploy/kong/kong.yml` 自相矛盾：commerce 路由剥离 `X-CE-Tenant-Id`、`X-CE-Maison-Id` 等头却未配置重新注入；payment 路由未剥离 `X-CE-*` 且没有认证插件。
- `services/admin-bff-service/.../AuthController` 在 `dev/local/test` profile 下 `/admin/api/v1/auth/login` 只检查用户名和密码非空，**不校验密码**，按用户名分配角色并签发 24 小时 token；compose 默认 `SPRING_PROFILES_ACTIVE=dev` 并使用默认开发 HMAC secret。
- `platform/common-web/.../CorsConfig` 为 `allowCredentials(true)` + `allowedOriginPatterns("*")`；Runtime 因排除 `CommonWebAutoConfiguration` 且未显式 import，`CorsConfig`、`SecurityHeadersFilter`、`GlobalExceptionHandler` 实际未加载，旧服务与 Runtime 的安全/错误行为不一致。

**影响**

- 违背 VS-03（三应用同线程 A→B→无身份隔离）、VS-20/21（无权限边界可辨别）与安全 NFR。
- 通过 Kong 暴露的 payment 路由可直接匿名携带任意 `X-CE-Tenant-Id` 访问支付查询/关闭/退款等端点；trace/continuity 可被任意写入或读取；integration 存在跨租户治理越权。

**建议**

1. 引入统一的 Spring Security 资源服务器与默认拒绝策略：JWT/JWKS 验证、统一 claim 解析、统一异常/安全头、统一权限评估。
2. 租户/Maison/市场/销售主体等 scope 只从已验证 token（或签名后的内部调用上下文）推导，禁止直接信任客户端请求头。
3. 内部服务调用使用 mTLS 或短期服务 token；生产禁止 HMAC 兜底密钥，缺失配置启动即失败。
4. 收紧 dev 登录：仅 local profile，要求真实身份源或明确测试开关，无默认密钥/默认账号。
5. 移除或严格限制 `ApiProxyController` 通用代理；禁止将下游 4xx/5xx 包装为 HTTP 200。
6. 统一 CORS 策略为显式允许来源，不再使用通配符 + credentials。

### A-03 数据归属不完整

**现状与证据**

- `Payment`、`Refund` 实体没有 `tenantId` 字段；`PaymentService.findById`、`listPayments`、`findByOrderNo`、`refund` 等查询不携带租户范围；数据库虽创建 `payment_ownership`、`refund_ownership` 表（payment V4），但全仓 Java 代码未引用这些表或对应实体。
- `management-runtime` 的 `@EntityScan`/`@EnableJpaRepositories` 扫描整个 `com.deepcommerce.configuration.domain`，包含 `ApprovalInstance`、`ApprovalStep`、`ApprovalChain`、`FeatureFlag`、`ConfigEntry`、`ComplianceRule`、`ConfigHistory` 等实体/仓库，但 `platform/common-persistence/.../db/ce-application/management/` 未创建这些表；这些旧 controller 被扫描后落在无 schema 支撑的持久化模型上。
- `admin-bff-service` 自持大量领域表：`orders`、`order_items`、`payments`、`payment_transactions`、`products`、`customers`、`reservations`、`sagas`、`config_entries`、`feature_flags` 等；`DataSeeder` 默认 `admin.bff.legacy-seed.enabled=true`，启动时向 `admin_bff_db` 写入合成数据；`AdminController.getDashboardKpi()`/`listOrders()` 使用本地 `paymentRepository.findAll()` 补齐支付状态。
- `admin-bff-service` 挂载 `/var/run/docker.sock` 并提供容器启停/备份恢复端点（`DockerManagementService`），把运维控制面混入业务 BFF，也与 K8s 部署模型冲突。

**建议**

- 为 Payment/Refund 建立真实租户归属：至少通过 `PaymentIntent`/`payment_ownership` 强制关联，或给支付表增加不可变 `tenant_id`/`scope` 并让 repository 查询强制带范围。
- `management-runtime` 只扫描工作空间/政策/配置治理相关组件，退役旧 config/approval/flag 端点与仓库。
- `admin-bff` 改为无状态 BFF：不再持有领域表、默认 seed 或容器管理能力；所有业务数据通过 Runtime API 获取。

---

## 2. P1 级：一致性、事件与政策治理

### A-04 Outbox/Inbox 事件架构未闭环

**现状与证据**

- `platform/common-event/.../consumer/InboxRabbitListener.dispatch()` 是 `// TODO: route to concrete handler` 空实现；`InboxProcessor` 在全仓没有调用方；`ce.inbox.enabled` 默认 false。
- 除旧 `order-service`、`saga-orchestrator` 的 `@RabbitListener` 外，Runtime 没有任何 outbox 事件消费者。
- `OutboxRelayPoller` 未使用已实现的 `OutboxLeaseService`/`OutboxEventRepository.lockNextClaimable()`：
  - 直接 `findTop100ByProcessedAtIsNullOrderByCreatedAtAsc()` 无锁查询，多副本会重复发布；
  - `@Transactional` 包住 Rabbit 发布和 `markProcessed`，publisher confirm NACK 只记录日志，事件已被标记处理，导致静默丢失或重复；
  - 单事件异常被 catch 后继续提交事务，没有失败重试/退避状态。
- `CloudEventUtils.build()` 使用 `TraceContext.getTenantId().orElse("default")` 写入 CloudEvent `tenantid` 扩展；relay 在调度线程运行，没有请求上下文，导致所有 outbox 事件的 `tenantid` 都是 `default`，与 `OutboxEvent.tenantId` 不一致。
- `PaymentEventPublisher.saveEvent()` 绕过 `OutboxWriter`，直接 `new OutboxEvent()` 保存，未设置 `eventId`、`tenantId`、`sourceService`、`aggregateVersion`；重投时生成新的随机 event id，消费端按 event id 去重失效。
- `OutboxLeaseService` 以及 `lockNextClaimable` 使用 MySQL 方言（`FOR UPDATE SKIP LOCKED`、`FROM_UNIXTIME`），但未被实际使用，也未在 H2 验证。
- `scripts/run-local-h2-verify.sh` 全部 Runtime 均设 `CE_OUTBOX_RELAY_ENABLED=false`；compose 只有 worker 实例打开，本地 smoke 无法覆盖 outbox/inbox 路径。

**建议**

- 所有事件发布统一走 `OutboxWriter`（强制可信归属 facts、稳定 eventId）；实现"租约领取 → 发布确认 → 条件完成 → 失败释放/重试"的 relay，支持多副本与崩溃重放。
- 实现真正的 Inbox 事件分发（按事件类型注册 handler，事务内去重与聚合版本控制，失败隔离到 DLQ）。
- 用 Testcontainers MySQL + RabbitMQ 验证并发 relay、publisher NACK、崩溃后重放、重复消费和租户扩展正确性。

### A-05 外部 HTTP 调用位于数据库事务内，跨服务无契约客户端

**现状与证据**

- `services/payment-service/.../PaymentIntentService.createIntent()` 为 `@Transactional`，内部同步执行：
  - `verifyQuote`/`verifyOrder` 对 commerce-runtime 的 3 秒 HTTP 调用（`PaymentIntentService.java:606,672`）；
  - `PaymentPolicyService.verifyForPayment` 的策略验证/远端读取；
  - `emitTrace` 同步 HTTP POST 到 commerce-runtime `/api/v1/traces/events`（2 秒超时，不带 Authorization，仅带租户头）。
- `apps/commerce-runtime/.../QuoteService.createQuote()`（`QuoteService.java:201`）在 `@Transactional` 内调用 `RuntimePolicyService.requireActiveSnapshot` 同步访问 management。
- `apps/integration-runtime/.../OmsSellableProjectionService.query()`（第 54 行）在 `@Transactional` 内调用 OMS HTTP 端点。
- 上述调用均为手写 `java.net.http.HttpClient` + 字符串拼接 URL + 手写 `JsonNode` 解析，没有共享客户端、统一超时分级、熔断、重试和契约校验。
- `TraceContext` 不解析/传播 W3C `traceparent`；跨服务 HTTP/Rabbit 调用未传递 trace 上下文，payment 写入 commerce 的 trace 事件会在接收端生成新的 traceId。

**影响**

- 外部依赖慢/抖动时长时间占用数据库连接与行锁，放大故障面。
- 数据库写入与外部 trace/策略状态不一致，没有补偿机制。
- 违背 VS-17/VS-19 对故障分支、可追踪性和恢复的要求，影响 S-AC11/12。

**建议**

- 将远程验证/查询移出数据库事务（先验证或使用本地投影，再用短事务落库）；trace 通过 outbox 或统一内部事件异步发送。
- 基于共享契约生成/维护类型化客户端，统一超时、重试、熔断、错误映射；传播 traceparent / correlation id。
- 对强制一致性边界显式设计 outbox/saga 与补偿，不用同步 HTTP 串联长流程。

### A-06 政策快照治理三套实现、对称共享密钥、pinned 历史失效

**现状与证据**

- 相同职责的签名、哈希、canonical JSON、缓存校验存在三份独立实现：
  - `apps/commerce-runtime/.../quote/RuntimePolicyService.java`（354 行）
  - `services/payment-service/.../PaymentPolicyService.java`（458 行）
  - `services/configuration-service/.../PolicySnapshotVerifier.java`（359 行）
- 三处均使用 HMAC-SHA256 与共享 `CE_POLICY_SIGNING_SECRET`；commerce、payment、management 都持有签名密钥，任一运行时泄露即可伪造任意政策快照。目标应为 management 私钥签名、Runtime 公钥验签。
- **pinned 快照语义错误**：
  - `RuntimePolicyService.verifySignatureAndContent(..., boolean requireActive, ...)` 的 `requireActive` 参数在方法内未使用，第 255 行对 pinned 快照同样执行 `if (expiresAt != null && !now.isBefore(expiresAt)) throw`；
  - `PaymentPolicyService.verifyManifest(..., boolean pinned, ...)` 同样未使用 `pinned`，第 311 行无条件检查 `!now.isBefore(expiresAt)`；
  - 结果是旧 quote/order 绑定的不可变历史快照在发布 TTL 过期后 `verifyPinned` 失败（此前本地 H2 栈旧 quote 支付 403 即该现象），直接违背 VERSION-S S-AC06"新交易使用新版本，旧交易不变"以及代码注释"Pinned snapshots remain immutable historical facts"。
- 默认 `CE_POLICY_RELEASE_TTL_HOURS=24`，发布 24 小时后自动过期，运营上需要每天重新发布/激活，脆弱且会放大上述历史交易失效问题。

**建议**

- 抽取共享的 policy snapshot 校验组件，三处复用，避免继续漂移。
- 签名改为非对称（management 私钥、Runtime 公钥），并建立密钥轮换方案。
- 区分 active 快照的有效期校验与 pinned 历史快照的完整性校验：pinned 只校验签名、哈希、scope、内容完整性和不可篡改性，不因发布时间 TTL 过期而拒绝历史交易。
- 重新设计发布有效期/撤销/轮换语义，避免默认 24 小时过期成为交易可用性的隐式前提。

---

## 3. P2 级：可扩展性、迁移、调度、契约与测试

### A-07 租户查询与列表全量加载/内存过滤

- `apps/commerce-runtime/.../trace/TraceService.query()` 第 70 行在按 reference 查询时执行 `repository.findByTenantIdOrderByOccurredAtAsc(tenantId)` 拉取该租户全部 trace 事件，再在内存 `details.contains(reference)`；事件增长后线性劣化。
- `apps/commerce-runtime/.../CommerceLegacyOrderController.list()`（第 118–119 行）先分页查全表 `findAll(pageable)`，再逐条查 `OrderOwnership` 在内存过滤，并返回 `PageImpl(visible, pageable, visible.size())`：分页 totals 语义错误，且随数据量增长代价高。
- `admin-bff AdminController.getDashboardKpi()` 拉取 `listOrders(0, 1000)` 在内存统计；`listOrders()` 第 549 行 `paymentRepository.findAll()` 全量内存分组补支付状态。
- `TenantQuotaFilter` 使用 JVM 内 `ConcurrentHashMap` 分桶，多副本下限额不共享；Kong 限流使用 `policy: local`；`SiemAuditForwarder` 单线程 `ExecutorService` 无界队列，实例宕机时审计事件丢失。

**建议**：查询从 SQL 层带租户/范围条件与索引，分页 count 走数据库；配额放 Redis；审计事件持久化/经消息队列投递。

### A-08 迁移体系重复脆弱、Bean 冲突检测失效

- 平台 DDL 在四个 owner 目录与旧服务 `db/migration` 中重复拷贝（仓库内 `outbox_events` 定义出现 29 次、`consumed_events` 29 次、`dead_letter_events` 29 次、`idempotency_records` 25 次）；`policy_releases`、`workspaces`、`config_items` 等在 `configuration-service` 与 management owner 各定义一套。
- `management-runtime` 因 `V2__outbox.sql` 版本冲突绕过 `ApplicationMigrationComposer` 单独配置 Flyway；`payment-runtime` 用 `RuntimeMigrationClassLoader` 根据 jar URL 包含 `"payment-service"` 字符串过滤迁移资源，打包方式变化即失效；payment 迁移序列缺 `V3`。
- 旧服务 compose 使用 `ddl-auto=update` + Flyway 关闭；Runtime 使用 Flyway，schema 真源不一致。
- `RuntimeBeanConflictDetector` 位于 `common-web` 且通过 `context.getBeanDefinitionNames()` 计数检测冲突，但 Spring 容器返回的名字天然唯一，检测永远不触发（并且 Runtime 排除了 `CommonWebAutoConfiguration`，该检测器本身也不会被加载）；旧服务则通过 `spring.main.allow-bean-definition-overriding=true` 掩盖真实冲突风险，例如 `RabbitListenerConfig` 与 `RabbitEventConfig` 都声明同名的 `rabbitListenerContainerFactory` Bean（前者带 `@ConditionalOnMissingBean`，结果依赖加载顺序）。
- 4 个 Runtime 的 `@SpringBootApplication(excludeName=...)`、`@Import(...)`、Flyway 初始化代码大段复制；`management-runtime` 打入 `admin-bff-service`/`admin-domain-service` 依赖但不扫描，造成依赖膨胀与 CVE 面扩大。

**建议**：按数据库 owner 单一维护迁移，平台 DDL 单一来源；移除 bean override 依赖并修正检测器（基于 bean 类型/名称冲突注册表或直接依赖 Spring 默认禁止覆盖）；抽共享 Runtime 启动 auto-configuration，清理无用依赖。

### A-09 调度重复执行、部署冲突、Runtime 不进 CI

- `services/payment-service/.../PaymentTimeoutScanner` 无 `@Profile`/分布式锁，`payment-api`、`payment-worker` 及 API 多副本都会执行 `@Scheduled` 扫描并自动关闭过期支付；旧 payment-service 也运行同一 scanner。
- Helm 中 `admin-bff-service` `replicas: 2`；`CrmSyncRetryScheduler`、`PendingEventRetryScheduler`、`AdapterMetricAggregator` 均无分布式锁，会重复重试/聚合。
- `deploy/docker-compose.apps.yml` 中 `cdc-relay-service` 映射 `8112:8110` 与 `integration-runtime` 的 `8112:8080` 端口冲突，同一 compose 无法全部启动。
- `.github/workflows/ci.yml` 不构建 Runtime 镜像；Istio 授权策略只覆盖旧服务。
- `OutboxRelayPoller` 是否运行完全依赖环境变量，且无 profile 约束；本地 H2 脚本默认关闭，异步主链路未被验证。

**建议**：引入 ShedLock/数据库锁统一调度；清理 compose 端口与服务清单；CI 增加 Runtime 镜像、集成测试和策略生成；调度任务与 API 副本解耦。

### A-10 契约、错误模型与可观测性脱节

- OpenAPI 与当前代码不一致：
  - `contracts/openapi/configuration.yaml` 仍描述已退役的 `/api/v1/configs`、`/api/v1/flags`，实际生效接口为 `/api/v1/config/effective|items|definitions`、`/api/v1/workspaces`、`/api/v1/policy-releases`、`/api/v1/policy-decisions`；
  - `contracts/openapi/admin-bff.yaml` 路径为 `/api/v1/admin/orders`，实际控制器为 `/admin/api/v1/orders`；
  - `/api/v1/quotes`、`/api/v1/continuity`、`/api/v1/traces`、`/api/v1/payment-intents`、`/api/v1/integrations` 等活跃 S0 路径没有当前契约；
  - `contracts/openapi/saga-orchestrator.yaml` 不是合法 YAML（解析报错），CI 的 Spectral lint 一旦执行会失败。
- 存在两套 `Result` 类型：`com.deepcommerce.platform.result.Result`（仅 data/traceId）与 `com.deepcommerce.common.web.dto.Result`（code/message/data/traceId/timestamp）；多个 controller 返回裸 `Map` 或手写 `ResponseEntity`，错误码到 HTTP 状态映射各自 switch；Runtime 未加载 `GlobalExceptionHandler`、`IdempotencyKeyInterceptor`、`SecurityHeadersFilter`，错误响应与安全头不一致。
- `TraceContext` 只生成 UUID traceId，不读取 W3C `traceparent`，跨服务调用不传播 trace 头发送；TraceService 依赖 reference 字符串与 details 内容扫描做关联，而非真实 trace 关联。
- 测试数量 111 个 test class，但关键缺口在于缺少 Runtime 在真实 MySQL（Flyway）、RabbitMQ（Outbox/Inbox/DLQ）、ES、多副本并发、网关/K8s 下的集成验证；H2（`MODE=MySQL`）掩盖了 MySQL 方言与锁行为差异。

**建议**：以活跃 S0 controller 为源生成/校验 OpenAPI 契约并接入 CI 覆盖门禁；统一 Result/错误处理与安全过滤器；接入 W3C traceparent 传播；补充 Testcontainers 与真实基础设施验证。

---

## 4. 与 Version S 工作包的差距映射

| Version S | 当前架构状态 | 主要阻塞项 |
|---|---|---|
| VS-01 工程收口 | Partial | A-01、A-08、A-09、A-10：Runtime 未进 CI/策略；迁移重复；契约/事件 schema 门禁失真 |
| VS-02 旧入口与写入归属 | Blocked | A-01、A-03：旧服务/旧 gRPC/BFF 仍在线写入旧库；compose/Helm 双轨 |
| VS-03 范围隔离 | Blocked | A-02、A-03：请求头信任、无认证端点、Payment 无租户列、跨租户 integration 越权 |
| VS-04 幂等/Outbox/Inbox/搜索恢复 | Blocked | A-04：Inbox 空实现、relay 无锁/丢租户/丢事件、PaymentEventPublisher 绕过 OutboxWriter、本地关闭 relay |
| VS-09～12 配置/审批/政策 | Partial/Blocked | A-03（management 扫描缺表/旧 config 端点）、A-06（三套校验/对称密钥/pinned 过期）、A-02 |
| VS-13～16 Integration/Payment | Partial/Blocked | A-02（payment/integration 安全）、A-03（Payment 数据归属）、A-05（事务内 HTTP） |
| VS-17～19 连续性/追踪 | Partial/Blocked | A-02（trace/continuity 无认证）、A-05（trace 同步 HTTP 与 trace 断裂）、A-07（trace 全量扫描） |
| VS-20～23 工作空间/UX 后端支撑 | Partial | A-02（workspace token 共享 HMAC/无 JWKS）、A-03（admin-bff 自持数据/代理越权） |
| VS-24 三轮 S-AC01～12 | Blocked | 上述 P0/P1 未收敛前无法在最终 main 上稳定复验；外部 MySQL/RabbitMQ/ES 与三轮证据仍缺 |

## 5. 建议修复顺序

1. **先定拓扑与写入口（VS-01/02）**：冻结/下线旧服务、旧 gRPC、旧队列；清理 compose/Helm/CI/Istio；停止 Runtime 跨模块 EntityScan，确立唯一 schema 与写入口。
2. **统一安全边界（VS-03）**：Spring Security + JWT/JWKS + 默认拒绝 + claim 驱动 scope；去掉 header 信任、硬编码 HMAC 兜底、dev 登录无密码、CORS 通配。
3. **补齐数据归属与持久化（VS-03/04）**：Payment tenant/ownership；清理 management-runtime 扫描；合并迁移来源、移除 Flyway/bean override 特例。
4. **打通 Outbox/Inbox 与事务边界（VS-04/16/17）**：OutboxWriter 统一入口、租约+幂等 relay、真实 consumer、HTTP 移出事务、trace 上下文传播。
5. **修正政策生命周期（VS-10/11/12）**：三套校验合一、非对称签名、pinned 历史不再因 TTL 过期失效、明确撤销/轮换。
6. **契约与可观测性收口（VS-19/24）**：活跃 S0 OpenAPI 契约与 47 路径覆盖门禁、统一错误模型、W3C trace、指标/告警。
7. **调度/部署/证据闭环（VS-24）**：分布式锁、compose 端口与服务清理、Runtime CI 镜像、真实 MySQL/RabbitMQ/ES 上连续三轮 S-AC01～12。

## 6. 审查边界与待补验证

- 本报告基于 `f4a92704` 静态审查，未覆盖前两轮 Version S 修复 commit（`1ab94169`、`ab4f9fdf`，已回退，仅保留标签 `v20261221-pre-rollback-backup` 等），也未修改任何计划文件。
- 未在真实 MySQL/Redis/RabbitMQ/ES/Keycloak/K8s 环境中执行运行时验证；A-01～A-10 中标注的端口冲突、迁移/表缺失、CI/策略缺口均可由静态文件直接确认，但性能与故障行为仍需目标环境实测补充。
- 未覆盖客户实施项（真实 PSP/OMS/SAP/CRM、Keycloak/Vault/SIEM/Kong/WAF、三轮最终 main SHA S-AC01～12），这些仍属于外部验收边界。

---

## 7. 修复实施记录（2026-12-21）

> **状态口径说明**：首轮修复（commit `c99828e1`，决策 D-60～D-63）后本节曾将 A-01～A-10 全部标记为“已修复”，复核发现 A-01/A-02/A-03/A-04/A-05/A-06/A-07/A-09/A-10 仍存在未闭环项，该标记不准确。第二轮已在标签 `v20261221-pre-backend-arch-fix-p2` 之后补齐剩余代码、配置、网关/网格、契约与文档（决策 D-64～D-67）。下表“状态”区分**代码/默认配置闭环**与**外部环境验收待补**；真实 MySQL/RabbitMQ/ES/Keycloak/Vault/Kong/Istio/K8s 实联与最终 main SHA 三轮 S-AC01～12 仍属外部验收边界。

| 问题 | 当前状态 | 首轮修复（D-60～D-63） | 第二轮补齐（D-64～D-67） |
|---|---|---|---|
| A-01 双轨部署与双权威写入 | 代码/默认配置已闭环；外部联调待补 | compose 旧服务/适配器/BFF 归入 `profiles: [legacy]`，默认仅启动 4 Runtime API/Worker + admin-bff + admin-console；Helm 旧服务默认 `enabled: false` 并启用 Runtime；修复 8112 端口冲突；移除 `Dockerfile.service` 与 bean-definition override；commerce-runtime 清理未使用依赖/扫描；management-runtime 移除 admin-bff/admin-domain 依赖与越界扫描；旧配置/审批/canary 标记 `legacy-config`。 | CI `build-docker` 矩阵仅保留 admin-bff 与 4 个 Runtime；`OutboxRelayPoller` 仅由 `commerce-worker`/`payment-worker` 加载；旧领域事件发布者统一经共享 `DomainOutboxPublisher` → `OutboxWriter`，不再直接 `new OutboxEvent`；admin-bff 旧领域本地写入口默认返回 `410 Gone`（`ce.admin.legacy-local-domain-writes.enabled=false`）并移除合成对账数据；新增 `docs/archi/Legacy-Entry-Retirement_v1.0.md` 退役清单。 |
| A-02 认证与授权边界 | 代码/默认配置已闭环；外部联调待补 | `OwnershipEnforcementFilter` 在 enforce/require-auth 下强制验证 JWT 并要求租户/maison 头与 token claims 一致，绑定 `VerifiedIdentityContext`；新增共享 `RuntimePermissionInterceptor`；Integration 拦截器移除硬编码密钥并 fail-closed；`WorkspaceTokenService` 支持 JWKS；trace/continuity/price-book 纳入鉴权；CORS 显式来源；admin-bff dev 登录校验 `CE_ADMIN_DEV_PASSWORD`；API Proxy 只读并透传下游状态。 | integration/management 默认 `ce.ownership.mode=enforce`；`RuntimePermissionInterceptor` 支持 `a|b` 权限表达式并在 commerce/cart/payment 控制器包内对缺少 `@RequirePermission` 的端点 fail-closed（支付回调路径豁免）；为 Quote/Checkout/Trace/Continuity/CommerceLegacyOrder/Cart 控制器补权限注解；Kong 不再剥离 `X-CE-*` 租户头（由 Runtime JWT claim 绑定校验防伪造），并移除 payment/admin/management 路由上的不可信身份头与内部 token；Istio 增加 `admin-bff → commerce-runtime`、`admin-bff → payment-runtime` 受审依赖与策略。 |
| A-03 数据归属 | 代码/默认配置已闭环；外部联调待补 | payments/refunds 增加 `tenant_id`（V10 迁移回填），新写入绑定租户，查询/退款受当前 scope 限制；PaymentIntent 校验关联支付租户；management 清理缺表仓库及旧 gRPC；admin-bff 关闭默认 DataSeeder、禁用默认 docker.sock/容器操作；支付状态改查 payment runtime。 | Payment 增加租户范围批量查询 `GET /api/v1/payments/batch?orderNos=`，admin-bff 订单列表改为单次批量 enrich；admin-bff 遗留库存/对账/退货本地写默认退役返回 410，不再产生 BFF 侧第二写入源或合成数据；Management EntityScan/Repository 仅保留治理域实体与仓库。 |
| A-04 Outbox/Inbox | 代码/默认配置已闭环；外部联调待补 | Outbox 改用可移植条件更新租约、候选领取、发布确认等待、ACK 后完成/失败释放；事件显式携带 event id/tenant/trace；PaymentEventPublisher 统一走 `OutboxWriter`；Inbox 增加按类型分发、无 handler 明确失败；OutboxRepository 增加租约字段与测试。 | `OutboxRelayPoller` 路由键优先使用 `eventType`；新增 `InboxQueueTopology` 声明持久队列 `commerce.inbox` 并绑定 `domain.events`；`InboxRabbitListener` 解析 AMQP CloudEvent 并分发 `InboxEventHandler`；新增 `PaymentSettlementInboxHandler` 将 `payment.settlement.recorded.v1` 写入交易 trace；compose/Helm 开启 `CE_INBOX_ENABLED=true`，H2 脚本显式关闭；补充 handler 单测与 Inbox 事务去重/回滚/版本测试。 |
| A-05 事务与跨服务调用 | 代码已闭环；外部联调待补 | PaymentIntentService 远程校验/策略查询移出事务；QuoteService 分阶段；ContinuityService 评估/策略查询移出事务；OmsSellableProjectionService 远程查询移出事务；trace 写入在提交后发送并携带 Authorization；TraceContext 支持 W3C traceparent/X-Trace-Id 入站解析、响应输出与出站传播。 | 新增共享 `InternalHttpClient`：连接/请求超时、幂等 GET 单次重试、按 origin 简易熔断与自动 traceparent/X-Trace-Id 传播；替换 RuntimePolicyService、PaymentPolicyService、PaymentIntentService、OmsSellableProjectionService 的手写 HttpClient；补充重试与 trace 头传播测试。 |
| A-06 政策快照治理 | 代码/默认配置已闭环；外部联调待补 | 共享 `PolicyManifestVerifier`/`PolicyCrypto` 支持 Ed25519 与 HMAC 回退；pinned 历史快照不再因 TTL 过期失效（active 仍强制未过期）；默认 TTL 720h；修复离线缓存 active 过期校验。 | `PolicySnapshotVerifier` 完全委托共享 `PolicyManifestVerifier`，移除重复校验实现；compose/Helm/run-local 脚本注入本地开发 Ed25519 密钥对（management 私钥+公钥，runtime 仅公钥，生产外部注入），真实激活链路使用 Ed25519 签名并由公钥验签；新增 Ed25519 激活/公钥验签/篡改拒绝测试；保留 HMAC 回退。 |
| A-07 查询/配额/审计 | 代码已闭环；外部联调待补 | Trace 查询数据库侧按租户/details 过滤；订单列表 ownership 查询 + 数据库分页；新增 `/api/v1/orders/summary` 数据库计数供 admin-bff KPI；admin-bff 支付状态通过 payment runtime 获取；`TenantQuotaFilter` 支持 JDBC 跨副本存储并建表；SIEM 审计队列有界线程池并记录丢弃。 | admin-bff `listOrders` 改为一次 `listPaymentsByOrderNos` 批量查询而非逐行 HTTP；`OrderRepository.findVisible` JPQL 分页查询替换 controller 内存过滤；补充 scoped batch payment 与 visible pagination 测试。 |
| A-08 迁移与 Bean 冲突 | 代码与门禁已闭环；真实 MySQL 升级待补 | payment/management Flyway 统一 `ApplicationMigrationComposer`，删除 payment jar-name 过滤；移除所有 bean-definition override；`RabbitListenerConfig` 显式 opt-in 手动 ack；重写 `RuntimeBeanConflictDetector` 控制器路由冲突检测并在 Runtime 注册；补齐共享平台表/列/quota/shedlock 迁移；新增 `scripts/check_platform_schema_consistency.py` 并接入 harness。 | 复核并保持统一迁移、幂等迁移与 schema 一致性门禁；第二轮新增改动无破坏性 schema 变更，`make harness-check` 持续校验平台 schema 一致性。 |
| A-09 调度/部署/CI | 代码/默认配置已闭环；外部联调待补 | admin-bff 与 payment 引入 ShedLock JDBC provider + 迁移/本地 schema；admin-bff 3 个定时任务与 payment timeout scanner 加锁；payment scanner 仅 `payment-worker` 运行；compose 端口冲突修复；Helm 仅启用 Runtime + admin-bff；CI 原先仍构建旧镜像矩阵（首轮未完全闭环）。 | CI Docker 镜像矩阵收敛为 admin-bff + 4 Runtime；Outbox relay 仅在 worker profile 活动（API 副本不再运行 relay）；compose/Helm 为 worker 显式设置 `CE_OUTBOX_RELAY_ENABLED=true`、API 设置 false；第二轮在本地 H2 栈验证 Ed25519 与默认 enforce 配置可启动。 |
| A-10 契约/错误模型/追踪 | 代码与门禁已闭环；外部联调待补 | 重写活跃 configuration OpenAPI，新增 runtime-s0 契约，修正 admin-bff 路径与 saga-orchestrator YAML；`check_openapi_coverage.py` 检查 47 条活跃 S0 路径并接入 Makefile/CI；共享 Result 信封兼容错误 code/message；Runtime 导入 GlobalExceptionHandler/安全头/CORS/WebCommonConfig；PaymentExceptionHandler 使用共享信封；trace 上下文补齐。 | `runtime-s0.yaml` 补充 `GET /api/v1/orders`、`GET /api/v1/orders/summary`、`GET /api/v1/payments`、`GET /api/v1/payments/batch`；OpenAPI 覆盖门禁更新为 73 条活跃 S0 路径；补充 RuntimePermissionInterceptor 权限表达式/失败关闭测试、InternalHttpClient 测试、PaymentSettlementInboxHandler 测试与 Inbox 事务集成测试。 |

### 7.1 已执行验证

- `./mvnw clean compile -Dmaven.test.skip=true`：PASS。
- 定向 Maven 测试：`common-web`、`common-event`（排除需要 Docker 的 `InboxAtomicityMySqlTest`）、`configuration-service`、`payment-service`（排除 Testcontainers `PaymentIntegrationTest`）、`admin-bff-service`、`cart-service`、`commerce-runtime`、`payment-runtime`、`integration-runtime`、`management-runtime` 均通过；覆盖 Ed25519 公钥验签、Runtime 权限 fail-closed、InternalHttpClient 重试/trace、Inbox 事务去重/回滚与 payment settlement→trace、批量支付租户范围查询与订单可见分页。
- `make harness-check`：PASS（OpenAPI 73 路径覆盖、平台 schema 一致性、迁移/模块边界、secrets 扫描均通过；Trivy/gitleaks 本机未安装按原样跳过）。
- `admin-console` `npm run verify`：PASS（i18n 3,969、hygiene、tsc、Vitest 31、build:prod）。
- 本地 H2 真实栈重建并启动后执行 `admin-console/scripts/run-ui-smoke.mjs`：全部 12 项 UI 流程 PASS（包含 Ed25519 签名政策激活后 runtime 验签、workspace 切换、报价/订单/支付/连续性/trace 流程与集团系统管理页面/依赖 503 状态）。
- 手工安全检查：未认证 trace=401、未认证 payments=401、跨租户 price-book=403、API proxy 写请求=`405 METHOD_NOT_ALLOWED`、admin-bff 订单列表=200、租户范围 payment batch=200、admin-bff 遗留库存/退货本地写=`410 Gone`。
- Playwright 全量：**202 passed**（含新增系统管理服务端筛选/摘要、YAML 提案审批、审批自审拦截、审计筛选详情、角色对比与权限感知 `/sc` 路由用例）。

### 7.2 未改变的外部验收边界

- 真实 MySQL Flyway 最小权限/升级/重启、RabbitMQ Outbox/Inbox 崩溃重放（含 inbox DLQ/重试策略实联）、Elasticsearch 恢复、Redis、Keycloak/Vault/Kong/Istio 部署与 Helm/K8s 实联仍需在目标环境执行。
- 旧 `order-service`/`inventory-service` 等 legacy 单测中依赖真实 Elasticsearch/Docker 或既有测试 fixture 的用例在本机无法全部通过（需目标环境或本地基础设施）；默认部署已不启动旧服务。第二轮改动的 legacy 模块均通过编译，变更发布者相关的新路径已由核心模块测试与 H2 真栈验证覆盖。
- 当前仍未在最终 main SHA 上执行连续三轮 S-AC01～12；本记录只覆盖本地代码、单元/集成测试与 H2 验证，不能替代真实环境验收。

### 7.3 Phase 2-5 Runtime-First Implementation Record (2026-12-21)

- **Phase 2 (query enhancement)**: Payment Runtime adds tenant-scoped status/search filters, `/api/v1/payment-intents/page`, `/api/v1/payment-intents/summary` aggregates, and payment search; admin-bff payment list returns `503` when Payment Runtime is unavailable; PaymentTab uses server filtering/aggregates and displays real refund records.
- **Phase 3 (RMA/refund/reconciliation)**: Commerce Runtime owns RMA lifecycle (`/api/v1/returns`, V38 migration, outbox/trace/idempotency); Payment Runtime owns refund execution (`payment_refunds`, V13 migration, `/api/v1/refunds`, refundable-amount and idempotency checks, UNKNOWN query convergence, partial/full payment status, outbox/trace) and statement-based reconciliation (`/api/v1/reconciliation/statements|records|summary`, MATCHED/DISCREPANCY/UNMATCHED, duplicate conflicts). Admin-bff proxies runtime RMA when `ce.admin.runtime-rma.enabled=true`; legacy local writes remain retired (`410`) by default; frontend RMA/refund runtime actions gated by `VITE_RUNTIME_RMA_WRITES` default off.
- **Phase 4 (campaign/care projection)**: Admin-bff campaign/care-ticket/after-sales reads come from Integration Runtime projections with `503` failure semantics and no synthetic metrics; campaign/care writes gated `410` by default; Integration Runtime synthetic projection seed runs only with `ce.synthetic.enabled=true` and labels source `SYNTHETIC_SEED`.
- **Phase 5 (hardening/verification)**: Compose/Helm/H2 scripts wire new URLs and default-off flags (`CE_RMA_ENABLED`, `CE_PAYMENT_REFUND_ENABLED`, `CE_RECONCILIATION_ENABLED`, `CE_ADMIN_RUNTIME_RMA_ENABLED`, `CE_ADMIN_CARE_TICKET_WRITES_ENABLED`, `CE_ADMIN_CAMPAIGN_WRITES_ENABLED`; frontend `VITE_RUNTIME_RMA_WRITES`, `VITE_CARE_TICKET_WRITES_ENABLED`); OpenAPI coverage gate checks 74 active S0 paths; targeted Maven tests (payment/admin-bff/commerce/integration/payment-runtime), local H2 API smoke (RMA→refund→reconciliation/projection), `run-ui-smoke.mjs`, frontend `npm run verify` and Playwright full run executed locally.
- **Sales reference lookup (D-83)**: Integration Runtime master-data domain reads add server-side `q`/`channel`/`page`/`size` filtering and pagination (bounded preview of 20 per domain in `sales-context`); Commerce Runtime adds tenant/maison-scoped `GET /api/v1/reference/options/{domain}` (`customers|products|stores`); Admin Console replaces native customer/store/product selects with debounced server-backed `SearchableSelect` (paged Load more, loading/empty/error-retry, retained selection, keyboard/ARIA support, source/sync/read-only provenance). Local H2 API smoke validated paging, channel filtering and group-scope `403`; `run-ui-smoke.mjs` passed and OpenAPI coverage is 73 active S0 paths.
- **Order management UX (D-84)**: Sales Workspace adds a direct `New order` action that confirms before clearing the current local transaction flow while preserving customer/store context; `Order Management` replaces the `Orders & Drafts` menu/page naming; the order list adds permission-scoped actionable row selection plus `Batch confirm` / `Batch cancel` with confirmation dialogs, toast feedback and list refresh. `run-ui-smoke.mjs` covers new-order confirmation reset; admin-bff batch order forwarding test and Playwright bulk-action coverage pass.
- **UI cleanup (D-85)**: Removed current-page/shown-record KPI card strips from Product Management, Campaign Management, Store Management, Inventory and Reconciliation Dashboard; kept server-backed Payment/Returns summaries and campaign detail metrics. Added Playwright regression coverage for removed strips.
- **Continuity UX (D-86)**: Sales Workspace removes the always-on step-5 continuity/pending block; exception handling appears only for actual payment exceptions (or local/test simulator), with production failure type derived read-only. Pending confirmation requests move to dedicated `Transaction Management → Pending Requests` (`/commerce?tab=continuity`) with default pending filter, history filters, search/pagination and resolve actions; portal task links there for Maison roles. Playwright (including accessibility) and local H2 smoke pass.
- **Store list UX (D-87)**: Store Management now mirrors Customer Management with read-only source note, server count, search/status filters, `DataTable` columns, integrated pagination, empty/error states and row-detail `Drawer`; Playwright and accessibility route coverage added.
- **Basket flow UX (D-88)**: Sales Workspace separates `1. Create basket` (customer/channel/store) from `2. Add basket lines` (product/qty/VAS); after creation context collapses into a summary with a secondary `New basket` action, keeping `Add to basket` as the distinct primary line action. Playwright and local H2 smoke pass.
- **Policy workspace usability (D-89)**: Policy workspace is split into Simulation / Draft editor / Releases & publishing tabs; editor/simulation unsaved-draft linkage uses inline side-effect-free preview; approval dialog shows active diff, approval progress and supports mandatory-reason rejection; multi-level approval requires two distinct approvers by default; release rows/detail drawer expose scope, validity, reviewers, integrity, lifecycle metadata and draft discard/load/simulate actions. Backend tests, OpenAPI, migration V7, Playwright (184) and local H2 smoke/API smoke pass.
- **External boundaries unchanged**: real MySQL/RabbitMQ/ES/Keycloak/Vault/Kong/Istio/Helm/K8s, SAP/CRM/OMS/PSP sandbox, and formal three-round S-AC01~12 on a fixed main SHA remain target-environment verification.
- **System Administration remediation (D-97~D-98)**: Service registry bounded Consul/cached health/server-side filtering/exact metadata + drift/summary; governed YAML proposals (V8) with SoD approval/publish/backup/restore proposals; Saga runtime/gRPC auth + split permissions + PREPARED-only activation + draft discard/version compare/audit bridge; approval 503 truthfulness + summary/export/self-review UI; audit tenant/workspace scope (V9), action/result filters, server export and internal ingest; compliance/referential server-side search/detail; config scope/link fixes, permission module compare/export, portal lightweight summaries, permission-aware `/sc` redirect and expanded OpenAPI/env wiring; local H2 smoke, `npm run verify`, targeted backend tests, Playwright 202 passed and harness PASS.
- **Operations & Trace remediation (D-91~D-94)**: Trace reference link table (commerce V39), real recent-event waterfall, Payment Runtime reconciliation authority proxy, truthful adapter/topology metadata, role/permission updates, Replay rename + event replay, lab/MTTR flags, deep links and 4 new AV Playwright cases; OpenAPI active S0 paths 74; local H2 API smoke verifies consistent multi-reference trace outcomes and reconciliation flow.
