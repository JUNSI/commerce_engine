# CE 目标架构补缺口规划 v1.0

- **文档版本**：v1.0
- **日期**：2026-12-19
- **分析基线**：`frontend/fe01b-approval-chain`，HEAD `76ca01e3`
- **架构基准**：`docs/archi/微信图片_20261218174403_4_90.png`（Security Architecture，第 11 页）、`docs/archi/微信图片_20261218174404_5_91.png`（Five Deployment Units，第 10 页）、`docs/archi/CE-Target-Architecture.pdf`
- **计划依据**：`docs/development/version-s/CORE.md`、`PLATFORM.md`、`GOVERNANCE.md`、`FRONTEND.md` 中的 P0 / VS / S-AC 编号与角色分工
- **说明**：本文件是新增规划文档，不修改任何既有计划文件。落地时以 Version S 的 P0 / S-AC 为统一验收台账，本规划作为“目标架构对齐与缺口关闭”的补充执行清单。

---

## 1. 目标与范围

### 1.1 目标

把当前仓库补齐到两张目标架构图描述的**可上线形态**：

1. **部署架构（第 10 页）**
   - 五个部署单元：Commerce API、Commerce Worker、Payment Runtime、Integration Runtime、Management & Configuration。
   - API 与 Worker 共享领域模型和发布版本；Payment、Integration、Management 各自拥有独立运行时、数据和发布节奏。
   - 每个单元按自身瓶颈扩缩容：请求率/响应时间、队列深度/最老任务年龄、支付尝试/回调量、连接器延迟/队列深度。
   - Management 只下发经过审批的版本化政策；各运行时持有签名本地副本，管理面不可用时仍可按有效版本交易，并执行过期/吊销检查。
   - 核心链路：Order Outbox → durable task queue；Commerce ↔ Payment；Commerce ↔ Integration；Payment ↔ Integration（结算事件）。

2. **安全架构（第 11 页）**
   - 四类入口分别认证与限流：Client channels（WAF + Kong：TLS/令牌/限流）、PSP callbacks（验签）、Enterprise systems（服务身份 + topic ACL）、Authorised staff（SSO + MFA + 角色分配）。
   - 三区隔离：Access zone → Private services → Restricted data zone。
   - 服务层校验 `actor / tenant / object / action`；Payment 匹配商户到原始 attempt；Integration 在重放时校验事件来源与租户；Management 分离管理权限与业务数据授权。
   - 数据区统一 Tenant access policy，**默认拒绝**；按 Maison/Tenant 隔离订单与支付记录、缓存/索引/文件、队列/重试/配额。
   - 四类横向控制：网络隔离、数据保护（传输/静态加密 + Vault）、安全监控（按租户记录授权/拒绝/导出到集团 SIEM）、事件隔离与租户限流/挂起。

### 1.2 范围

- **包含**：S0 阶段必须闭合的安全、隔离、运行时装配、治理发布、支付/集成回调、部署与可观测性缺口；直接服务 P0-03/05/06/07/08/09/10/14/15/16/17/19/20/21/22/24/25/31/32 与 S-AC01～12。
- **不包含**：完整 OMS/SAP 实现、M 阶段功能（退款额度全局审批、共享风险额度、完整自动核销等）、真实生产变更/云资源采购、客户真实数据或生产凭据、非核心 Developer Portal/高级政策编辑器等延后项。

### 1.3 状态定义

| 状态 | 含义 |
|---|---|
| ❌ 缺失/高风险 | 当前实现与目标不符或存在可被利用的安全缺口 |
| ⚠️ 骨架/部分 | 已有模型、接口或测试基础，但未接线、未强制或只在非生产路径可用 |
| ✅ 已具备 | 已存在可复用实现，但仍需纳入回归与验收证据 |
| 🔒 阻断项 | 未关闭前不得将对应入口暴露到生产或对外部系统开放 |

---

## 2. 工作准则与门禁

遵循 `AGENTS.md` 与 Version S 计划：

1. **不修改既有计划文件**；本规划及后续变更以新版本文件记录。
2. **重大改动前打标签**：`git tag v20261219-pre-gap-closure`（或等价日期标签）。
3. **编译门禁**：`./mvnw clean compile -Dmaven.test.skip=true` 必须通过。
4. **Harness 门禁**：`make harness-check` 必须通过。
5. **风险功能用开关隔离**：`@ConditionalOnProperty` 默认 `false`；采用 D-05 的渐进启用（记录 → 告警 → 拦截），但安全红线在启用前不得对外放量。
6. **迁移幂等且只增不改**：新增迁移使用 `IF NOT EXISTS` / 可重复执行；已应用版本禁止改写；MySQL 实库验证空库与升级两条路径。
7. **保留既有测试**：不删除既有断言；每个缺口至少补一个正例和一个负例（越权、伪造、陈旧版本、重复、乱序）。
8. **决策记录**：新增架构决策写入 `docs/development/DECISIONS.md`（D-xx 格式）。
9. **回滚可控**：每个变更可通过功能开关、镜像回滚或新增发布版本恢复；不引入不可逆数据破坏。
10. **真实设施与真实运行时举证**：单测通过不等于完成；使用真实 MySQL / RabbitMQ / Elasticsearch 与真实 runtime 启动验证，不依赖测试夹具或手工改库。

---

## 3. 缺口清单（Gap Register）

优先级说明：**P0** = 不完成不得放量或阻塞安全上线；**P1** = 目标架构必须闭合但可在核心安全闭环后并行；**P2** = 运营完善与硬化。

角色缩写：**P** = Platform，**G** = Governance，**F** = Frontend，**C** = Core / Tech Lead，**O** = 运维 / 安全。

### 3.1 WS-A 身份与入口安全

