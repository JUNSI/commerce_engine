# Commerce Engine 平台核心能力补全改造方案 v1.0

- **Date**: 2026-12-25
- **Status**: Confirmed（本文件冻结为实施基线；执行状态记录在 `PLATFORM_CORE_TRANSFORMATION_EXECUTION_v1.0.md`）
- **Baseline**: `81f0e898 fix(sales): refine progress step hints wrapping and state`
- **输入**: 目标架构图（DTC touchpoints / Marketplace / Social / MyAccess / OCP / CRM / Payment / Anti-fraud / Product Customization / Carrier / Notification / Documents / OMS）及 2026-12-25 平台差距分析结论。
- **核心定位**: Commerce Engine 是中国区多 Maison 的无头电商中台，负责 DTC 触点的交易决策、政策/配置治理、订单编排、支付/连续性/追踪与集成治理；OMS 管履约分配，Payment 管支付，SAP/OCP 管企业主数据，CRM/身份/风控/物流/发票/通知是外部能力，Marketplace（天猫等）保留自己的订单体系。平台不自建这些外部权威，但不能以模拟结果冒充真实接入或成功。

## 0. 原则与红线

1. **不拆细粒度微服务**：沿用 4 Runtime + Admin BFF + adapter-framework + Outbox/Inbox 模块化单体。
2. **不伪造状态**：模拟/合成/仅契约/未接线/fail-closed 必须明确标注；无凭证不返回成功；支付/通知/发票/同步失败不得伪装成功。
3. **默认关闭、渐进暴露**：新增高风险能力使用 `@ConditionalOnProperty` / `@Value` 开关，Helm 与本地默认 `false`（必要时仅 mock 验证开启）。
4. **可回滚**：每项能力可通过开关关闭或单提交 revert；数据库迁移幂等（`IF NOT EXISTS` / `IF NOT EXISTS` 列）。
5. **租户 / Maison / 销售主体隔离**：所有新增查询/写入必须经过所有权作用域；集团工作空间治理只读，不得读写 Maison 商业数据。
6. **契约稳定**：既有 REST 路径、JSON 字段、权限键、组件/接口标识符保持兼容；新能力以新增端点/字段为主。
7. **凭证仅引用**：仅接受 `env:/config:/secret:` 非秘密引用；真实值不进仓库、日志、审计快照、响应。
8. **验收闭环**：每个工作项必须同时具备单元测试、mock 数据/契约测试、mock 外部 API 服务测试；涉及页面/流程的具备 Web E2E；每个批次执行编译、`make harness-check`、`npm run verify`、全量 Playwright、真栈 H2 smoke。

## 1. 改造范围总览

