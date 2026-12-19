# 目标架构补缺口实施与本地验证状态 v1.0

- **日期**：2026-12-19
- **对应规划**：`docs/archi/CE-Target-Architecture-Gap-Closure-Plan_v1.0.md`
- **验证指南**：`docs/archi/LOCAL_DEPLOYMENT_VERIFICATION.md`
- **说明**：本文件记录本轮代码落地的范围、已实际验证的证据和仍需在目标环境补齐的事项。

## 1. 已完成并验证的能力

### 1.1 身份与入口安全（WS-A）

- 新增 `platform/common-security` 共享 `JwtVerifier`：强制验签（JWKS RSA/EC 或本地 profile HS256）、`iss/aud/exp/nbf`、`sub`、`tenant`、MFA(`acr`/`amr`)、吊销回调；拒绝 `alg:none` 与伪造签名。
- `commerce-runtime`：`CommerceIdentityVerifier` 接入 `JwtVerifier`；服务 token 强制 `kind=SERVICE`、`order:write` scope；新增 HS256 本地开发配置项；`ConfiguredCommerceIdentitySource` 支持吊销集合。
- `admin-bff`：`AuthInterceptor` 默认 `jwt` 模式，必须提供经签名验证的 Bearer JWT；`trusted-headers` 模式必须显式开启；开发登录仅 `dev/local/test` profile 可用且签发带 `acr=mfa`、`tenant`、角色声明的 HS256 JWT；`PermissionInterceptor` 对匿名请求默认拒绝。
- 管理端前端：`parseToken` 支持 JWT payload；`api.ts` 仅发送 `Authorization`（移除 `X-User-Id/X-Roles` 伪造头）并从 token 提取 `X-CE-Tenant-Id`。
- 测试：`JwtVerifierTest`、`CommerceIdentityVerifierTest`、`AdminAuthSecurityTest`、`AdminDevTokenIssuerTest` 等通过。

### 1.2 租户/所有权隔离（WS-B）

- 新增 `TransactionScopeContext`；`OwnershipEnforcementFilter` 实现 `off/observe/enforce` 模式、格式校验、ThreadLocal 绑定与 finally 清理，缺失/非法租户在 enforce 下返回 `403 TENANT_SCOPE_REQUIRED/INVALID`。
- 新增 `TenantQuotaFilter`：按租户固定窗口限流（`ce.quota.enabled`，超限 `429 TENANT_QUOTA_EXCEEDED`）。
- `AsyncOwnershipRecorder` 从日志占位改为真实 `ownership_records` 写入（`JdbcTemplate`，更新/插入）；新增各运行时 owner 的 `ownership_records` 迁移。
- `ScopeAwareOutboxCreationFactsProvider` 从可信 `TransactionScopeContext` 和 `TraceContext` 生成 Outbox 事实；缺少租户时 fail-closed；`OutboxEvent.create` 写入稳定 `eventId`，relay 使用该 ID 构造 CloudEvent。
- `InboxProcessor` 强制要求 `tenantid` 扩展。
- commerce runtime 下单在本事务中保存订单、行项、订单 ownership、租户级幂等回执（`scoped_command_receipts` 按 `tenant_id+command_id+command_type` 唯一）和 Outbox 事件；重复 key 同内容返回原单，不同内容返回 `409`，跨租户 key 隔离。
- 测试：`OwnershipEnforcementFilterTest`、`TenantQuotaFilterTest`、`ScopeAwareOutboxCreationFactsProviderTest`、`CommerceOrderAcceptanceServiceTest`、`CommerceRuntimeMigrationTest` 通过。

### 1.3 Payment Runtime 与回调安全（WS-C）

- `payment-runtime` 独立可启动配置（api/worker profile、角色守卫、H2/MySQL 数据源、运行时自有迁移、Ownership/TenantQuota 过滤器、Outbox 事实提供者）。
- 新增 `PaymentCallbackVerifier`（HMAC-SHA256，canonical signing string `provider\ntimestamp\nnonce\npayload`，时间窗、nonce 防重放、fail-closed）、`PaymentCallbackBindingPolicy`（金额/币种/商户/租户绑定）、`PaymentCallbackReceiptService` 与 `payment_callback_receipts` 唯一去重表。
- 移除 `PaymentService.fallbackParse` 假成功路径；回调终态保护（迟到/重复回调不改写 SUCCESS）、乱序/未知处理、`markPaid` 需要内部 token；mock 渠道需显式 `ce.payment.mock.enabled=true`。
- 微信/支付宝/银联回调路径强制验签；支付宝适配器实现真实 `SHA256withRSA` 签名，缺少密钥时报错；新增 `PaymentExceptionHandler` 将 `DcException` 映射为 400/401/403/404/409/422。
- 迁移：`payment/V2__outbox.sql`、`V6__payment_callback_security.sql`、`V7__payment_runtime_domain_tables.sql`。
- 测试：`PaymentCallbackVerifierTest`、`PaymentCallbackBindingPolicyTest`、`PaymentServiceTest`、`PaymentRuntimeStartupTest` 通过。