| ID | 缺口（现状证据） | 关闭后必须满足 | 优先级 | 依赖 | 主责 |
|---|---|---|---|---|---|
| G-A1 | `CommerceIdentityVerifier.authenticate()` 只解析 `SignedJWT` 读 claims，不验签、不校验 `exp/nbf/iss/aud`；`ConfiguredCommerceIdentitySource.resolveTenant` 只按 issuer 前缀截取 | 使用可信 JWKS 验签并校验 issuer/audience/exp/nbf/typ/jti；tenant 从受信 IdP 映射取得；伪造签名、过期、错误受众、缺失身份全部 401 | P0 | 无 | G |
| G-A2 | `admin-bff` 的 `AuthInterceptor` 直接信任 `X-User-Id/X-Roles/...` 头；`AuthController` 为开发登录，签发 `alg:none` 未签名 JWT；端口 `8104/8113` 可直接访问 | 生产禁用 dev 登录；禁止客户端伪造身份头；身份信息只能来自受信网关或已验签 token；未认证请求默认拒绝 | P0 | G-A1 | G + O |
| G-A3 | `ServiceScopeGrants` 有角色定义但未被强制；`authenticateService` 只检查 `kind == SERVICE`；`CheckoutOrderEndpoint` 为占位实现 | SERVICE token 必须校验用途/audience/scope；`actor/tenant/object/action` 校验生效；服务只能访问被授权能力 | P0 | G-A1 | G + P |
| G-A4 | `auth-forwarder-service` 的 `TokenValidator` 已有 JWKS 验签、issuer、过期、MFA(acr)、黑名单，但未被 admin-bff/management 或 runtime 使用 | 员工入口走 Keycloak/IdP SSO + MFA；管理端只接受已验证会话；角色映射到 11 个 canonical Role 与 ABAC scope | P0 | G-A1, G-A2 | G |
| G-A5 | `PermissionInterceptor` 只拦截标注 `@RequirePermission` 的入口；无 `X-User-Id` 时 `AuthInterceptor` 返回 `true`；`sys_admin` 在 `AbacQueryFilter` 直接绕过 | 所有受保护入口默认拒绝；建立入口权限清单与允许/拒绝矩阵；`sys_admin` 的绕过范围显式登记并受 Group 管理约束；缺失权限声明一律拒绝 | P0 | G-A2 | G |
| G-A6 | `ConfiguredCommerceIdentitySource.isTokenActive()` 对未知 jti 默认返回 `true`；黑名单只在 auth-forwarder 中；身份源故障无降级策略 | 支持令牌吊销/过期/停用检查；身份源故障时不提升为管理员，按拒绝或受限降级处理 | P1 | G-A1, G-A4 | G |

### 3.2 WS-B 租户、主体隔离与所有权

| ID | 缺口（现状证据） | 关闭后必须满足 | 优先级 | 依赖 | 主责 |
|---|---|---|---|---|---|
| G-B1 | `OwnershipEnforcementFilter` 读取 `X-CE-Tenant-Id` 后只有 `// TODO: bind to ThreadLocal`，完全不生效；无强制拒绝逻辑 | 过滤器从已验证上下文取得 `TransactionScope` 并绑定请求线程；缺失/空范围/跨范围访问默认拒绝；完成后清理 ThreadLocal | P0 | G-A1, G-A2 | G |
| G-B2 | `TransactionScope` 无生产绑定；`AsyncOwnershipRecorder` 只打日志、TODO 写表；`CommerceOwnershipOperations.saveNewOrder*` 未被下单路径调用；`OutboxCreationFactsProvider` 无生产实现 | 交易创建时同步写入 ownership（或与业务同事务）；出站事件带可信 `tenantId/sourceService/releaseId` 等事实；不接受客户端伪造归属 | P0 | G-B1 | G + P |
| G-B3 | 业务主表无 tenant 列（如 `Order`），`order_no` 全局唯一；ownership 仅是旁表；支付/购物车/活动/库存等仅有部分 ownership 实体或迁移 | 明确租户归属模型：业务行可按 tenant/Maison 过滤；唯一约束按租户维度设计（支持两 Maison 同号数据）；历史主数据不重写历史归属 | P0 | G-B2 | G + P |
| G-B4 | `OrderController`、`PaymentController` 等列表/详情/写接口无租户条件；`findAll()` / `findById()` 可跨租户直访 | 所有读写、分页、聚合、导出前强制作用域；同号数据跨 tenant/Maison 直访不可读写 | P0 | G-B1, G-B3 | G + P |
| G-B5 | Redis 库存 key 为 `stock:*:{sku}` 无租户前缀；ES 投影是关闭的日志桩且无租户查询隔离；订单导出任务存于内存 `ConcurrentHashMap`；对象存储/文件导入导出无 tenant scope | 缓存 key、ES 索引/别名/文档字段、对象存储路径、导出任务全部带租户维度并在读取时强制过滤 | P0 | G-B4 | G + P |
| G-B6 | 异步/消费者只有 `InboxProcessor` 读取 `tenantid` 扩展，但不校验事件来源授权；`PaymentTimeoutScanner` 等扫描全表；Saga 归属未贯穿 | 异步处理、重试、定时任务按租户迭代/隔离；事件仅接受来自授权发布者且租户匹配；Saga/工作流保留租户上下文 | P0 | G-B2, G-B4 | G + P |
| G-B7 | 缺少跨租户验收矩阵；无两 Maison 同号数据、切换、迟到响应、缓存串读的系统性测试 | 通过 S-AC01：同线程 A→B→无身份→A 无残留；跨范围直访、搜索、缓存、导出、后台任务均拒绝且无串读；重复可复现 | P0 | G-B1～G-B6 | G + F + P |

### 3.3 WS-C Payment Runtime 与 PSP 回调

