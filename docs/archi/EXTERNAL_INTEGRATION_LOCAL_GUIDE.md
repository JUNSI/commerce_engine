# 外部系统对接本地验证与上线前接入说明 v1.0

- **日期**：2026-12-19
- **配套文档**：`docs/archi/LOCAL_DEPLOYMENT_VERIFICATION.md`、`docs/archi/GAP_CLOSURE_IMPLEMENTATION_STATUS_v1.0.md`
- **Postman Collection**：`docs/archi/postman/CE-Local-Verification.postman_collection.json`
- **原则**：能通过本地 mock/HTTP 接口用 Postman 验证的先在本地跑通；必须依赖真实凭证/专线的外部系统，先把对接代码、配置项和本地模拟测试写好，上线测试前替换真实地址/证书进行联调。

---

## 1. Postman 本地验证

1. 启动本地栈（任选其一）：
   - 零基础设施 H2：`scripts/run-local-h2-verify.sh start`（或按 `LOCAL_DEPLOYMENT_VERIFICATION.md` 使用 MySQL/Compose）。
   - 注意默认 admin-bff 端口 8104，如被占用可设置 `CE_ADMIN_PORT=8105` 并修改 Collection 变量 `base_admin`。
2. 导入 `docs/archi/postman/CE-Local-Verification.postman_collection.json`。
3. Collection 变量默认值已对齐本地开发密钥（`tenant_id=maison-a`、`auth_secret=local-dev-hmac-secret-change-me-32bytes`、callback secrets 等）。
4. Collection 级 Pre-request Script 会：
   - 使用 Postman 内置 `CryptoJS` 生成 HS256 `admin_token` / `service_token`；
   - 按当前 method/path/timestamp 计算私有网关 Header 签名 `gateway_ts`/`gateway_sig`；
   - 计算 Baison 回调签名 `integration_ts`/`integration_sig`；
   - 计算 Payment 本地 HMAC 回调签名 `payment_ts`/`payment_nonce`/`payment_sig`。
   若当前 Postman 版本无法加载 CryptoJS（脚本会在 console 提示），手动把 `admin_token`/`service_token` 替换为 `scripts/mint-dev-jwt.py` 生成的 token，并手动提供回调签名。
5. 目录结构：
   - `00 Health & Admin Auth`：健康检查、dev 登录、无 token 401、带 token 鉴权。
   - `01 Commerce Runtime`：下单 201、幂等重放、缺租户 403、租户不匹配 403、非法 token 401。
   - `02 Payment Runtime & Callbacks`：创建支付、缺租户 403、回调缺头 400、错误签名 403、合法本地 HMAC 回调、无内部 token 调 `/pay` 403。
   - `03 Integration Runtime & Callbacks`：Baison 非法签名 403、合法签名 200、重放幂等 200。
   - `04 Management Policy Governance`：draft → validate → 自批 403 → 独立审批 → prepare → activate → active/verify → rollback 新 draft。
   - `05 Private Gateway Signed Headers`：使用 `CE_ADMIN_AUTH_MODE=headers` + `CE_GATEWAY_HMAC_SECRET` 的网关签名 Header 请求。

---

## 2. Vault（PII KV v2）真实 HTTP 对接

代码已从内存模拟改为 Vault KV v2 HTTP API：`services/customer-service/.../vault/PiiVaultService.java`
- 配置项：
  - `ce.vault.enabled` / `CE_VAULT_ENABLED`（默认 false：仅本地/测试内存 fallback）
  - `ce.vault.addr` / `VAULT_ADDR`（默认 `http://127.0.0.1:8200`）
  - `ce.vault.token` / `VAULT_TOKEN`
  - `ce.vault.kv-prefix`（默认 `secret/data/commerce/pii`）