### 1.4 Integration Runtime 与回调框架（WS-D）

- `integration-runtime` 独立配置与角色守卫，聚合 adapter-framework + 4 个 OMS 适配器（排除重复 `HealthController`/`AdapterConfig`/`AdapterFrameworkApplication`），`IntegrationAdapterRegistrar` 统一注册 OMS 适配器；自有迁移 `integration/V1..V3`。
- `CallbackHandler` 支持租户必填重载、IP 白名单、验签钩子、租户作用域审计/去重（SHA-256 payload hash + 唯一回调表）、Outbox 事实（tenant/source/eventId/destination/trace）；新增 `CallbackSignatureVerifier`（HMAC-SHA256、时间窗、常量时间比较、fail-closed）。
- `TraceWebFilter` 绑定/清理 `TransactionScopeContext` 与 `TraceContext`，enforce 模式拒绝畸形租户。
- `BaisonOmsCallbackController` 接入 `BaisonCallbackHandler`：验签失败 403、缺租户 400、合法签名受理、重复回调幂等忽略；新增 `CALLBACK_ACL.md` 记录事件/队列 ACL 契约。
- 迁移：`adapters/adapter-framework/src/main/resources/db/adapter-migration/V1,V4`、`integration/V3__integration_runtime_schema.sql`。
- 测试：`CallbackSignatureVerifierTest`、`CallbackHandlerTest`、`IntegrationRuntimeStartupTest`、`AdapterFrameworkApplicationTests` 通过。

### 1.5 Management 政策治理（WS-E）

- 新增 `PolicyRelease` / `PolicyReleaseAudit` 实体、仓库、迁移（`management/V2__policy_releases.sql`、`configuration-service/V5__policy_releases.sql`）。
- `PolicyReleaseService` 实现 Draft → Validate → Approve（SoD，禁止自批）→ Prepare → Activate 生命周期；内容 canonical SHA-256 哈希绑定、Prepare/Activate 复核哈希、单作用域仅一个 ACTIVE、HMAC-SHA256 不可变 manifest 签名、到期时间、Revoke、Rollback 生成新 DRAFT 版本并保留 parent 关系。
- `PolicySnapshotVerifier` 校验签名、哈希、作用域、过期、吊销；缺失签名密钥 fail-closed。
- `PolicyReleaseController` 提供 draft/validate/approve/prepare/activate/revoke/rollback/list/active/get/audit/verify 端点。
- `management-runtime` 接入 `com.deepcommerce.configuration` 组件扫描（排除 `UconfigurationApplication`），新增 `management-runtime.yml` 与测试入口配置；接入 `OwnershipEnforcementFilter`/`TenantQuotaFilter`。
- 测试：`PolicyReleaseServiceTest`、`PolicySnapshotVerifierTest`、`ManagementRuntimeStartupTest`、`UconfigurationApplicationTests` 通过。

### 1.6 部署、安全与验证配套（WS-F/G/H）