| Track | 工作包 | 目标 | 优先级 |
|---|---|---|---|
| A 权限与零信任 | A-01 权限目录单一事实源 | 权限键、角色矩阵、前端模型、注解一致性门禁 | P0 |
| | A-02 高风险操作 Step-up / MFA | 退款、发布、适配器配置/切换/生命周期、导出、回放等强制 step-up | P0 |
| | A-03 员工生命周期与即时失效 | MyAccess SCIM/Webhook → 本地映射、离职吊销、审计与告警 | P0 |
| | A-04 服务间零信任 | 内部调用签名/token 校验、最小 scope、禁止伪造内部 Header | P0 |
| | A-05 PII/审计/导出保护 | 响应与导出脱敏、审计脱敏、导出/重放独立权限 | P1 |
| | A-06 权限运营体验 | 有效权限查看器、风险标识、负例回归与 CI 门禁 | P1 |
| B 微服务与系统能力 | B-01 外部 Spoke 真实 HTTP Transport | OMS/CRM/OCP/Carrier/Fapiao/Marketplace2 统一 transport：超时、重试、熔断、幂等、审计、遥测 | P0 |
| | B-02 OMS 全链路接入 | 下单交接/取消/改单/状态、库存同步、预订单、定制透传、回调验签与重放、Sellable 投影 | P0 |
| | B-03 Marketplace 只读同步 | 天猫/第二 Marketplace 订单增量拉取、只读落库展示、游标/幂等/陈旧标记、不回写 | P0 |
| | B-04 OCP/BTQ 主数据增量同步 | feed 拉取、游标/checkpoint、幂等 upsert、来源/版本/时间/陈旧标记 | P0 |
| | B-05 Payment 真实 PSP Transport | live + transport-wired 后调用 PSP：支付尝试/查询/退款/退款查询、回调验签、对账闭环 | P0 |
| | B-06 DTC 触点统一入口 | web/mini_program/crc/retail/popup/family 统一 basket→quote→order→payment API、渠道/门店/主体作用域、幂等 | P0 |
| | B-07 CRM 身份与反欺诈真实门控 | CRM 身份校验、anti-fraud live fail-closed、超时/不可用分支，sandbox/mock 可验证 | P0 |
| | B-08 Notification Provider Transport | 模板、consent/preference、HTTP provider、重试/DLQ、只以供应商确认标记 SENT | P1 |
| | B-09 Carrier / Fapiao / Documents | 地址校验、取件预约、运单/轨迹查询、Webhook 验签；发票经 OMS 透传与只读查询 | P1 |
| | B-10 Product Customization 透传 | 定制属性报价校验→订单行→OMS 传递与回显 | P1 |
| | B-11 Social Login | Keycloak/social broker 配置就绪、授权 URL/回调校验、审计，默认关闭 | P1 |
| | B-12 事件一致性与运维 | Outbox/Inbox/DLQ 状态查询、幂等消费、重放/重试、对账与观测 | P1 |
| C 治理、可观测与部署 | C-01 治理一致性门禁 | lifecycle↔Helm↔Istio↔服务目录↔依赖契约校验脚本纳入 harness | P1 |
| | C-02 Spoke 遥测与告警 | Spoke 调用成功率/延迟/熔断/积压/陈旧指标与就绪总览 | P1 |
| | C-03 改造验收总览页面 | Admin Console 能力就绪/权限有效视图/同步状态/事件健康，可 E2E 验证 | P1 |
| | C-04 运行演练与退场 | 旧服务归档核对、SLO/DR/密钥轮换/混沌本地演练脚本与证据 | P2 |
| D 验证基础设施 | D-01 Mock 外部 API 服务 | 统一本地 mock 外部服务：OMS/CRM/OCP/Carrier/Fapiao/Marketplace2/PSP/Notification/Social-IdP/Risk | P0 |
| | D-02 自动化验收 | 单元测试、mock 数据、mock 外部 API 集成、Web E2E、真栈 H2 smoke 全部自动化 | P0 |

## 2. 工作包详细要求与验收标准

### Track A — 权限管理与零信任

#### A-01 权限目录单一事实源
- **问题**: `Role.java`、前端 `permissions.ts`、控制器 `@RequirePermission` 分散维护，存在漂移。
- **要求**:
  - 新增 `contracts/permissions/catalog.yaml`：权限键、所属模块、风险等级、是否要求 step-up、说明。
  - 后端提供权限元数据（风险等级/step-up 标记）并在 `PermissionController.listPermissions` 返回。
  - 新增校验脚本 `scripts/check_permission_catalog.py` 纳入 `make harness-check`：校验 `Role.java` 全部权限键、前端 `ROLE_PERMISSIONS` 键集合、Java 控制器 `@RequirePermission` 引用均存在于目录且无孤立/漂移。
- **验收**: 脚本通过；`Role.java` 与前端角色矩阵一致；`PermissionControllerTest` 覆盖元数据；harness 失败注入可检测缺失权限。

#### A-02 高风险操作 Step-up / MFA
- **要求**:
  - 新增 `@RequireStepUp`（`platform/common-security`）与统一高风险权限判定；`admin-bff` 与 Runtime `PermissionInterceptor` 均 fail-closed 校验已验证 JWT 的 `acr=mfa`（或 `amr` 包含 mfa/otp）。
  - 标记高风险端点：支付退款、RMA 退款、政策激活/回滚（管理端调用）、适配器配置 apply / 切换 / 生命周期、审计导出、DLQ 重试、回放等。
  - 非 MFA token 访问高风险端点返回 403 且消息明确 `step-up/MFA required`；本地受控 dev token 带 `acr=mfa` 保持现有测试通过。