| ID | 缺口（现状证据） | 关闭后必须满足 | 优先级 | 依赖 | 主责 |
|---|---|---|---|---|---|
| G-C1 | `apps/payment-runtime/pom.xml` 只依赖 `payment-service`，支付适配器仍是独立服务；runtime 无 `src/main/resources` 配置；compose 只启动 API profile | Payment Runtime 独占 PSP 访问、密钥与回调处理；具备可启动配置与 API/Worker 角色；旧支付适配器入口收敛或经 runtime 代理 | P0 | G-F1 | P |
| G-C2 | 渠道使用 mock URL、`paySign=stub_sign`、应用配置含明文密码；无商户/密钥选择与隔离 | 按商户/渠道路由到正确密钥与 PSP；密钥存 Vault 并支持轮换；非生产模拟仅限非生产 profile 且显式标记 | P0 | G-G3 | P + O |
| G-C3 | `PaymentController` 的 `/{provider}/callback` 无统一验签；`WechatPayChannel.callback` 忽略 headers；`WechatPayCallbackController` 有 TODO 仅判断签名非空；`AlipayPayAdapter.sign` 返回占位值 | 所有 PSP 回调强制验签（平台公钥/证书）、时间窗、IP 白名单与防重放；验签失败拒绝且审计；禁止以“签名字段存在”代替验证 | P0 | 无 | P |
| G-C4 | `PaymentService.callback` 的 `fallbackParse` 可直接修改支付状态；`markPaid` 为公开接口；无 nonce/时间戳/乱序收敛，重复回调依赖简单覆盖 | 回调按原 payment/attempt 幂等收敛；重复、乱序、迟到、查询竞争只产生一次有效记账；未知结果先按原引用查询，不重复扣款；不再用 fallback 伪造成功 | P0 | G-C3 | P |
| G-C5 | 无完整的商户-原 attempt-订单-金额-币种绑定校验与支付尝试账本/结算事件处理 | 回调仅能更新匹配的原始 attempt/商户/金额/币种；账本、退款限制、对账差异与 `Payment ↔ Integration` 结算事件可追溯 | P0 | G-C3, G-C4 | P |
| G-C6 | 无受控非生产 PSP 端到端测试；缺少成功/拒绝/未知/重复/非法回调证据 | 使用受控非生产 PSP 覆盖 S-AC09；记录商户路由、状态与事件同事务、未知支付不误判失败 | P0 | G-C1～G-C5 | P + F |

### 3.4 WS-D Integration Runtime 与外部传输

| ID | 缺口（现状证据） | 关闭后必须满足 | 优先级 | 依赖 | 主责 |
|---|---|---|---|---|---|
| G-D1 | `integration-runtime` 仅聚合 4 个 OMS 适配器；无集成领域服务；CRM/物流/发票/其他获批连接器未纳入；无 Solace 接入 | 按 RIC 集成登记范围聚合获批连接器与集成服务；运行时具备独立配置、Worker 与发布节奏；外部传输统一经 Integration | P0 | G-F1 | P |
| G-D2 | `CallbackHandler` 是抽象类且无子类；微信回调另起炉灶；IP 白名单/验签/去重/审计/Outbox 模板未落地 | 所有适配器回调统一继承/复用框架；真实实现验签、IP 白名单、幂等（按租户/业务键）、审计与 Outbox；拒绝无效事件并记录 | P0 | 无 | P |
| G-D3 | RabbitMQ 仅一个 `commerce` 管理员账号、`.*` 权限、`topic_permissions: []`；CloudEvents 缺租户/来源强校验；无 Solace/私有端点 ACL | 服务身份与事件来源可验证；按 topic/队列的 ACL 最小化；入站事件校验来源、schema、租户与 revision；明确 Solace 或获批私有端点边界 | P0 | G-D2 | P + O |
| G-D4 | 无按连接器的 checkpoint、并发/重试预算、超时与故障分类；共享配置无法证明慢连接隔离 | 每个连接器独立并发/重试/超时/断点；拒绝、超时、鉴权错误、未知、未配置可区分；模拟仅在非生产边界生效 | P0 | G-D1 | P |
| G-D5 | 双 OMS 授权绑定、统一状态/货权/节点/有效期投影不完整 | 通过 S-AC10：授权切换 OMS A/B，查询真实调用、统一结构、来源、版本与模拟标志；同 SKU 不串货权 | P0 | G-D1, G-D4 | P + F |

### 3.5 WS-E Management 政策治理

| ID | 缺口（现状证据） | 关闭后必须满足 | 优先级 | 依赖 | 主责 |
|---|---|---|---|---|---|
| G-E1 | `ConfigurationService` 直接 `findAll()/save()`，无 tenant/Maison/market/销售主体维度；无 Group 硬约束与继承/锁定/覆盖规则 | 配置按授权工作空间生效；Group 管技术与资源边界，Maison 在授权范围内管商业规则；越权覆盖/未授权启用由后端拒绝 | P0 | G-B1, G-A5 | G |
| G-E2 | 审批流有基本 SoD/步骤，但无草稿与线上隔离、无内容哈希/基线版本绑定；`startApproval` 的 SoD 仅告警不阻断；模拟/比较不完整 | Draft → Validate → 独立审批 → Prepare → Activate 状态机；提交与审批绑定精确内容摘要与基线；自批经 UI/HTTP/gRPC 均拒绝；模拟无副作用 | P0 | G-E1 | G + F |
| G-E3 | 无不可变 release manifest、无协调激活；`rollbackConfig` 只写 `config_history` | 发布清单不可变；准备未完成不激活；激活幂等且竞争唯一成功；回滚生成新版本并重新校验 Group 约束；保留原审计与历史交易 | P0 | G-E2 | G |
| G-E4 | `management-runtime` 不发布/签名快照；运行时未读取任何策略快照；无过期/吊销兜底 | 运行时保留签名本地副本并按交易固定版本；管理面离线时仅在快照有效且未吊销时继续；无有效快照默认拒绝 | P0 | G-E3 | G + P |
| G-E5 | 交易与 Outbox 无 policy/release 版本事实；无完整追溯链 | 交易记录报价、规则、发布、连接、决策、结果的原引用；管理/前端可按权限回查且后端脱敏；回滚影响可审计 | P0 | G-E4, G-G4 | G + P + F |

### 3.6 WS-F 部署单元与运行装配