- **Maven 依赖修复**：为被 runtime 聚合的 service/adapter 模块的 `spring-boot-maven-plugin` 增加 `<classifier>exec</classifier>`，避免 fat jar 作为编译/运行依赖导致类不可见；修复根 reactor 干净构建。
- **运行时迁移整理**：`ApplicationMigrationComposer` 改为仅加载 `classpath:db/ce-application/<owner>`，避免 runtime classpath 中 legacy service 的 `db/migration` 版本冲突；commerce/payment/integration/management 各有自有完整迁移与 H2 MySQL-mode 验证；修复现有 V28/V29 不兼容 MySQL/H2 的 `ADD COLUMN ... AFTER / IF NOT EXISTS` 写法。
- **四个 runtime 可打包运行**：新增/补全 runtime YAML、角色守卫、H2 驱动 runtime 依赖；修复 payment runtime gRPC 自动配置 `SocketUtils` 兼容错误；Rabbit topology 初始化支持 `ce.rabbit.topology.enabled` 本地关闭。
- **Istio**：修复 `00-default-deny.yaml` 为正确的 namespace 级 ALLOW 默认拒绝语义，所有 authz policy 移到 `commerce-engine` 命名空间并匹配实际 workload labels/principals；更新生成器。
- **Helm**：移除 PostgreSQL 依赖，改为 MySQL 配置块；新增 8 个 runtime API/Worker 部署值；新增 `NetworkPolicy` 模板默认拒绝 ingress/egress 并放行同命名空间/ingressgateway/DNS；公共 VirtualService 默认不暴露 `/api/admin/`（`istio.adminPublicEnabled=false`）。
- **Compose / 本地安全**：基础设施端口绑定 `127.0.0.1`；硬编码凭据改为 local-only env 默认值；新增 4 个 runtime worker 服务；runtime 增加 tenant 配额、HMAC/JWT、callback、policy 签名、adapter 配置密钥等 env；新增 `deploy/.env.example`；init SQL 创建 4 个 runtime 数据库。
- **工具/文档**：新增 `scripts/mint-dev-jwt.py`、`scripts/run-local-h2-verify.sh`、`docs/archi/LOCAL_DEPLOYMENT_VERIFICATION.md`；更新 `docs/development/DECISIONS.md` 增加 D-07～D-11。

### 1.7 外部系统对接准备（本地可验证部分已实现）

- **Vault**：`PiiVaultService` 改为真实 Vault KV v2 HTTP 客户端（POST/GET/DELETE + X-Vault-Token，启用时 fail-closed），保留本地 disabled 内存 fallback；新增 `PiiVaultServiceTest` 用本地 HTTP mock Vault 验证。新增 `scripts/mock-vault-kv.py` 与 Vault policy PII 权限。
- **SIEM 审计转发**：新增 `SiemAuditForwarder`（结构化 `SIEM_AUDIT` 日志 + 可选 HTTP webhook、Bearer token、HMAC 签名），已接入 `OwnershipEnforcementFilter`、`TenantQuotaFilter`、admin-bff `AuditAspect`；新增 `SiemAuditForwarderTest` 与 `scripts/mock-siem-collector.py`。
- **网关与防伪造 Header**：新增 `deploy/kong/kong.yml`（路由/移除伪造头/限流），新增 `GatewayHeaderSigner`；`admin-bff` header 模式必须校验 `X-Gateway-Timestamp` + `X-Gateway-Signature` HMAC，缺失/伪造/过期拒绝；新增本地签名脚本 `scripts/sign-gateway-headers.py` 与单测。
- **PSP 真实验签格式**：新增 `PspRsaSignatureVerifier`，支持 WeChat Pay v3 `SHA256withRSA` 平台公钥验签与 Alipay RSA2 表单 canonical 验签，HMAC 仍用于本地/Postman 模拟；新增 `PspRsaSignatureVerifierTest`（本地生成 RSA 密钥对验证，无需真实 PSP）。
- **Keycloak/JWKS**：新增 `JwtVerifierTest.verifiesRs256TokenAgainstJwksEndpoint`，本地 HTTP JWKS 服务 + RS256 token 验证完整 JWKS 路径。
- **RabbitMQ ACL/配额**：`deploy/rabbitmq/definitions.json` 增加 4 个 runtime 专用账号、受限资源权限与 `topic_permissions` 路由键 ACL；Compose runtime 使用对应账号 env；`TenantQuotaFilter` 提供本地可测的租户限流。
- **Postman/本地模拟**：新增 28 个请求的 `docs/archi/postman/CE-Local-Verification.postman_collection.json`（自动生成 JWT/HMAC/网关签名），以及 `docs/archi/EXTERNAL_INTEGRATION_LOCAL_GUIDE.md`。

## 2. 实际验证结果

在基线 `76ca01e3` + 本轮改动的工作区执行：