- **验收**: 单元/控制器测试覆盖有/无 MFA 两态；真实 H2 栈验证无 MFA 被拒（可脚本生成无 acr token）。

#### A-03 员工生命周期与即时失效
- **要求**:
  - 管理运行时提供 SCIM 2.0 兼容端点（`GET/POST/PATCH/DELETE /scim/v2/Users`）与签名 Webhook `/api/v1/identity/myaccess/webhook`，复用/扩展现有 `StaffSyncService` 角色映射与幂等 upsert，受 `ce.identity.myaccess.enabled` 门控。
  - 离职/停用（`active=false` 或 SCIM active false）时记录吊销事实；可选调用 admin-bff 内部吊销端点（`ce.admin.revocation.enabled`，默认 false），admin-bff 在认证阶段拒绝已吊销 subject/username。
  - 角色映射只接受 `Role.java` 已有角色；失败显式记录审计/失败状态，不静默成功。
- **验收**: SCIM/Webhook 单元+集成测试；离职后 admin-bff 拒绝 token（启用吊销时）；审计记录可查。

#### A-04 服务间零信任
- **要求**:
  - 内部服务调用统一校验非秘密 token 引用（`env:/config:/secret:`）并提供 HMAC 签名头（`X-CE-Service-Id`、`X-CE-Timestamp`、`X-CE-Signature`、`X-CE-Scope`），默认开关 `ce.internal.auth.signing-enabled=false`；启用时缺失/过期/篡改/伪造 scope 一律 403/401。
  - 清理可伪造的内部 Header 信任路径：仅保留已签名网关模式（已有）与显式开关；内部端点（审计、回调相关的内部接口）不得仅依赖可由外部伪造 Header。
  - Runtime 服务 scope 最小化：`ServiceScopeGrants` 扩展并测试跨 scope 拒绝。
- **验收**: 单元测试覆盖签名生成/校验、时间窗、防重放、scope 拒绝；本地栈开启开关时跨服务调用正常，伪造请求被拒。

#### A-05 PII / 审计 / 导出保护
- **要求**:
  - 响应脱敏覆盖列表/详情/搜索/导出，敏感键与自由文本（手机号/邮箱/证件/支付凭证）统一由共享 masker 处理；导出 CSV 同样脱敏。
  - 审计快照与 SIEM 转发保持脱敏；导出与回放权限独立（已有审计导出、订单导出/批量权限复核并补负例）。
  - 补充 PII/审计脱敏单元测试与负例 E2E。
- **验收**: 脱敏测试通过；未授权用户无法导出；页面不出现明文 PII。

#### A-06 权限运营体验与 CI 门禁
- **要求**:
  - 新增 `GET /admin/api/v1/permissions/effective`（返回当前用户角色、有效权限、workspace/scope、MFA 状态、step-up 权限清单），权限页展示风险/step-up 标识与有效权限视图。
  - 每个新增控制器端点在 `ControllerAnnotationCoverageTest` / 运行时权限测试中强制 `@RequirePermission`，并增加越权负例（跨租户、跨 Maison、只读角色、外部只读渠道）。
- **验收**: Playwright 权限页用例通过；负例测试全部通过；脚本门禁通过。

### Track B — 微服务架构与系统功能

#### B-01 外部 Spoke 真实 HTTP Transport
- **要求**:
  - 在 `integration-runtime` 新增统一 `SpokeHttpTransport`：解析 `ce.spokes.<key>.endpoint` 与 `credential-ref`（`env:/config:/secret:`）、超时、有限重试（仅幂等方法/显式幂等键）、熔断、trace 传播、操作审计/事件、指标计数；live 且未配置或 `transport-wired=false` 继续 503 fail-closed。
  - 扩展 `SpokeReadinessService`/配置与 Helm values：各 spoke 增加 `transport-wired` 默认 false；`admin-bff`/前端就绪视图展示 transport 状态与遥测（success/failure/latency/circuit）。
  - 提供 mock 外部 API 服务验证真实 HTTP 路径（sandbox 语义），失败/超时/401/5xx 不得伪造成功。