| ID | 缺口（现状证据） | 关闭后必须满足 | 优先级 | 依赖 | 主责 |
|---|---|---|---|---|---|
| G-F1 | 仅 `commerce-runtime` 有配置文件；Payment/Integration/Management runtime 无资源配置；Helm 无 runtime/Worker；compose 只起 `*-api` | 四应用五角色可部署启动：API 不跑 Worker，Worker 不暴露前台写接口；每个角色有独立配置与健康检查；启动守卫有真实断言 | P0 | 无 | P |
| G-F2 | 旧独立微服务与 runtime 双轨并存，30+ 旧服务及端口暴露，可能绕过新边界写入；D-04 兼容期需落日计划 | 明确流量切换与旧入口收敛/下线节奏；禁止旧路径绕过新租户/幂等/策略约束；保留必要兼容窗口并可回滚 | P0 | G-F1 | P + C |
| G-F3 | `ApplicationMigrationComposer` 是 TODO（总是返回空脚本列表），`ApplicationMigrationManifest` 校验恒为 true；多服务存在重复 V3/V2 迁移编号；`docker-compose.apps.yml` 使用 `ddl-auto=update` + `FLYWAY_ENABLED=false` | 统一数据库迁移入口与版本台账；按应用（commerce/payment/integration/management）明确数据库所有权与专用账号；空库/升级/重启/未知历史拒绝；禁止生产 `ddl-auto=update` | P0 | G-F1 | P |
| G-F4 | Helm values 使用 PostgreSQL 而实际迁移/服务为 MySQL；helm 标签 `app: order-service` 与 Istio policy `app: order` 不一致；无 runtime 模板 | Compose / Helm / Istio 命名空间、标签、端口、数据库与配置一致；部署清单可静态校验和漂移检测 | P1 | G-F1, G-G2 | P + O |
| G-F5 | 只有全局 CPU/内存 HPA；无请求率/响应时间、队列深度/最老任务年龄、回调量、连接器延迟指标与扩缩容 | 各单元有对应扩缩容指标与压测/预扩方案；活动前预扩容；数据库/外部通道容量受控 | P1 | G-F1, G-G7 | P + O |
| G-F6 | 无独立发布/金丝雀/排空/回滚的运行时流程；`deploy/scripts/rollback.sh` 未覆盖五单元 | 版本化镜像、兼容 API、增量迁移；可按单元灰度/排空/回滚；回滚不破坏在途交易与历史审计 | P1 | G-F1, G-F3 | P + O |

### 3.7 WS-G 安全基础设施与运营

| ID | 缺口（现状证据） | 关闭后必须满足 | 优先级 | 依赖 | 主责 |
|---|---|---|---|---|---|
| G-G1 | 无 WAF/Kong 配置；仅有 admin-console Nginx 与 Helm Istio Gateway；订单服务 RateLimiter 定义但无 `@RateLimiter` 使用 | 入口具备 TLS、令牌校验、按租户/接口限流与攻击防护；管理入口不暴露公网；网关与 BFF 鉴权衔接 | P0 | G-A1～G-A4 | O + P |
| G-G2 | 无 NetworkPolicy；Istio `00-default-deny.yaml` 使用 DENY + 空规则（会压过 ALLOW），且 policy 在 `default` 命名空间、selector 与 Helm 不匹配；DB/Redis/Rabbit/MinIO/管理端口映射宿主机 | 修复默认拒绝/允许语义与选择器；启用 mTLS STRICT；网络策略仅允许审批路由；禁止公网访问存储与管理接口 | P0 | G-F4 | O |
| G-G3 | `PiiVaultService` 是内存模拟；`AuthConfigEncryptor` 使用固定 16 字节密钥；compose 硬编码 `commerce_pass`、Vault dev token、Keycloak 配置 | 运行时接入 Vault/密钥管理并支持轮换；移除硬编码凭据与开发默认值；传输/静态加密；PII 加密与日志脱敏 | P0 | 无 | O + P |
| G-G4 | `AuditAspect` 仅 admin-bff 业务审计，无 tenant 字段；无按租户的授权/拒绝/导出审计；无 SIEM 转发；`TraceContext` tenant MDC 基本未设置 | 按租户记录 grant/deny/export/管理操作与策略版本；日志/追踪带 tenant 且后端脱敏；接入集团 SIEM 并配置告警 | P1 | G-B2, G-E5 | O + G |
| G-G5 | 无每 Maison 预留容量/配额；无租户级限流、bulkhead、队列/重试配额 | 每租户配额在入口、服务、队列、外部通道生效；单 Maison 突发不耗尽他人容量；慢租户/慢连接被隔离 | P1 | G-F5 | P + O |
| G-G6 | 无租户挂起/限流开关；无效事件仅进入 DLQ，无隔离/调查/按原身份重放流程 | 支持事件隔离、租户限流/挂起/恢复；DLQ 调查与按原 source identity 重放；应急操作留审计 | P1 | G-D2, G-G4 | P + O |
| G-G7 | 监控有 Prometheus/Grafana/Loki/Zipkin 基础配置，但缺五单元/租户维度看板与安全告警 | 各部署单元与关键安全指标有看板、SLO 与告警；队列积压、回调失败、验签失败、越权拒绝可告警 | P1 | G-F1, G-G4 | O |

### 3.8 WS-H 交易可靠性与幂等基础