- 生产行为：`enabled=true` 且必须配置 token，调用：
  - `POST /v1/secret/data/commerce/pii/{id}` body `{"data":{"value":"..."}}`
  - `GET /v1/secret/data/commerce/pii/{id}`
  - `DELETE /v1/secret/data/commerce/pii/{id}`
  失败时 fail-closed（抛异常，不静默落本地 Map）。
- 本地 Postman/HTTP 验证（无需真实 Vault）：
  ```bash
  python3 scripts/mock-vault-kv.py --port 18200 --token local-vault-token
  # 直接用 Postman/curl 检查契约：
  curl -X POST http://127.0.0.1:18200/v1/secret/data/commerce/pii/pii-1 \
    -H 'X-Vault-Token: local-vault-token' -H 'Content-Type: application/json' \
    -d '{"data":{"value":"encrypted-value"}}'
  curl http://127.0.0.1:18200/v1/secret/data/commerce/pii/pii-1 \
    -H 'X-Vault-Token: local-vault-token'
  ```
  单元测试 `PiiVaultServiceTest` 使用同一 HTTP 契约的本地 `HttpServer` 验证 store/retrieve/delete、缺 token fail-closed。
- 上线前替换：设置真实 `VAULT_ADDR` + Vault AppRole/K8s token（禁止 dev root token），应用 `deploy/vault/vault-policy.hcl`（已增加 `secret/data/commerce/pii/*` 权限）。

---

## 3. SIEM 按租户审计转发

新增 `platform/common-web/.../audit/SiemAuditForwarder.java`：
- 所有事件以 JSON 行写入专用 logger `SIEM_AUDIT`；配置 `ce.audit.siem-url`（`CE_AUDIT_SIEM_URL`）后异步 HTTP POST 到集团 SIEM/采集器，可选 `Authorization: Bearer`（`CE_AUDIT_SIEM_TOKEN`）与 `X-CE-Audit-Signature: hex(HMAC_SHA256(CE_AUDIT_SIEM_SECRET, body))`。
- 已接入：
  - `OwnershipEnforcementFilter`：HTTP allow/deny（含缺租户/非法租户拒绝）；
  - `TenantQuotaFilter`：租户限流拒绝；
  - `admin-bff AuditAspect`：后台写操作（含 tenant、actor、动作、结果）。
- 本地验证：
  ```bash
  python3 scripts/mock-siem-collector.py --port 18300 --out /tmp/ce-siem-audit.jsonl --token local-siem-token
  # 启动 runtime/admin 时设置：
  # CE_AUDIT_SIEM_URL=http://127.0.0.1:18300/audit
  # CE_AUDIT_SIEM_TOKEN=local-siem-token
  # CE_AUDIT_SIEM_SECRET=local-siem-secret
  # 触发一次缺租户请求（403）后检查 /tmp/ce-siem-audit.jsonl
  ```
  单元测试 `SiemAuditForwarderTest` 验证 POST、Bearer、HMAC 签名与租户字段。
- 上线前替换：`CE_AUDIT_SIEM_URL` 指向集团 SIEM 网关/采集端点，配置 mTLS/正式 token 和保留策略；确认出站网络放通。

---

## 4. 入口网关（Kong / 私有网关）+ 防伪造 Header

- 网关声明式配置：`deploy/kong/kong.yml`
  - 路由到 commerce/payment/integration/admin/management；
  - 使用 `request-transformer` 删除客户端伪造的 `X-User-Id/X-Roles/X-CE-Tenant-Id/X-Gateway-*` 等 Header；
  - IP/服务级限流；admin 路由需绑定私有监听/内网集群，公网不可达。
- 应用侧新增网关 Header 签名校验：`GatewayHeaderSigner` + `AuthInterceptor` header 模式：
  - 需要 `ce.admin.auth.mode=headers`、`ce.admin.auth.trusted-headers=true`、`ce.admin.auth.gateway-secret`（`CE_GATEWAY_HMAC_SECRET`）；
  - 必须带 `X-Gateway-Timestamp`（默认 ±300s）与 `X-Gateway-Signature: sha256=hex(HMAC_SHA256(secret, canonical))`；
  - 规范字符串：`userId\nusername\nroles\ntenant\nmaison\nstoreScope\nchannelScope\nbrandScope\nmethod\npath\ntimestamp`（缺失值为空）。
  - 无签名/错误签名/过期/篡改角色或租户一律 401。