1. `./mvnw clean install -Dmaven.test.skip=true -Djacoco.skip=true`：**通过**。
2. 目标模块测试（排除需 Docker/Testcontainers 的 `InboxAtomicityMySqlTest`、`PaymentIntegrationTest`）：**通过，0 失败**；覆盖平台身份/租户/配额/Outbox、commerce/payment/integration/management runtime 启动与迁移、adapter-framework 回调、payment callback、configuration policy、admin-bff 安全。
3. `make harness-check`：**通过**（Trivy/gitleaks 未安装，按脚本跳过）。
4. `cd admin-console && npx tsc --noEmit`：**通过**。
5. 本地 JAR/H2 启动与 HTTP 实测：
   - **Commerce Runtime**：`Started CommerceRuntimeApplication`；`POST /api/v1/orders` 合法服务 JWT + `X-CE-Tenant-Id: maison-a` + `Idempotency-Key` → `201` 返回 orderId/orderNo/DRAFT/金额；同 key 重放返回同一订单；缺租户 `403 TENANT_SCOPE_REQUIRED`；租户与 token 不一致 `403 TENANT_MISMATCH`；非法 token `401`。
   - **Payment Runtime**：`Started PaymentRuntimeApplication`；创建支付 `200`（`status=CREATED`）；缺租户 `403`；回调缺签名头 `400`；错误签名 `403 Invalid callback signature`；无内部 token 调用 `POST /pay` → `403`。
   - **Integration Runtime**：`Started IntegrationRuntimeApplication`；Baison 回调非法签名 `403 REJECTED`；缺租户 `400`；合法 HMAC 签名 `200 success`；同 payload/timestamp 重放幂等忽略。
   - **Management Runtime**：`Started ManagementRuntimeApplication`；政策 draft/validate → 自批 `403 Separation of duties` → 独立审批 → prepare → activate → active/verify 返回 `valid:true, signatureValid:true, hashValid:true` → rollback 生成新 DRAFT 版本；缺租户 `403`。
   - **Admin BFF**：`Started AdminBffApplication`；health 无租户 `200`；dev login 返回签名 JWT（含 `acr=mfa, tenant=maison-a`）；受保护接口无 token/篡改 token `401`；enforce 下无租户 `403`；带租户 + 有效 token 通过鉴权（下游 legacy 服务未运行返回 5xx，属预期）。
   - 以上进程在验证后已停止（脚本 `scripts/run-local-h2-verify.sh start|status|stop` 可复跑）。

## 3. 仍需目标环境/后续工作补齐的事项（如实记录）

以下属于本轮已完成对接代码/本地 mock 验证，但仍需在真实目标环境切换和验收的外部系统事项（不应宣称已通过生产验收）：

1. **入口 WAF/Kong/云网关**：已完成 `deploy/kong/kong.yml`、应用侧网关签名 Header 校验、Postman/curl 本地验证；上线前需在目标中国区 VPC 部署真实 Kong/WAF/Ingress、TLS 证书、真实身份注入插件并完成网络/性能验收。
2. **Vault**：`PiiVaultService` 真实 KV v2 HTTP 客户端、mock HTTP 测试与 policy 已就绪；上线前需配置真实 `VAULT_ADDR`/AppRole token、启用 `CE_VAULT_ENABLED=true`，并把商户/适配器密钥接入 Vault/Transit。
3. **legacy 独立服务双轨收敛**：30+ 旧服务仍与 runtime 并存，其旧 Controller/查询/缓存/ES/导出尚未全部套用租户强制过滤；按 D-04 兼容窗口需要继续切换流量并关闭旧入口。
4. **RabbitMQ ACL 与配额**：definitions 已增加 runtime 专用账号/topic ACL、Compose 使用对应账号；上线前需将 definitions/密码通过 Secret 导入目标 RabbitMQ，配置每租户队列/重试配额与告警，并在真实 broker 上验证权限。
5. **SIEM 转发**：`SiemAuditForwarder` 与本地 mock collector 已验证 HTTP webhook、token、HMAC 签名；上线前需填写真实集团 SIEM 地址、mTLS/token 与告警规则。
6. **完整 Helm/Docker 实机验证**：本机无 `helm`/Docker Compose 网络（Podman 无 compose 且拉取 Docker Hub 超时），Helm 模板未 `helm template` 渲染，Compose 未整套拉起；已做 YAML 解析、harness、H2 JAR 实跑和迁移测试，待用户在具备 Docker/MySQL/Keycloak/RabbitMQ 的环境执行指南验证。
7. **真实 Keycloak/OIDC 与 PSP 沙箱**：JWKS/RS256 路径已有本地 HTTP JWKS 单测，WeChat v3/Alipay RSA2 验签代码已有本地 RSA 密钥对测试；上线前需切真实 Keycloak/Okta/IdP 配置与测试隔离，注入真实 PSP 公钥/证书、商户号、回调白名单并完成 S-AC09/S-AC10 实联。
8. **独立扩缩容与灰度发布**：Helm 已补 runtime API/Worker 值与 NetworkPolicy，但 HPA 自定义指标（队列深度/最老任务年龄/回调量/连接器延迟）与 KEDA、Canary 排空演练仍需在目标集群配置和压测验证。