| ID | 缺口（现状证据） | 关闭后必须满足 | 优先级 | 依赖 | 主责 |
|---|---|---|---|---|---|
| G-H1 | `OutboxWriter` 强制 `OutboxCreationFactsProvider`，但生产无实现；旧 `PaymentEventPublisher` 等直接构造 `OutboxEvent`，`tenantId/sourceService/releaseId` 为空；relay 无完整租约/失败重试证据 | 订单与事件同事务；可信事实提供者正式接线；NACK/不可路由/网络中断/崩溃/双 relay 均不丢不重；重投保持稳定 ID 与聚合版本 | P0 | G-B2 | P |
| G-H2 | `InboxProcessor` 已有幂等/版本基础设施，但未在全部消费者接线；搜索不可用/恢复、回滚重试、类型不匹配隔离缺证据 | 消费者原子提交入站/游标/副作用；v12→v11→v12→v13 最终收敛到 13；搜索不可用时订单仍受理、恢复后补齐且授权查询不串 | P0 | G-H1 | G + P |
| G-H3 | 幂等仅零散实现；HTTP/gRPC/命令/调度器未统一语义；无跨租户独立验证 | 100 个同键同内容并发仅一次业务效果；异内容冲突；不同 tenant 独立；提交后响应前中止可回读；UNKNOWN 不删除重做 | P0 | G-B1, G-H1 | P |
| G-H4 | `CheckoutOrderEndpoint` 等为占位；Worker 流程/补偿/超时接管未闭环（P0-19/20 S 切片） | Commerce 唯一写入并返回真实 ID；失败回滚不返回成功；超时/未知/失败按连续性策略恢复，不虚假承诺库存或重复扣款 | P0 | G-F1, G-H1, G-H3 | P |

---

## 4. 分阶段实施计划

> 时间为初始估算，单位为人日，需结合 Version S 实际排期与外部 PSP/IdP 交付确认。建议由 P / G / F 并行推进，C 统一审核合并与验收。

### Phase 0：准备与基线（1～2 天，P0）

**目标**：建立可回滚基线与统一约束，避免补缺口过程继续引入分叉。

任务：
1. 打标签 `v20261219-pre-gap-closure`；记录当前分支/HEAD 与工作区状态。
2. 运行并记录基线：`./mvnw clean compile -Dmaven.test.skip=true`、`make harness-check`、受影响的模块测试；形成“失败清单”而非默认为绿。
3. 登记迁移编号与数据库归属台账；锁定本轮公共契约/Proto/OpenAPI/事件字段的负责角色，避免并行冲突。
4. 确定特性开关命名、观察→告警→拦截的切换步骤；为本规划建立 Issue/PR 跟踪表（按 G-xx 编号）。
5. 清理/隔离开发用默认值：标记 dev 登录、明文密码、mock 渠道、ddl-auto 等非生产路径，形成“禁止进入生产”检查清单。
6. 在 `docs/development/DECISIONS.md` 提交本轮需要确认的架构决策（见第 7 节）。

**退出标准**：基线可复现；标签与回滚路径存在；每个 Workstream 有唯一负责人和对应 Issue；未修改任何已存在计划文件。

---

### Phase 1：安全红线止血（建议 5～8 个工作日，P0 阻断项）

**目标**：先关闭可导致身份伪造、跨租户读写、非法支付回调成功的缺口，再谈功能联调。

任务：
1. **G-A1 / G-A3**：`CommerceIdentityVerifier` 接入可信 JWKS 验签与声明校验；SERVICE token 校验 kind/使用方/audience/scope；补伪造/过期/错误受众/无身份负例。
2. **G-A2 / G-A4 / G-A5 首批**：移除或 profile 隔离 `AuthController` 的 `alg:none` 登录；admin-bff 不再直接信任客户端传入身份头；所有受保护入口默认拒绝；`auth-forwarder-service` 的 `TokenValidator` 接入管理端与 runtime 统一认证；员工入口走 Keycloak SSO + MFA。
3. **G-B1 / G-B2 首批**：`OwnershipEnforcementFilter` 绑定 `TransactionScope` 并缺失即拒绝；`AsyncOwnershipRecorder` 从日志占位改为真实落表/同事务记录；`OutboxCreationFactsProvider` 提供生产实现并接入订单创建。
4. **G-C1 / G-C3 / G-C4 首批**：`payment-runtime` 聚合支付回调路径；删除以“签名字段存在”判定的假验签；实现 PSP 验签、时间窗、IP 白名单、幂等与原始 attempt 匹配；生产 profile 禁用 mock/stub 渠道与 `fallbackParse` 假成功。
5. **G-D2 首批**：为 `CallbackHandler` 落地至少一个真实适配器子类，统一 IP 白名单、验签、去重、审计、Outbox；禁止绕过框架的回调端点。
6. **G-G2 / G-G3 快速止血**：修复 Istio `default-deny` 语义与 namespace/selector 不匹配；关闭数据库/Redis/Rabbit/MinIO 与管理端口的公网映射；移除 compose 中硬编码凭据与 Vault dev token；修复 `AuthConfigEncryptor` 固定密钥。
7. **G-H1 首批**：替换手工 `new OutboxEvent()` 的发布路径，全部通过 `OutboxWriter`/可信事实写入并写入 `tenantId/sourceService/releaseId`。

**退出标准**：
- 身份伪造、过期、错误受众、无身份、伪造 Header 全部被拒绝。
- 跨租户直访订单/支付返回拒绝且线程上下文 A→B→无身份→A 无残留（最小测试矩阵）。
- 非法/伪造/重复/乱序支付回调不改变支付状态、不重复记账；签名为空或非验签实现不能通过。
- 无效回调/未授权事件被拒绝并审计；支付/管理/存储端口不直接暴露公网。

---

### Phase 2：数据隔离、运行时边界与可靠性（建议 10～15 个工作日，P0）

**目标**：让隔离落到所有数据路径，让四应用五角色真正可启动、可验证，让 Outbox/Inbox/幂等成为所有写入的共同底座。

任务：
1. **G-B3 / G-B4 / G-B5 / G-B6 / G-B7**：
   - 补齐业务表的租户/主体归属模型与复合唯一约束（支持同号数据）；历史数据迁移可回滚。
   - 为订单/支付/购物车/库存/客户/目录等读写接口与查询加作用域约束；覆盖分页、聚合、导出。
   - Redis（如 `stock:*` 加租户前缀/命名空间）、ES 投影与查询、对象存储/导入导出、任务表按租户隔离。
   - 定时任务与异步消费者按租户执行并校验来源；Saga/工作流保留租户上下文。
   - 补全 S-AC01 跨租户矩阵：同号数据、跨范围直访、缓存、迟到响应、导出与后台任务。