- **验收**: HttpServer/mock 外部 API 测试覆盖成功/超时/重试/熔断/凭据缺失；真实栈开启 live+transport-wired 指向 mock 服务返回真实结果，关闭恢复 fail-closed 或 simulated。

#### B-02 OMS 全链路接入
- **要求**:
  - 新增 OMS 操作服务与端点（受权限与作用域保护，live 走当前绑定 OMS 连接器实例，不允许走 legacy 表）：
    - `POST /api/v1/integrations/oms/handoff`（订单交接，携带行、币种、门店、定制属性、幂等键）
    - `POST /api/v1/integrations/oms/orders/{orderNo}/cancel`（取消）
    - `POST /api/v1/integrations/oms/orders/{orderNo}/modify`（改单）
    - `GET /api/v1/integrations/oms/orders/{orderNo}`（状态/履约查询）
    - `POST /api/v1/integrations/oms/inventory/sync`（库存同步）
    - `POST /api/v1/integrations/oms/preorder`（预订单）
    - 回调验签/幂等入口（复用 callback secret + tenant enforce，支持重放去重）处理 OMS 状态回调并写操作/追踪事实。
  - 真实 HTTP transport 对接 mock OMS server；simulated 路径显式标注 `simulated=true`，live 不可用 fail-closed。
- **验收**: 上述操作对 mock OMS 全链路测试通过（含 409/400/超时/幂等重放/回调验签失败）；Oms effective 界面/接口清单状态更新；单元测试覆盖。

#### B-03 Marketplace 只读同步
- **要求**:
  - 新增同步 worker/服务（受 `ce.integrations.sync.marketplace2.enabled` 默认 false）：从外部 marketplace feed 按游标增量拉取订单，校验幂等键/版本，写入本地只读订单投影/订单表（`sourceSystem=MARKETPLACE_SYNC`，渠道 `tmall`/`marketplace2` 等），全程不回写外部。
  - 记录 checkpoint、上次同步时间、失败原因、陈旧标记；同步失败不删除旧数据；重复同步幂等。
  - Commerce Runtime 提供内部同步入口（仅服务 token/内部鉴权，只允许 marketplace channel/source，不允许 DTC 写入），Admin 订单列表展示只读且禁止确认/取消/支付状态修改（已有策略加强）。
- **验收**: mock marketplace 服务提供增量订单；同步后订单在 commerce/admin-bff 可见且只读，confirm/cancel 返回 403；重复同步不重复建单；游标/陈旧状态可见。

#### B-04 OCP/BTQ 主数据增量同步
- **要求**:
  - 新增主数据同步服务/worker（`ce.integrations.sync.ocp.enabled` 默认 false），从 feed 拉取 domain 数据（product/store/customer/selling_entity/merchant/campaign 等），游标分页、checkpoint 存储、按 `(tenantId, maisonId, domain, sourceId)` 幂等 upsert，写入 `sourceSystem=OCP_BTQ`、版本与 `synced_at`。
  - 过期/失效源数据标记 `stale`/`INVALID`，不得静默保留为最新；租户/Maison 严格分区。
  - 提供 `POST /api/v1/integrations/sync/{key}/run` 与 `GET /api/v1/integrations/sync/status`（权限 `ic:adapter:config`/`ic:adapter:view`）。
- **验收**: mock OCP feed 两次增量同步：更新不重复、旧记录失效标记正确、最近同步时间/来源可查；关闭开关时端点 403，不运行后台任务。