- 本地验证：
  - 以 `CE_ADMIN_AUTH_MODE=headers CE_ADMIN_TRUSTED_HEADERS=true CE_GATEWAY_HMAC_SECRET=...` 启动 admin-bff；
  - `python3 scripts/sign-gateway-headers.py --secret "$CE_GATEWAY_HMAC_SECRET" --path /admin/api/v1/orders` 生成头，或用 Postman 目录 05；
  - 单元测试 `AdminAuthSecurityTest.headerModeRequiresValidGatewaySignature` 已覆盖。
- 上线前：在目标中国区 VPC 部署 Kong/云 WAF 或确认 Istio ext_authz 方案，配置 TLS 证书与真实身份注入插件；当前仓库提供配置模板与本地签名验证，未连接真实云网关。

---

## 5. PSP 真实签名格式对接（WeChat Pay v3 / Alipay RSA2）

`PaymentCallbackVerifier` 已支持：
- **本地/Postman 模拟**：HMAC-SHA256 契约（`provider\ntimestamp\nnonce\npayload`），配置 `CE_PAYMENT_*_CALLBACK_SECRET`。
- **WeChat Pay v3 真实验签**：配置 `CE_PAYMENT_WECHAT_PLATFORM_PUBLIC_KEY`（PEM 或 Base64 X.509 公钥/证书路径），校验 `Wechatpay-Timestamp/Nonce/Signature`，消息为 `timestamp + "\n" + nonce + "\n" + body + "\n"`，算法 `SHA256withRSA`。
- **Alipay RSA2**：配置 `CE_PAYMENT_ALIPAY_PUBLIC_KEY`，支持表单 `out_trade_no=...&sign=...&sign_type=RSA2` 的 canonical 排序验签（排除 `sign`/`sign_type`/空值），算法 `SHA256withRSA`。
- 代码：`services/payment-service/.../callback/PspRsaSignatureVerifier.java`、`PaymentCallbackVerifier.java`；测试：`PspRsaSignatureVerifierTest`（本地生成 RSA 密钥对验证，无需真实 PSP）。
- 上线前：填入真实 PSP 平台公钥/证书（建议放 Vault/K8s Secret，以环境变量注入），接入供应商测试沙箱、商户号与回调白名单，按 S-AC09 验证成功/拒绝/未知/重复/非法回调。

---

## 6. Keycloak / OIDC JWKS 本地验证

- `JwtVerifier` 已支持真实 JWKS URL（RSA/EC JWK，`kid` 匹配，缓存与过期校验），新增 `JwtVerifierTest.verifiesRs256TokenAgainstJwksEndpoint` 使用本地 HTTP JWKS 端点 + RS256 token 验证完整 JWKS 路径，无需真实 Keycloak。
- 切换真实 IdP 只需配置：
  - `KEYCLOAK_JWKS_URL`（真实 Keycloak `.../protocol/openid-connect/certs`）
  - `KEYCLOAK_ISSUER`（真实 realm issuer）
  - `CE_IDENTITY_AUDIENCE` / `CE_ADMIN_AUDIENCE`
  - 并不再使用本地 HS256 dev token/登录。
- 本地可用 `scripts/mint-dev-jwt.py` 生成 HS256 token，或用 Keycloak 容器（Compose 提供）导入 realm 后签发 RS256 token。

---

## 7. RabbitMQ ACL / 配额