2. **G-F1 / G-F2 / G-F3 / G-F4**：
   - 为 `payment-runtime`、`integration-runtime`、`management-runtime` 补配置与启动测试；部署 API 与 Worker 两个角色并验证互斥（API 不跑 Worker，Worker 不暴露前台写接口）。
   - 建立旧服务收敛/流量切换方案（遵守 D-04 窗口并明确落日日期），关闭可绕过新边界的旧入口。
   - 修复 `ApplicationMigrationComposer` 与 `ApplicationMigrationManifest`，统一 SQL 编号；在真实 MySQL 空库/升级/重启/未知历史四类场景验证；禁止生产 `ddl-auto=update`。
   - 对齐 Compose / Helm / 实际 MySQL、标签、命名空间、端口与健康检查。
3. **G-H2 / G-H3 / G-H4（S 切片）**：
   - Inbox 在订单投影等消费者全量接线，补乱序/重放/搜索恢复真实设施测试。
   - 统一 HTTP/gRPC/命令/调度器幂等语义，补 100 并发同键、异内容冲突、跨租户独立、提交后中断可回读。
   - 将 `CheckoutOrderEndpoint` 占位替换为真实可信写入（由 P 负责交易装配），不返回“假成功”。

**退出标准**：
- 四应用五角色在真实 MySQL/RabbitMQ 下启动并重启成功；API/Worker 隔离有自动断言。
- 两 Maison 同号数据、跨范围直访、缓存/搜索/导出/队列隔离通过；S-AC01 有可复跑证据。
- Outbox/Inbox 在真实 broker 的 NACK、不可路由、中断、重投、双 relay 场景下不丢不重；搜索故障恢复可用。
- 幂等并发测试与 100 并发同键测试通过。

---

### Phase 3：治理发布、支付与集成闭环（建议 10～15 个工作日，P0）

**目标**：闭合 Management 版本化政策与离线快照；完成 Payment 受控 PSP 闭环与 Integration 双 OMS / 连接器边界。

任务：
1. **G-E1 / G-E2 / G-E3 / G-E4 / G-E5**：
   - 建立 tenant/Maison/market/销售主体配置模型与 Group 硬约束；按工作空间返回有效配置与来源/锁定/覆盖原因。
   - 落地 Draft → Validate → Approve → Prepare → Activate 及 SoD/内容哈希/基线绑定；前端接入真实审批与模拟（FE-01B/FE-05 联动）。
   - 发布不可变 release manifest；协调激活与幂等/并发唯一成功；回滚生成新版本并保留历史交易。
   - 运行时固定策略版本并保存签名副本；管理面离线按快照有效期/吊销兜底；交易写入与 Outbox 记录 policy/release 版本。
   - 打通追溯链：报价、规则、发布、连接、决策、结果可按原引用回查，后端脱敏。
2. **G-C2 / G-C5 / G-C6**：
   - 商户路由/密钥 Vault 化与轮换；原 attempt/商户/金额/币种校验；支付尝试账本、退款边界、与 Integration 的结算事件。
   - 接入受控非生产 PSP，跑通 S-AC09 全套：成功、拒绝、未知、重复、非法回调、查询竞争。
3. **G-D1 / G-D3 / G-D4 / G-D5**：
   - 补齐 Integration 运行时聚合范围与配置；按 RIC 集成登记聚合获批连接器；确定 Solace 或获批私有端点。
   - 落地事件/队列 ACL 最小权限（替换 `.*` 共享管理员）；入站事件来源、schema、租户与 revision 校验。
   - 每个连接器独立 checkpoint、重试/并发/超时预算与故障分类；双 OMS A/B 授权切换与 S-AC10 验收。

**退出标准**：
- S-AC04/05/06：草稿与线上隔离，比较无副作用，自批被拒绝，独立审批、激活、回滚均生效；管理面离线仍可按有效快照交易。
- S-AC09：受控 PSP 成功/拒绝/未知/重复/非法回调均只形成一次有效支付记录。
- S-AC10：双 OMS 授权切换可查真实调用、统一结构、来源和版本，慢连接/故障类型可区分。
- 任一交易可按原引用追溯政策版本与外部结果。

---

### Phase 4：纵深防御、容量与最终验收（建议 7～10 个工作日，P1/P2 + 总体验收）

**目标**：完成入口/网络/容量/审计/事件隔离硬化，完成三轮全量验收。

任务：
1. **G-G1**：落地 WAF/Kong（或经确认的 Istio Gateway + 外部鉴权方案）、TLS、令牌、按租户/接口限流；管理入口仅经私有边缘访问。
2. **G-G5 / G-G6 / G-G7**：
   - 每 Maison 配额与预留容量在入口/服务/队列/外部通道生效；慢连接与问题租户隔离（bulkhead/quota/throttle/suspend）。
   - 无效事件隔离、DLQ 调查与按原 source identity 重放；租户挂起/恢复流程与审计。
   - 补齐五部署单元与安全指标看板/告警：验签失败、越权拒绝、队列积压、回调失败、快照过期、配额触发。
3. **G-F5 / G-F6**：
   - 为各单元接入正确扩缩容指标（请求率/RT、队列深度/最老任务年龄、PSP 回调量、连接器延迟）；完成活动前预扩与压测（含并发用户/响应时间目标）。
   - 独立发布/金丝雀/排空/回滚演练；检查兼容 API 与增量迁移。
4. **G-G3 / G-G4 收尾**：Vault 全面替换内存/固定密钥与硬编码凭据；按租户审计接入 SIEM；确认日志脱敏。
5. **G-S / S-AC 终验**：按 CORE.md 对同一最终 main SHA 连续三轮运行 S-AC01～12，使用可重复初始化，覆盖真实 CE 与明确标记的外部模拟；记录每轮环境、SHA、脱敏证据与未执行项。

**退出标准**：
- 四类入口均有认证与限流；三区隔离与四类横向控制有配置和实测证据。
- 三个连续轮次 S-AC01～12 通过；`./mvnw clean compile -Dmaven.test.skip=true`、`make harness-check`、相关模块 `verify` 与扫描门禁通过。
- 新架构决策已入 `DECISIONS.md`，运维/回滚/应急文档更新。