#### B-05 Payment 真实 PSP Transport
- **要求**:
  - `PspLiveGate` 增加 `ce.spokes.psp.transport-wired`（默认 false）；live 且配置齐全+transport-wired=true 放行到真实 HTTP transport，否则继续 fail-closed。
  - 新增 `PspHttpTransport` 在 `payment-service`：支付尝试（create/pay）、按原引用查询、退款、退款查询调用 mock/真实 PSP；支持签名/凭证引用解析、超时、未知结果保持 UNKNOWN 不重复扣款、幂等键。
  - 回调验签保持严格（HMAC/RSA、时间窗、nonce 防重放）；对账服务继续以平台事实为准，导入渠道对账单生成 MATCHED/DISCREPANCY/UNMATCHED 工单；结算事件进入追踪/Outbox。
  - mock PSP 服务验证支付→未知→查询→成功→订单 PAID、退款→查询/部分退款。
- **验收**: 单元测试 + mock PSP 集成（启用 live/wired）全链路通过；默认 simulated 行为不回归；敏感凭证不出现在日志/响应。

#### B-06 DTC 触点统一入口
- **要求**:
  - 新增 DTC 统一入口（`commerce-runtime`，如 `/api/v1/dtc/{channel}/...`）覆盖 `web / mini_program / crc / retail / popup / family`（扩展渠道受 `ce.channels.extended-enabled` 门控，默认关闭时拒绝扩展渠道）。
  - 支持会话/幂等键防重、渠道/门店/销售主体作用域校验、统一购物篮→部分结账→报价→订单→支付意图摘要；外部 marketplace 渠道拒绝 DTC 写入口。
  - 使用服务/客户身份校验，禁止客户端伪造租户/渠道；提供 mock 渠道客户端验证脚本。
- **验收**: 对 mock 数据全链路 API 测试通过（web + 扩展渠道开关两态、跨租户/非法渠道拒绝、幂等重放）；与 Admin 销售工作区数据一致。

#### B-07 CRM 身份与反欺诈真实门控
- **要求**:
  - 新增 CRM 身份校验调用（`POST /api/v1/integrations/crm/identity-verify`），live 模式下通过 SpokeHttpTransport 调 mock CRM；失败/超时/未配置 fail-closed，simulated 明确标记。
  - 反欺诈 real provider 支持 live endpoint/credential-ref 与 controlled mock 服务；任何非 2xx/超时/畸形/不可用返回 `RPC_ERROR` 不接受订单，不默认 PASS；`ce.spokes.antifraud.mode=live` 缺配置 fail-closed。
  - 补充负例：live 未配置、无凭证、mock 返回 REVIEW/REJECT/TIMEOUT/500。
- **验收**: 对 mock CRM/风控服务测试通过；订单 acceptance 对 REVIEW/RPC_ERROR 不进入可支付状态。

#### B-08 Notification Provider Transport
- **要求**:
  - `NotificationService` 在 `enabled` + endpoint 配置后，若 `transport-wired=true` 调用 provider HTTP（模板变量渲染、签名/凭证、超时、重试）；成功（2xx 且 providerReference）才标记 `SENT`，失败标 `FAILED` 并记录失败原因；保留 `PENDING` 语义用于未接线/待重试。
  - 增加模板与 consent/preference 表/端点（幂等迁移 V10），拒绝未同意渠道；增加重试端点与失败列表；不伪造 SENT。
  - Mock provider 服务验证 email/SMS/wechat 三类发送、失败重试与模板渲染。
- **验收**: 单元+集成/mock provider 测试通过；默认关闭 403；原有 `PENDING` 测试保持通过（可调整到 transport-wired false 分支）。

#### B-09 Carrier / Fapiao / Documents
- **要求**:
  - Carrier 端点：地址校验、取件预约、轨迹查询、Webhook 验签/幂等（受 carrier spoke gate 与权限）；mock carrier 服务成功/失败/超时测试。
  - Fapiao：OMS 透传开票调用（`POST /api/v1/integrations/oms/fapiao`）与现有 fapiao-service 只读查询保持；provider 失败不伪造已开票；发票状态只读查询页面保持。
  - Documents/retail-document 核对已有状态/下载能力缺失说明并补齐最小只读查询/归档标注（不复活 retired 服务）。