- `deploy/rabbitmq/definitions.json` 新增 4 个 runtime 账号（`commerce-runtime`、`payment-runtime`、`integration-runtime`、`management-runtime`），权限从 `.*` 收敛到：
  - 仅可配置/读写 `domain.events*`、`retry.*`、`dlx.*`、`saga.*`、`*.inbox` 等命名空间；
  - 通过 `topic_permissions` 限制各 runtime 在 `domain.events` / `domain.events.dlx` 上的路由键读写前缀（order/payment/integration/settlement/policy 等）。
- `deploy/docker-compose.apps.yml` 的 runtime API/Worker 改用对应 runtime 账号环境变量（默认本地密码见 `deploy/.env.example`）；`.env.example` 已列出。
- 本地验证：
  - 全新 Compose MySQL/RabbitMQ 卷会导入 definitions；已有 RabbitMQ 可执行 `rabbitmqctl import_definitions deploy/rabbitmq/definitions.json`（按本地环境调整密码）。
  - 应用层每租户配额由 `TenantQuotaFilter` 强制（`CE_TENANT_QUOTA_ENABLED=true`），可用 Postman 连发触发 429。
- 上线前：在目标集群按实际服务身份配置最小权限账号/证书、每租户队列/重试配额与告警，并确认 RabbitMQ definitions 与 Secret 管理不存明文密码。

---

## 8. 真实外部系统联调切换清单

| 外部系统 | 当前本地状态 | 上线前切换动作 |
|---|---|---|
| Vault | HTTP KV v2 客户端 + 本地 mock 验证通过 | 配真实 `VAULT_ADDR`/AppRole token，启用 `CE_VAULT_ENABLED=true`，应用 vault policy |
| SIEM | HTTP webhook 转发 + 本地 mock 验证通过 | 配集团 SIEM/采集地址、mTLS/token/签名、保留与告警 |
| Kong/WAF | `deploy/kong/kong.yml` 模板 + 应用侧网关签名校验 | 部署真实 Kong/WAF/Ingress，TLS 证书，身份注入插件 |
| PSP | 本地 HMAC + WeChat v3/Alipay RSA2 真实验签代码 | 注入真实平台公钥/证书、商户号、白名单，沙箱联调 |
| Keycloak/IdP | JWKS 验签代码 + 本地 JWKS 单测 | 切真实 `KEYCLOAK_*`/Okta/MYACCESS 配置，关闭 HS256 dev token |
| RabbitMQ ACL | definitions 账号/topic 权限 + 应用配额 | 导入目标 broker definitions，Vault/K8s Secret 管理密码 |

## 9. Platform Optimization Wiring (Workspace / Quote / Payment Intent / Trace)

For the full optimized local stack (`scripts/run-local-h2-verify.sh`):

- `CE_AUTH_HMAC_SECRET` must be shared by admin-bff, management-runtime,
  commerce-runtime (`CE_IDENTITY_HMAC_SECRET`) and payment-runtime so workspace session
  tokens (HS256 local/dev exchange) pass JWT verification. Production replaces local
  HS256 exchange with Keycloak token exchange while keeping the same workspace API.
- `CE_MANAGEMENT_URL` on commerce-runtime enables quote policy snapshot lookup
  (`/api/v1/policy-releases/active`).
- `CE_COMMERCE_URL` on payment-runtime enables quote verification before payment intent
  creation and trace event forwarding (`/api/v1/traces/events`).
- `CE_SYNTHETIC_ENABLED=true` seeds synthetic workspaces/capabilities/config/policy
  releases/price book/connectors (non-production only; `scripts/synthetic-seed.py`
  verifies idempotency and refuses production).
- `CE_PAYMENT_SIMULATOR_ALLOWED=true` and `CE_INTEGRATION_SIMULATOR_ALLOWED=true` enable
  the controlled local PSP simulator and OMS availability typed-failure simulation.
  Both default false and must remain false in production; real PSP/OMS cutover uses the
  signed callback/real adapter paths documented above.
- Refund workflow remains intentionally disabled (M-phase P0-23); payment intent
  responses include `refund.allowed=false` with the deferral reason.