---

## 5. 验收矩阵与证据要求

### 5.1 S-AC 映射

| 验收场景 | 主要覆盖 Workstream | 关键证据 |
|---|---|---|
| S-AC01 两 Maison 隔离与同号数据 | B + A + F | 跨租户直访/查询/写入/搜索/缓存/导出/后台任务拒绝；A→B→无身份→A；迟到响应无串读 |
| S-AC02 Group 能力授权与品牌启用 | E + A | 未授权品牌无法启用/调用，后端拒绝 |
| S-AC03 三渠道差异与受限操作 | E + G | 后端返回资格/来源/原因；客户端不能强选受限操作 |
| S-AC04 支付政策草稿与线上隔离 | E | 草稿不影响线上交易 |
| S-AC05 比较无副作用、禁止自批 | E + F | UI/HTTP/gRPC 均拒绝自批；独立身份可审批 |
| S-AC06 准备/激活/旧交易/回滚 | E + P | 新交易用新版本、旧交易不变、回滚生成新发布 |
| S-AC07 多行部分结账与余量 | H + F | 主篮余量、结账行与引用核对 |
| S-AC08 金额篡改/过期报价/重复提交 | H + A | 篡改拒绝、过期重新报价、重复只一个订单 |
| S-AC09 PSP 成功/拒绝/未知/重复/非法回调 | C | 一次有效支付记录、无假成功、验签/商户/金额校验 |
| S-AC10 双 OMS 授权切换 | D | 真实调用、统一结构、来源、版本、模拟边界 |
| S-AC11 故障分支与连续性 | H + D + E | 缺货/超时/鉴权失败分支可区分，恢复可查，无虚假承诺 |
| S-AC12 原引用全链路追溯 | G + E + H | 报价、规则、发布、连接、决策、结果可回查且脱敏 |

### 5.2 部署架构专项验收（第 10 页）

- 四应用五角色可独立启动/停止/发布；API 与 Worker 同域同发布且 Worker 不暴露写接口。
- Payment 独占 PSP/密钥/回调；Integration 独占其他外部传输；Management 只发布策略不直写业务表。
- 每个单元按其扩缩容维度验证（请求率/RT、队列深度/最老任务年龄、支付尝试/回调量、连接器延迟/队列深度）。
- 管理离线 + 有效签名快照时运行时不中断交易；快照过期/吊销后拒绝新交易；回滚生成新版本且不影响历史交易。

### 5.3 安全架构专项验收（第 11 页）

- 四类入口：伪造 Header/token、无效 PSP 签名、未授权服务身份、无 MFA 员工均被拒绝。
- 三区：私有服务仅接受授权调用与租户上下文；数据区默认拒绝、A/B 租户三类资源（订单支付、缓存索引文件、队列重试配额）互不可见。
- 横向控制：网络策略只放行审批路由；Vault 密钥与加密可轮换；按租户授权/拒绝/导出审计到 SIEM；租户级限流/挂起与事件隔离可演练。

### 5.4 通用验证命令

```bash
./mvnw clean compile -Dmaven.test.skip=true
make harness-check
# 按改动模块分批执行，不跳过原有断言
./mvnw -B -ntp -pl platform/common-security,platform/common-web,platform/common-event,platform/common-persistence -am verify
./mvnw -B -ntp -pl apps/commerce-runtime,apps/payment-runtime,apps/integration-runtime,apps/management-runtime -am verify
./mvnw -B -ntp -pl services/order-service,services/payment-service,services/configuration-service -am verify
```

要求：核对 Surefire/Failsafe XML 中实际执行数、失败数、跳过数；零测试、仅容器存活、被吞掉的异常不计通过；真实 MySQL/RabbitMQ/ES 与 runtime 启动/重启证据单独保存。

---

## 6. 功能开关、灰度与回滚

| 风险项 | 建议开关/模式 | 启用路径 | 回滚方式 |
|---|---|---|---|
| 身份验签强制 | `ce.identity.jwt.enforce`（默认 false） | 观察失败日志 → 告警 → 拦截 | 关闭开关；保留旧 token 验证路径直到切换完成 |
| 可信 Header 防伪造 | `ce.identity.trusted-headers.enforce` | 网关注入验证通过 → 逐步切管理端 | 关闭强制；立即禁用 dev 登录/公网管理入口 |
| 租户隔离 | `ce.ownership.mode=off/record/enforce` | 先 `record` 比对 → 告警 → `enforce` | 切回 `record`；禁止直接回退到无过滤的写路径 |
| 缓存/搜索/队列租户隔离 | `ce.tenant.scope.enforce` | 双写/双索引校验 → 切流 | 回切旧索引/旧 key 前缀，保留数据修复脚本 |
| 支付/集成回调验签 | `ce.callback.verify.enforce` | 非生产先全量验签 → 生产观察 → 强制 | 只允许临时关闭非关键渠道；非法回调不得静默通过 |
| 策略发布与快照强约束 | `ce.policy.release.enforce` / `ce.policy.snapshot.fail-closed` | 准备态校验 → 激活 → 强制固定版本 | 回滚生成新 release；保留旧有效快照与历史交易 |
| 租户限流/配额 | `ce.quota.enforce` | 仅监控 → 宽阈值 → 正式阈值 | 调整配额或关闭强制；保留租户挂起应急开关 |
| 高风险代码变更 | 独立特性分支 + 标签 | 金丝雀/灰度 | git revert + 镜像回滚 + 开关关闭 |

**迁移与回滚原则**：只做增量/幂等迁移；不删除或重写已应用迁移；回滚不修改历史订单、支付记录和原审计轨迹；所有开关切换与回滚动作记录审计。

---

## 7. 风险、依赖与待决策事项