- **验收**: mock carrier/fapiao API 测试通过；接口清单状态如实更新；只读发票页面回归通过。

#### B-10 Product Customization 透传
- **要求**:
  - 报价/订单行定制属性进入 OMS handoff payload（包含 contentHash 与行级属性），字段校验/长度/白名单沿用 `CustomizationService`；开关关闭时拒绝定制传入。
  - 订单、追踪、OMS 请求均保留定制属性回显；mock OMS 断言收到定制字段。
- **验收**: 单元+集成测试通过；定制开关开/关两态；无定制订单 payload 不受影响。

#### B-11 Social Login
- **要求**:
  - 管理运行时新增 `ce.identity.social-login.enabled`（默认 false）下的 OIDC broker 配置就绪/授权 URL 构建/回调 code 交换校验端点（可指向 mock IdP），校验 state/nonce/PKCE，生成审计事件；不伪造登录成功。
- **验收**: mock IdP 配置/授权/回调/拒绝无效 state 测试通过；disabled 403；配置缺失 503 fail-closed。

#### B-12 事件一致性与运维
- **要求**:
  - 确认 Outbox/Inbox/DLQ 机制并补充运营查询：待处理 outbox oldest age、inbox pending、dead letter 列表/重试（尽可能复用现有指标与端点），在 Admin 改造总览展示真实数据；无 Rabbit 环境不伪造数据。
  - 对幂等消费/乱序/重试/DLQ 补测试或已有测试复核；对账差异工单可在改造总览/对账页查询。
- **验收**: 单元/集成测试通过；事件健康字段在就绪总览可见；不可用状态明确 null/DOWN。

### Track C — 治理、可观测、部署与页面

#### C-01 治理一致性门禁
- **要求**:
  - 新增 `scripts/check_transformation_governance.py` 纳入 harness：校验 Helm 所有新开关默认 false/非 live、`contracts/dependencies.yaml` active/embedded/conditional lifecycle 合法、Istio 策略与 mesh-operations 注册一致（对已有已知缺口只做精确规则，不静默忽略）、新配置键在 runtime yml 与 Helm 同步。
  - 服务目录/依赖图元数据同步（新增端点/外部依赖写入 `dependencies.yaml` 与 `mesh-operations.yaml` 时保持相关文件一致；生成器若本身有历史问题以定向校验为准并记录）。
- **验收**: 脚本通过；故意改错开关默认/生命周期可被捕获。

#### C-02 Spoke 遥测与告警
- **要求**:
  - Spoke/同步/PSP transport 输出 Micrometer 计数器/计时器（success/failure/retry/circuit open/latency）与 `/api/v1/integrations/spokes/telemetry`；就绪视图/总览展示真实遥测。
  - 更新 SLO 规则/告警文档或 Grafana dashboard 增加 spoke 失败/熔断/同步陈旧条目（如适用）。
- **验收**: 单元测试验证计数；真实栈 mock 调用后遥测数值增加；总览 UI 显示。

#### C-03 Admin Console 改造验收总览与权限体验
- **要求**:
  - Admin BFF 新增 `GET /admin/api/v1/platform/transformation-readiness`（聚合 spokes 遥测/就绪、同步状态、模块开关、权限目录摘要、事件 DLQ 状态、PSP/通知/社交/MyAccess 开关；权限 `dc:infra:view` 或 `ic:adapter:view`/`sc:config:view`），缺失依赖返回 null/明确不可用，不伪造。
  - Admin Console 新增「改造验收 / Platform Readiness」页面（放在运维监控或系统管理，遵循现有视觉与 i18n 中英 parity、无重复横幅、响应式）；权限页新增有效权限/风险标识展示。
  - 所有新文案 zh/en、路由、导航权限、mock API、component tests、Playwright spec。
- **验收**: `npm run verify` 通过；新增 Playwright 用例通过；真实 H2 栈 smoke 新增步骤通过；1440 截图无横向溢出。