| 编号 | 事项 | 影响 | 建议/需要确认 |
|---|---|---|---|
| Q-1 | 旧独立服务双轨收敛窗口（D-04 兼容 6 个月） | 不收敛则旧入口持续绕过租户/幂等/策略边界 | 由 Tech Lead 与产品确认流量切换时间表、旧入口冻结/下线日期与回滚责任 |
| Q-2 | 入口技术栈：WAF + Kong（目标图）或 Istio Gateway + ext_authz/授权策略 | 影响网络边界与限流/鉴权实现 | 结合中国区 VPC、RIC 认证云与运维能力确定唯一方案并记录 DECISIONS |
| Q-3 | 事件网格：Solace 或获批私有端点/增强 RabbitMQ ACL | 影响 Integration 与外部订阅实现 | 确认 RIC 集成登记、topic/队列保留、ACL 模型与 Solace 交付责任 |
| Q-4 | 租户隔离粒度：共享库+tenant 键强制 还是 schema/库级隔离 | 影响迁移、性能、成本与运维复杂度 | 建议至少共享库内全链路强制 tenant 键；高敏资源可评估独立 schema/bucket/queue |
| Q-5 | IdP 与角色映射：Keycloak / Okta / MYACCESS / Saviynt；Group 与 Maison 角色 | 影响员工入口 SSO/MFA 与 ABAC 数据范围 | 确认测试/生产 IdP、claim 结构、11 角色与工作空间映射，测试与生产隔离 |
| Q-6 | 受控非生产 PSP 与商户密钥交付 | 阻塞支付验签与 S-AC09 实联 | 明确 PSP 沙箱、证书/公钥轮换、对账文件与回调白名单配置 |
| Q-7 | 容量与配额目标（并发用户/分钟、响应时间、每 Maison 配额、RTO/RPO） | 影响扩缩容指标、预留容量与验收标准 | 以 RFP/NFR 与 PDF 第 7 页目标确认数值；确认压测与预扩责任人 |
| Q-8 | SIEM/Vault/可观测性平台交付与凭证 | 阻塞安全监控、密钥真接入与上线验收 | 明确平台团队接口人、日志格式、保留期、转发通道与演练要求 |
| Q-9 | 排期与 Version S 12/30、1/4 门禁的冲突 | 安全红线与功能联调并行可能拥塞 | Core 按 P0 依赖重排检查点；安全红线不通过不放量，禁止以时间为由降级隔离/验签 |

---

## 8. 角色分工与估算（初稿）

| Workstream | 估时（人日） | 主责/协作 | 关键交付 |
|---|---|---|---|
| A 身份与入口安全 | 8～12 | G + O + C | 统一 JWT 验证、可信上下文、默认拒绝与 SSO/MFA 接入 |
| B 租户与所有权隔离 | 15～22 | G + P + F | 全链路 tenant scope、ownership、缓存/索引/导出/异步隔离 |
| C Payment Runtime | 8～12 | P | 独占 PSP、验签、attempt 账本、受控 PSP 验收 |
| D Integration Runtime | 10～15 | P | 连接器聚合、回调框架、ACL、双 OMS 与故障分类 |
| E Management 政策治理 | 12～18 | G + F | 配置作用域、审批、不可变发布、签名快照与离线兜底 |
| F 部署与运行装配 | 10～15 | P + O | 四应用五角色部署、迁移收敛、Helm/Compose 对齐、扩缩容 |
| G 安全基础设施与运营 | 12～18 | O + P + G | WAF/Kong、网络隔离、Vault、SIEM、配额与事件隔离 |
| H 交易可靠性 | 8～12 | P + G | Outbox 生产接线、Inbox 全量接线、统一幂等、Worker 恢复 |
| **合计（粗估）** | **约 83～124 人日** | 3 个实现角色并行 | 不含外部 PSP/IdP/云资源审批与团队复核时间 |

**节奏建议**：
- 先做 Phase 0，再并行 Phase 1 的红线项；Phase 2 与 Phase 1 无依赖部分可并行，但不得让未验签/未隔离的入口先放量。
- Core 每完成一个 P0 Workstream 即按精确 SHA 独立复核与合并，不等待全部完成；每个阶段出口留存脱敏证据。
- Frontend 同步接入：工作空间/权限切换、审批与模拟、集成全景、故障/恢复状态展示；不得依赖前端隐藏作为安全边界。

---

## 9. 完成定义（Definition of Done）

单个缺口关闭需同时满足：

- [ ] 目标行为已在真实运行时与真实设施上验证，并有正例 + 负例测试。
- [ ] 无越权/伪造/跨租户/假成功路径；错误码与审计符合约定。
- [ ] 新增/修改迁移幂等、只增不改，空库与升级路径均通过。
- [ ] 风险开关默认关闭，启用/回滚步骤写入运行文档与 `DECISIONS.md`。
- [ ] `./mvnw clean compile -Dmaven.test.skip=true` 与 `make harness-check` 通过；受影响模块 `verify` 通过且无跳过冒充。
- [ ] 既有测试保留，新增测试覆盖对应 G-xx 与 S-AC 场景。
- [ ] 相关配置/部署/监控/告警/回滚说明已更新。
- [ ] 由未参与实现的独立人员复核精确 SHA（高风险项必须），Core 终审并记录证据。

---

## 10. 附：本规划的缺口来源追溯

- **第 10 页（部署单元）**：§3.3（Payment Runtime）、§3.4（Integration Runtime）、§3.5（Management 配置/发布/快照）、§3.6（五单元装配/迁移/扩缩容/独立发布）、§3.8（Outbox/Inbox/幂等/Worker 恢复）。
- **第 11 页（安全架构）**：§3.1（四类入口身份）、§3.2（Tenant access policy 默认拒绝与三区数据隔离）、§3.3（PSP 回调/商户匹配）、§3.4（服务身份/topic ACL/重放来源）、§3.7（网络隔离、Vault/加密、按租户审计与 SIEM、配额与事件隔离）。
- **与 Version S 的对应**：P0-03、04、05、06、07、08、09、10、12、13、14、15、16、17、19、20、21、22、24、25、31、32；验收场景 S-AC01～12。