#### C-04 运行演练与退场
- **要求**:
  - 复核/更新本地演练脚本或验证步骤：事件总线/Outbox/Inbox 冒烟、密钥/凭证引用检查、mock 外部 API 故障注入（超时/5xx/401）、服务目录与 Helm 渲染静态校验（本地无集群可执行 `helm template` 若 helm 可用，否则 YAML 断言）；不伪造演练结论。
  - legacy 服务/BFF 归档清单核对与文档状态更新（不删除已退役源码/测试）。
- **验收**: 演练脚本/检查通过并在执行文档记录真实结果；无集群项明确标注本地静态验证范围。

### Track D — 验证基础设施

#### D-01 Mock 外部 API 服务
- **要求**: 新增 `scripts/mock-external-services.mjs`（或 `.py`）单进程/多端口提供：OMS、CRM、OCP/BTQ feed、Carrier、Fapiao、Marketplace2 feed、PSP、Notification provider、Social IdP、Risk；支持健康检查、成功/失败/超时/401/5xx/未知结果注入、请求记录查询、回调触发；所有响应可预测，便于单元/集成/E2E/真栈验证复用。
- **验收**: 脚本启动后健康检查通过；与各 runtime transport 集成测试通过；可重复运行、无外部网络依赖。

#### D-02 自动化验收
- **要求**:
  - 新增/扩展自动化验证脚本（如 `scripts/verify-transformation.mjs`）启动 mock 外部服务并针对本地真栈依次验证：权限 step-up/负例、权限有效视图、Spoke OMS 全链路（handoff/cancel/status/inventory/preorder/fapiao/customization）、Marketplace 只读同步、OCP 同步、CRM/风控、PSP 支付/退款/对账、Notification、Carrier、Social Login、MyAccess SCIM、Outbox/Inbox 状态；输出 PASS/FAIL 清单，任一失败退出非零。
  - Playwright：新增改造总览/权限有效视图用例并运行全量；真栈 `run-ui-smoke.mjs` 增加总览/权限步骤并保持 13+ 步 PASS。
  - 单元测试：所有新增服务/控制器/配置类 JUnit 测试；`./mvnw clean compile -Dmaven.test.skip=true`、`make harness-check`、受影响模块全量测试、`npm run verify`、全量 Playwright、真栈 smoke 均须通过。
- **验收**: 全部命令 PASS，执行文档记录命令、结果与环境参数；未完成项不得标记完成。

## 3. 实施顺序与批次

1. **Batch 0**：基线标签、方案文档、执行清单。
2. **Batch 1（权限与零信任）**：A-01 → A-02 → A-03 → A-04 → A-05 → A-06。
3. **Batch 2（外部接入与主链路）**：D-01 mock 外部服务 → B-01 transport → B-02/B-07/B-09/B-10 → B-03/B-04 → B-05 → B-06。
4. **Batch 3（业务 Spoke 与一致性）**：B-08 → B-11 → B-12。
5. **Batch 4（治理/观测/UI）**：C-01 → C-02 → C-03 → C-04。
6. **Batch 5（总验收）**：D-02 全量验证、文档收尾、DECISIONS 记录、commit/push。

每个工作项完成后在执行清单勾选并附验证证据；未通过验证不得进入完成状态。

## 4. 统一验收命令（每个批次至少执行相关子集，最终全量）

```bash
export JAVA_HOME="$PWD/.jdks/jdk-17.0.14+7/Contents/Home"
./mvnw clean compile -Dmaven.test.skip=true
make harness-check
cd admin-console && npm run verify
npx playwright test
npm run smoke:ui
node scripts/verify-transformation.mjs   # 新增，针对本地真栈 + mock 外部服务
```

## 5. 回滚策略

- 所有新 transport/同步/通知/PSP/社交/SCIM 能力默认开关关闭（Helm 与本机默认 false）；关闭后回到已有 simulated/disabled/fail-closed 语义。
- 新增端点未授权返回 403/503，不改变既有端点行为；新增数据库对象使用幂等迁移，回滚只需关闭开关或 revert 提交。
- 每批次独立提交并推送，保证可单提交回滚；DECISIONS/执行文档随提交记录。
