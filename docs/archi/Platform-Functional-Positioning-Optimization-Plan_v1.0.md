# 平台功能定位对齐优化计划书 v1.0

- **文档版本**：v1.0
- **编制日期**：2026-12-19
- **依据**：
  - `main:docs/development/README.md`（2026-12-19 main 执行版，`819859ff`）
  - `main:docs/development/VERSION-S.md`
  - `main:docs/development/EXECUTION.md`
  - `main:docs/development/UX.md`
  - `main:docs/development/version-s/{CORE,PLATFORM,GOVERNANCE,FRONTEND}.md`
  - `main:docs/development/p0-tasks.json`（32 项 P0 台账）
  - 当前工作区已完成的安全/租户/回调/政策发布底座与 `docs/archi/Platform-Functional-Positioning-Optimization-Analysis_v1.0.md`
- **性质**：本文件是**新增优化计划**，不修改任何既有计划文件；Version S 的 P0 / VS / S-AC 仍是统一验收台账，本计划书用于把“平台功能定位 → 当前缺口 → 具体任务 → 验收证据”展开为可执行排期。
- **核心原则**：CE 负责中国区多 Maison 无头电商中台的业务决策与协调；OMS 负责分配/路由/履约，SAP 保留企业记录；Group 管技术与资源边界、Maison 管授权内商业规则；所有外部主数据只读、非生产模拟必须显式标识、未知不得假成功、模拟/草稿不得产生交易副作用。

---

## 1. 优化目标与成功标准

### 1.1 总体目标

在保持已完成的 JWT/验签、租户作用域、回调安全、政策发布骨架、外部对接准备等能力不回归的前提下，补齐 Version S 要求的业务能力，使平台从“可展示/有骨架”升级为“真实业务可操作、权威决策可解释、隔离可证明、故障可恢复、证据可复验”。

### 1.2 必须达成的阶段目标

| 时间节点 | 目标 | 可量化出口 |
|---|---|---|
| **2026-12-20** | 授权工作区切换、隔离、退出及迟到响应 | 两个工作空间由服务端授权；切换 workspace 无缓存/请求/表单残留；跨范围直访/迟到响应被拒绝或丢弃 |
| **2026-12-22** | 合成数据 + 购物篮选行与部分结账 | 幂等初始化两 Maison/三渠道/门店/客户/商品/价格来源/OMS A/B；主篮与结账行可追溯，并发不重耗数量 |
| **2026-12-25** | 注册客户选行→报价→下单→重试/回读 | 金额篡改无效、过期报价保留篮、同键重试返回原单、失败不假成功 |
| **2026-12-28** | 治理/支付/追踪/OMS 故障联调 | 草稿与线上隔离、自批拒绝、独立审批/激活/回滚；受控 PSP 与双 OMS 故障分支可区分；追踪可按原引用回查 |
| **2026-12-30** | 前端完整稳定 | 中英文、1440/1366/1280/1024px、核心流程可操作、无阻断/严重缺陷；逐页区分实联/组件/未执行证据 |
| **2026-12-31～2027-01-04** | 完整 Version S | 同一最终 main SHA 连续三轮通过 S-AC01～12；记录初始化、SHA、断言、测试数、限制、待人工验收项 |

### 1.3 成功判定（不只“编译通过”）

1. **业务可操作**：真实浏览器可在无手改数据库/无 UI fixture 的前提下完成 S-AC01～12 的 CE 主路径。
2. **权威决策**：价格、政策资格/限额、允许动作、可售结论、支付意图均由后端提供，前端不可伪造。
3. **隔离可证明**：同线程 A→B→无身份、跨租户直访、缓存/搜索/导出/异步/事件/迟到响应均有负例与真实设施证据。
4. **故障不假成功**：明确拒绝、超时、不可用、未知、鉴权/配置错误有独立分支、持久化证据和恢复入口。
5. **可追溯**：按原交易引用可关联报价、规则/政策版本、连接器调用、支付尝试、订单状态与结果，且后端脱敏。
6. **工程可复验**：干净环境编译、真实 MySQL/RabbitMQ 集成、前端构建/类型/E2E/可访问性、契约/安全门禁、部署清单和三轮验收证据齐全。

---

## 2. 范围与边界

### 2.1 本次优化范围（S0 必交 + S1 视余量）

- 两个工作空间（Group / Maison）授权、能力授予与数据范围隔离；
- 购物篮/拆分结账/可信报价/唯一订单/幂等/outbox/inbox；
- 配置多维模型、Group 硬约束、Maison 政策、审批/发布/回滚/运行时快照、政策决策点 PDP、模拟/比较；
- 连接器治理、双 OMS 标准查询与模拟边界、库存可售投影；
- 支付意图绑定、受控 PSP 模拟、回调收敛、UNKNOWN 处理、结算事件；
- 连续性 FailureFact、允许动作、待确认申请、恢复与追踪；
- Admin Console 两套信息架构、真实 API、状态齐全、双语、四视口、WCAG 2.2 AA；
- 业务可观测性、审计/SIEM、部署最小权限与 S-AC 验收自动化。

### 2.2 不在本计划范围（明确延后，不投入/不宣称完成）

- **M 阶段**：P0-23（退款额度/非实时支付闭环）、P0-26（共享风险额度与限额新增接单）、P0-27（自动恢复/自动核销）、P0-29（完整异常运营）；
- 已批准的延后五类：Developer Portal 非核心扩展、非核心列表翻新、批量操作/复制配置、高级政策编辑与复杂模拟、额外 Adapter 与外部系统扩展；
- OMS 的分配、路由、实物履约、验货；SAP ERP/EWM/FICO 企业记录；真实客户数据/生产环境发布；
- 真实外部系统（真实 HQ IAM/主数据迁移、真实全量 PSP、真实开票/财务闭环等）的客户实施项；本计划只准备可切换的对接契约/代码/配置与本地模拟验证。

### 2.3 工作假设与约束

- 非生产环境仅使用合成数据/明确标记的外部模拟，不写真实客户数据或生产凭据。
- 延用 D-01～14 原则；冲突需记录 `docs/development/DECISIONS.md`，重大变更交 Tech Lead/产品负责人裁决。
- 代码改动保留既有测试、增量迁移幂等、风险特性默认关闭（`@ConditionalOnProperty` 默认 false）、每次大改前打标签。
- 不修改既有计划文档；本计划及后续版本以新文件管理。

---

## 3. 现状基线与可复用资产

| 能力 | 已完成/已有基础（不重复建设） | 仍需优化 |
|---|---|---|
| 身份/入口安全 | `JwtVerifier`（JWKS RSA/EC + 本地 HS256、iss/aud/exp/tenant/MFA/吊销）；commerce/admin-bff 接入；网关签名 Header 校验；开发登录限 profile | 全部入口（legacy/BFF/gRPC/网关）统一；真实 IdP 切换；工作空间/能力授权；撤销与审计闭环 |
| 租户隔离底座 | `TransactionScopeContext`、`OwnershipEnforcementFilter`（off/observe/enforce）、`TenantQuotaFilter`、ownership 旁表、Outbox 事实提供者、Inbox 租户校验 | 旧服务读写/缓存/ES/导出/异步/定时任务全链路强制；查询/聚合/写入默认拒绝；PII 后端脱敏 |
| 交易骨架 | `CommerceOrderAcceptanceService`（订单/行项/ownership/回执/Outbox 同事务）、租户级幂等回执、CartService 基础拆分 | 报价服务、客户端价格不可信、订单状态机与风险/审核、旧入口双写收敛、扣库存/放弃/补偿边界 |
| 政策发布 | `PolicyReleaseService` + Controller + 签名/哈希/SoD/激活/回滚/验证 + 运行时验证器 | 多维配置模型、PDP 决策/模拟/比较、actor 取自身份、运行时快照分发与交易固定版本、配置 UI 接真实接口 |
| 支付/集成 | 回调 HMAC+RSA 验签、防重放、收据去重、内部 token、Baison 回调、OMS 适配器聚合 | 支付意图绑定 quote/order、尝试账本/UNKNOWN 查询、PSP 模拟闭环、结算事件、连接器实例/品牌绑定/双 OMS 标准语义 |
| 外部对接准备 | Vault KV v2 客户端、SIEM forwarder、Kong 配置模板、RabbitMQ ACL definitions、Postman/mock 脚本 | 真实环境凭据/证书切换、mTLS/SIEM 告警、每租户队列配额、生产验收 |
| 前端 | ConsoleLayout/主题/i18n/API client/部分业务组件、Playwright/组件测试基础 | 两套工作空间导航/真实 API/去 Demo/状态机/视觉 token/完整词条/可访问性/四视口与真实 E2E |
| 工程/部署 | 四 runtime 可打包/启动、迁移 owner 拆分、Istio/Helm/Compose 安全配置、H2 本地启动脚本 | 真实 MySQL/RabbitMQ/Helm 验证、CI 有效门禁、ServiceAccount/最小权限、容量/HPA/DR、安全扫描不跳过 |

---

## 4. 优化工作包总览

| 工作流 | 名称 | 主责 | 关键交付 | 估算（人日） |
|---|---|---|---|---|
| **WS-0** | 工程基线、契约与合成数据 | Platform + Core | 有效 CI、迁移台账、契约校验、合成数据、配置/开关 | 8～12 |
| **WS-1** | 身份、工作空间、能力授权与隔离 | Governance + Frontend | Workspace/能力 API、数据范围/脱敏、会话/切换、网关安全 | 16～24 |
| **WS-2** | 购物篮、报价、唯一订单与销售界面 | Platform + Frontend | 拆分并发修复、QuoteService、订单单写、销售页真实联调 | 14～20 |
| **WS-3** | 配置治理、政策决策与审批发布 | Governance + Frontend | 多维配置、Group 硬约束、PDP/模拟/比较、发布快照、政策 UI | 16～24 |
| **WS-4** | 连接器、双 OMS 与库存可售投影 | Platform + Frontend | Connector 实例/绑定、故障分类、OMS A/B、库存投影、Integration UI | 10～16 |
| **WS-5** | 支付意图、受控 PSP 与状态收敛 | Platform | 支付意图/attempt、UNKNOWN 查询、模拟 PSP、结算事件、测试 | 10～14 |
| **WS-6** | 业务连续性与恢复 | Platform + Governance + Frontend | FailureFact/决策、待确认申请、恢复/重查、S-AC11 | 9～14 |
| **WS-7** | 交易追踪、可观测与安全运营 | Governance + Platform | 业务时间线 API、Trace UI、指标/告警、审计/SIEM | 9～14 |
| **WS-8** | Admin Console 信息架构与体验 | Frontend + Governance | 两套导航、token/视觉、去 Demo、状态、i18n、A11y/视口 E2E | 14～22 |
| **WS-9** | 部署、权限、数据与最终验收 | Platform + Core | 五角色/Helm/DB 权限、容量/恢复、S-AC 自动化三轮验收 | 9～14 |
| **合计（粗估）** | | 3～4 角色并行 | 不含真实外部系统采购/客户联调 | 约 115～174 人日 |

> 估算为初稿，需按 Version S 现有归属和实际 PR 冲突再校准；核心路径先交付，非关键增强按 S1 处理。

---

## 5. 各工作流详细任务

### WS-0 工程基线、契约与合成数据

| 任务 ID | 目标与实施内容 | 当前证据/文件入口 | 产出与验收 | 依赖 | 主责 |
|---|---|---|---|---|---|
| OPT-00-01 | **有效 CI 门禁与干净构建**：补齐干净环境 Maven build、真实 MySQL/RabbitMQ 集成、前端 type/build/vitest/Playwright、OpenAPI/Spectral、64 个事件 Schema、安全扫描；扫描器缺失/跳过必须显式登记风险而非静默通过 | `.github/workflows/ci.yml`、`Makefile`、`scripts/ce_harness.py`、`scripts/scan_*.py` | 同类 PR 命中相应门禁；反例能因错误 schema/重复迁移/类型错误/假通过失败；30% 覆盖率保持 | 无 | P |
| OPT-00-02 | **统一迁移台账与真实 MySQL 验证**：梳理 legacy 服务与 runtime owner 迁移重复（V1/V2/V3 差异）、canonical manifest、未知历史拒绝、空库/升级/重启/升级前后行数金额一致；移除 Compose 中 `ddl-auto=update`/绕过 Flyway 的本地非生产配置进入生产路径 | `platform/common-persistence/.../flyway/*`、`deploy/db-migrations/**`、`deploy/docker-compose*.yml` | `P0-01` AC1～3 真实 MySQL 证据；migration harness；schema validation 启动 | OPT-00-01 | P |
| OPT-00-03 | **契约与事件清单收口**：OpenAPI/Proto/CloudEvents 64 schema 与消费者对齐；Outbox/Inbox 事件具备稳定 eventId、tenant、source、release、trace、correlation；事件 schema 校验与消费者正反例 | `contracts/**`、`platform/common-event/**` | 契约检查 0 差异；Outbox/Inbox 真实 broker 重投、乱序、类型不符隔离证据 | OPT-00-01 | P |
| OPT-00-04 | **合成数据初始化/清理（VS-05）**：幂等可重复初始化两个 Maison、三渠道、每品牌至少一店、注册/VIC 客户、商品/价格来源、销售主体、商户、货权、OMS A/B、受控 PSP；支持 `--reset`；非生产标记强制；不写真实客户/生产凭据 | 新增脚本/管理接口；`services/admin-bff-service/.../DataSeeder.java` 需拆分出权威初始化 | 两次初始化结果一致、不重复造数；无硬编码页面数据；验收记录可引用固定 seed 版本 | OPT-00-02 | F + P + G |
| OPT-00-05 | **特性开关、环境与回滚基线**：统一开关命名/默认关闭/观察-告警-拦截流程；dev/sit/uat/staging/prod 配置隔离；变更前 tag、回滚脚本、DECISIONS 记录 | 各 runtime yml、`deploy/.env.example`、`docs/development/DECISIONS.md` | 高风险开关默认关闭，启用/回滚手册；无生产默认基础凭据 | 无 | P + O |

**WS-0 退出标准**：CI 门禁实际执行而非跳过；空库/升级真实 MySQL 通过；64 事件 Schema 校验通过；合成数据可重复初始化并支撑 VS-05；特性开关/回滚可验证。

---

### WS-1 身份、工作空间、能力授权与隔离

| 任务 ID | 目标与实施内容 | 当前证据/文件入口 | 产出与验收 | 依赖 | 主责 |
|---|---|---|---|---|---|
| OPT-10-01 | **全入口统一身份与服务身份**：将 JWT 验签/声明校验统一到 gateway/BFF/legacy/gRPC；服务 token 绑定用途、audience、scope、有效期；令牌吊销/停用；测试 IdP 与生产隔离 | `platform/common-security/.../JwtVerifier.java`、各 service security、`services/auth-forwarder-service/.../TokenValidator.java` | 伪造/过期/错误受众/无身份/错误服务凭据/撤销全部拒绝；真实 Keycloak JWKS 切换演练 | OPT-00-01 | G |
| OPT-10-02 | **工作空间/成员/角色/能力模型**：新增 Workspace（Group/Maison）、Membership、RoleAssignment、CapabilityGrant、ScopeAssignment；提供 `GET /workspaces`、`POST /session/workspace`、刷新/退出 API；Group 默认不含 Maison 交易详情；返回 allowedActions/市场/环境 | 新 migration + service/controller；`admin-console/src/contexts/ConsoleContext.tsx`、`components/layout/*` | 登录返回授权工作空间；切换工作空间由后端校验；受限直达路由/API 均拒绝；Group 不返回商业明细 | OPT-10-01 | G + P |
| OPT-10-03 | **能力授予与渠道/门店启用**：Group 共享能力目录与资源边界 → Maison 启用 → channel type/instance/boutique 有效；只公开已接通入口；Group 无默认品牌交易访问权；服务端拒绝越权启用/覆盖 | `services/configuration-service/**` 新增能力目录/授权表；前端 `CapabilityMatrix` 接真实 API | S-AC02/S-AC03 后端拒绝证据；三渠道来源/原因/版本可解释 | OPT-10-02, OPT-30-01 | G + F |
| OPT-10-04 | **数据范围强制与 PII 后端脱敏**：统一 `ScopeResolver`/repository 拦截，把 tenant/Maison/market/sellingEntity 落到 legacy + runtime 的查询/分页/聚合/写入/缓存 key/ES/对象存储/导出/异步/定时/Saga；后端脱敏与字段权限；Group 技术视图无交易 PII | `OwnershipEnforcementFilter`、`TransactionScopeContext`、legacy controllers/repositories/caches、`admin-bff` ABAC/Audit、`common-web` | 同线程 A→B→无身份→A；同号数据跨范围直访、缓存、搜索、导出、异步、迟到响应无串读；S-AC01 证据 | OPT-10-02 | G + P |
| OPT-10-05 | **前端会话/工作区切换与迟到响应**：ConsoleContext 由服务端授权驱动；切换 workspace 取消进行中请求、清理 React Query/缓存/选择/未保存编辑；请求带 workspace 代际，迟到响应丢弃；区分 401（重登）与 403（权限不足）；移除生产 dev 登录 fallback | `admin-console/src/contexts/ConsoleContext.tsx`、`services/api.ts`、`pages/Login.tsx`、`App.tsx` | 两工作空间切换/退出/迟到响应 Playwright；刷新保持有效会话；403 不误登出；生产构建不含本地 token 伪造 | OPT-10-02 | F |
| OPT-10-06 | **入口/网关安全实装**：Kong/WAF/私有边缘路由、TLS、按租户/接口限流、移除伪造身份头、网关签名 Header 注入、admin 路由仅私有可达；目标环境联调 | `deploy/kong/kong.yml`、`GatewayHeaderSigner`、Istio/Helm、`scripts/sign-gateway-headers.py` | 网关签名头验证、缺少/伪造头 401、管理入口公网不可达；WAF/限流真实环境验证 | OPT-00-05 | O + P |

**WS-1 退出标准**：服务端工作空间/能力授权闭环；429/401/403/切换/迟到响应自动化；legacy+runtime 全链路租户隔离负例通过；Group 无默认商业数据权限；生产无 dev token fallback。

---

### WS-2 购物篮、报价、唯一订单与销售界面

| 任务 ID | 目标与实施内容 | 当前证据/文件入口 | 产出与验收 | 依赖 | 主责 |
|---|---|---|---|---|---|
| OPT-20-01 | **购物篮拆分/部分结账正确性**：为 `splitCheckout` 补归属/客户/门店校验、幂等键、行级锁或乐观版本、主篮/结账行双向引用、行状态/引用、并发不重耗数量、失败原子回滚、Guest 边界、VAS 保留 | `services/cart-service/.../CartService.java`、`CartController.java`、相关 migration/测试 | P0-11/S-AC07 真实 MySQL 证据：多行部分结账、余量核对、并发冲突、回滚 | OPT-10-04 | P |
| OPT-20-02 | **可信报价服务**：新增 Quote 聚合/契约/API：绑定 SKU/数量/币种/客户/渠道/门店/销售主体/市场、价格来源与快照、税费/运费/优惠明细（可用预定义提供方或明确占位规则但不可客户端定价）、有效期、哈希；支持过期重报价 | 新增 `QuoteService`/contracts/openapi、cart/order 集成；价格来源接口需可追溯 | 篡改金额无效；过期保留购物篮并重新报价；报价快照字段完整可回读 | OPT-20-01, OPT-30-01 | P |
| OPT-20-03 | **唯一订单写入/状态机/幂等**：下单只消费 `quoteId + commandKey`；校验报价哈希/有效期/金额/币种/主体；同事务写订单/行项/ownership/幂等回执/Outbox；状态机覆盖 DRAFT→PAID/CANCELLED 等及 REVIEW/REJECT/RPC 失败持久化；支持原订单号回读、跨 HTTP/gRPC 同键重放；禁止客户端直接价格建单 | `apps/commerce-runtime/.../acceptance/CommerceOrderAcceptanceService.java`、`CheckoutOrderEndpoint.java`、`services/order-service/**` | 100 并发同键仅一单；异内容冲突；不同 tenant 独立；提交后崩溃可回放；S-AC08；原单号回读 | OPT-20-02, OPT-00-03 | P |
| OPT-20-04 | **旧写入口收敛与双写治理**：盘点活跃消费者；旧 order-service/admin-bff 写路径迁移到权威入口或通过受控兼容层转发并具备相同鉴权/幂等/归属；删除 Admin BFF 本地造成功订单路径 | `OrderController`、`admin-bff AdminController`、contracts/openapi、`docs/development/DECISIONS.md` | P0-13 S 切片：单一权威写入；旧入口回归；跨应用写库拒绝；契约兼容测试通过 | OPT-20-03 | P + G |
| OPT-20-05 | **最小销售工作区/交易页真实联调（VS-08/FE）**：选客户/商品、改数量、选行/部分结账、报价、创建订单、刷新/重试/原单回读；展示真实 Basket/Quote/Order ID、金额、允许操作；展示加载/受限/失败/过期/待确认/重试态；禁止用组件样本冒充实联 | `admin-console/src/pages/**` 交易相关页面、`services/api.ts`、Playwright | 浏览器主路径实联证据（中英文、四视口）；重复提交只一单；篡改/过期不可下单；失败不假成功 | OPT-20-01～04, OPT-10-05, OPT-80-01 | F + P |

**WS-2 退出标准**：选行→部分结账→报价→下单→刷新/重试/回读全链路真实浏览器通过；金额/报价/幂等/并发/回滚均有正反例；旧写入口不再绕过。

---

### WS-3 配置治理、政策决策与审批发布

| 任务 ID | 目标与实施内容 | 当前证据/文件入口 | 产出与验收 | 依赖 | 主责 |
|---|---|---|---|---|---|
| OPT-30-01 | **多维配置领域模型**：显式模型 `tenant/Maison/market/channelType/channelInstance/boutique/customerType/sellingEntity`；配置定义/继承/锁定/覆盖/关闭及来源/原因；Group 技术/安全/资源硬约束与 Maison 授权范围校验；外部主数据只读；收敛 `ConfigurationService.findAll()/save()` 绕过接口 | `services/configuration-service/**`、migration、contracts/openapi；`ConfigEntry` 模型升级 | 两品牌三渠道实际值及来源/锁定/覆盖原因；越权覆盖/外部主数据写入/未授权启用后端拒绝；S-AC02/03 | OPT-10-03 | G |
| OPT-30-02 | **审批/发布/回滚/运行时快照闭环**：审批绑定内容哈希与基线版本、独立审批、冲突并发唯一结果、actor 取自身份上下文；Prepare/Activate 幂等与竞争唯一成功；不可变 release manifest/signature；运行时拉取/固定 policy 版本、管理离线按有效快照/过期/撤销执行；回滚生成新版本 | 已存在 `PolicyReleaseService`/`PolicyReleaseController`/`PolicySnapshotVerifier`；扩展审批集成、运行时分发、离线验证 | 草稿不影响线上；自批经 UI/HTTP/gRPC 拒绝；准备就绪才激活；旧交易保留旧版本；回滚生成新发布；管理离线交易安全；S-AC04/05/06 | OPT-30-01, OPT-10-02 | G + P |
| OPT-30-03 | **政策决策引擎 PDP**：提供只读决策 API，输入品牌/渠道实例/客户类型/金额/币种/门店/销售主体/时间等，输出资格、限额、商户约束、命中规则/来源/政策版本/原因/拒绝分支；按金额区间与冲突规则确定性结果；开放直购/协助销售等实际获准能力；不产生交易副作用 | 新增 `PolicyDecisionService`/controller/contracts；关联 `PolicyRelease` 快照；支付资格接入 Payment | 同输入确定性；金额边界/冲突负例；可解释命中政策及来源；发布无需重部署；S-AC03/04/05；P0-21 前置 | OPT-30-02 | G |
| OPT-30-04 | **草稿/正式比较与政策模拟（FE-05）**：后端比较 API 返回当前 vs 草稿/渠道差异、无副作用模拟；前端替换 `PolicySimulatorPage.tsx` 本地 `simulatePolicy`，完整提交/独立审批/准备/激活/刷新/回滚 UI 联调（FE-01B/05） | `admin-console/src/pages/policy/PolicySimulatorPage.tsx`、`components/business/policy/*`、`services/api.ts`、新增 API | 浏览器对比渠道/正式/草稿；模拟不建单/不锁库/不扣款；实际完成提交、独立审批、激活、刷新、回滚；自批 UI/API 均拒；S-AC04/05/06 | OPT-30-02, OPT-30-03, OPT-80-03 | F + G |
| OPT-30-05 | **交易固定政策版本与事实记录**：Quote/Order/Payment/Connector 记录 policyReleaseId、命中规则、决策原因与事实；交易回读/追踪可关联；回滚不改历史订单/资金事实 | commerce/payment/integration 运行时、Outbox/Inbox 事件字段、追踪 API | 交易可按原引用追溯规则/版本/决策；回滚后旧交易保持原政策；S-AC06 后半 | OPT-30-03, OPT-70-01 | P + G |
| OPT-30-06 | **配置治理 UI/唯一编辑入口**：政策编辑、作用域/继承/锁定原因、版本差异、保存草稿/校验/模拟/提交审批/准备/激活/回滚分离；一个配置仅一个主要编辑入口，其他页展示实际值/来源/版本并跳转；禁止本地开关伪造生效 | `admin-console/src/pages/sc`、`pages/workspace/CapabilityMatrix`、`policy` 页面 | 对照 UX 规范；所有入口展示服务端真实状态/版本/来源；无本地伪造生效；P0-18/VS-22 | OPT-30-01, OPT-30-04 | F |

**WS-3 退出标准**：PDP+SAC02～06 自动化；发布/离线/回滚安全；政策 UI 真实 API，无本地模拟/硬编码。

---

### WS-4 连接器、双 OMS 与库存可售投影

| 任务 ID | 目标与实施内容 | 当前证据/文件入口 | 产出与验收 | 依赖 | 主责 |
|---|---|---|---|---|---|
| OPT-40-01 | **连接器治理模型与 API**：ConnectorDefinition、ConnectorInstance（环境/端点/凭据引用/Vault）、MaisonConnectorBinding、OperationBinding；区分已批准连接器/环境连接/业务操作；仅非生产可装载模拟、生产拒绝模拟器；Payment 独占 PSP | `platform/common-persistence` 新迁移、`apps/integration-runtime`、`adapters/adapter-framework`、contracts | 按品牌绑定/切换 OMS A/B；越权连接/生产模拟被拒；凭据仅引用非明文；S-AC10 前置 | OPT-00-04, OPT-00-05 | P |
| OPT-40-02 | **适配器类型化结果与故障分类**：统一结果对象（成功/明确拒绝/超时/不可用/鉴权失败/未配置/未知），携带来源/时间/版本/有效期/模拟标识；每连接器独立超时/重试/并发/checkpoint；慢连接隔离；禁止异常吞掉返回成功 | `adapters/adapter-framework/**`、`CallbackHandler`、Integration Runtime | 拒绝/超时/鉴权/未知/未配置可区分；慢连接不拖垮其他；故障分类供 VS-15/17 使用 | OPT-40-01 | P |
| OPT-40-03 | **双 OMS 标准查询与语义映射**：OMS A/B 标准库存/订单状态查询，映射版本/来源保留；同 SKU 不同货权/节点隔离；标准 Available/Out of Stock/Timeout/Unavailable/配置错误/恢复；模拟在正式外部调用边界生效并落记录 | `adapters/oms-*`、`contracts/adapters/mappings/*`、Integration Runtime | S-AC10：切换授权 OMS 查询真实调用、统一结构、来源/版本、模拟标识；无假成功 | OPT-40-01, OPT-40-02 | P |
| OPT-40-04 | **库存可售投影与无承诺规则**：缓存减少安全库存、来源/年龄/版本/时效明确；不依赖未授权独占额度；不承诺库存；输出给连续性决策（不启用 P0-26 风险限额） | inventory-service/Integration Runtime/Redis/API | 可售投影有来源/时间/版本；无排他分配不承诺；超时/缺货交给 WS-6；S-AC11 输入 | OPT-40-03 | P |
| OPT-40-05 | **Integration Hub 页面真实化（FE-04）**：替换 `IntegrationLandscapePage.tsx` 的 `demoIntegrations`；连接状态/详情/故障定位来自真实服务；按品牌切换来源同步；模拟来源标注；禁止前端伪造健康 | `admin-console/src/pages/ic/IntegrationLandscapePage.tsx`、`services/api.ts`、新增 API | 品牌切换展示真实授权连接与状态；故障定位到操作；模拟显式标识；无硬编码 | OPT-40-01, OPT-40-03, OPT-80-03 | F + P |

**WS-4 退出标准**：连接器治理模型与 API 落地；双 OMS 标准结果和 S-AC10 证据；失败类型/模拟边界正确；Integration 页面真实数据。

---

### WS-5 支付意图、受控 PSP 与状态收敛

| 任务 ID | 目标与实施内容 | 当前证据/文件入口 | 产出与验收 | 依赖 | 主责 |
|---|---|---|---|---|---|
| OPT-50-01 | **支付意图/报价绑定与商户路由**：支付只能由 Quote/Order 意图创建（固定报价/金额/币种/商户/销售主体），收口直接创建任意支付路径；商户/密钥由配置/Vault 路由，密钥轮换；支付尝试账本（attempt）持久化 | `services/payment-service/**`、`apps/payment-runtime/**`、Vault/merchant config、contracts/openapi | 错商户/错金额/伪造意图拒绝；支付意图可追溯原 quote/order；敏感密钥不落代码；P0-21 | OPT-20-03, OPT-30-03, OPT-10-01 | P |
| OPT-50-02 | **受控 PSP 模拟与回调/状态收敛**：真实回调签名（HMAC 本地模拟 + WeChat v3/Alipay RSA2 可切换）；状态机覆盖 CREATED/PAYING/SUCCESS/FAILED/CLOSED/REFUNDING/…；UNKNOWN 先按原引用查，不要求重付；重复/乱序/迟到不重复记账；S-AC09 成功/拒绝/未知/重复/非法回调 | 已存在 `PaymentCallbackVerifier`、`PspRsaSignatureVerifier`、收据表、PaymentService；补 attempt/UNKNOWN/查询/模拟 PSP | S-AC09 全场景只产生一次有效支付记录；未知不误判失败；非法回调拒绝并审计；P0-22 | OPT-50-01, OPT-40-02 | P |
| OPT-50-03 | **结算事件与对账边界**：Payment↔Integration 结算事件契约、支付/退款事实与对账记录；只做 S 需要的对账引用，不实现 P0-23 退款额度/非实时闭环 | `contracts/events/*`、PaymentEventPublisher、Integration Runtime、reconciliation entities | 结算事件可追踪、来源/版本/租户正确；退款边界 M 项保持关闭标记；S-AC09/12 引用完整 | OPT-50-02, OPT-00-03 | P |
| OPT-50-04 | **支付操作/追踪界面真实化**：订单/支付页展示 quote/attempt/商户/回调/UNKNOWN/允许退款动作；M 阶段功能禁用并说明原因；禁止假成功/本地回调替代 | `admin-console/src/pages/oc/*`、payment services、api.ts | 真实支付状态/尝试信息可查；操作受后端 allowedActions 控制；未知显示待查询不显示失败/成功 | OPT-50-02, OPT-80-03 | F + P |

**WS-5 退出标准**：支付意图强制绑定；S-AC09 全部场景通过；结算事件贯通；无假成功/重复扣款。

---

### WS-6 业务连续性与恢复

| 任务 ID | 目标与实施内容 | 当前证据/文件入口 | 产出与验收 | 依赖 | 主责 |
|---|---|---|---|---|---|
| OPT-60-01 | **FailureFact 与连续性决策**：定义明确缺货/技术超时/不可用/结果未知/鉴权失败/配置错误的故障事实；按已发布政策输出允许动作（严格确认、保存篮、无库存承诺待确认申请）、时效/数量/金额限制；有效快照只用于获准用途；不启用风险限额接单（P0-26） | 新增 continuity service/contract；消费 OMS/PSP/政策事实 | 各故障分支不同处理；有效快照/失效快照拒绝；无库存承诺；S-AC11 前置；VS-17/P0-25 | OPT-30-02, OPT-40-04, OPT-50-02 | P + G |
| OPT-60-02 | **待确认申请持久化与恢复**：持久化 PendingRequest（保留输入/幂等键/原引用/状态/允许动作）；刷新可找回；仅真实持久化成功显示已接收；Pending 不显示失败/锁库/付款成功；恢复后按原引用查询/继续；提供处理入口（S 切片） | commerce runtime/new table/API、`admin-console` 交易/追踪页面 | 输入/同键可保留；刷新找回；失败/未知/恢复不丢上下文；S-AC11；VS-18/P0-28 S 切片 | OPT-60-01, OPT-20-03 | P + F |
| OPT-60-03 | **故障演练与模拟边界**：OMS/PSP 超时、拒绝、响应丢失、恢复重查脚本与测试；生产环境禁止加载模拟器；追踪记录故障类型/来源/恢复结果；不自动核销/补偿（M 项） | e2e-tests/scripts、运行配置、模拟边界标记 | S-AC11 场景自动复跑；生产模拟装载失败；恢复后原引用可查 | OPT-60-01, OPT-60-02, OPT-40-01 | P + G |

**WS-6 退出标准**：S-AC11 通过；待确认/恢复在浏览器与 API 可验证；生产模拟边界受控。

---

### WS-7 交易追踪、可观测与安全运营

| 任务 ID | 目标与实施内容 | 当前证据/文件入口 | 产出与验收 | 依赖 | 主责 |
|---|---|---|---|---|---|
| OPT-70-01 | **统一交易追踪模型与 API**：按原引用（orderNo/quoteId/paymentNo/commandKey）关联报价、政策版本/命中规则、连接器调用、支付尝试、订单状态、故障事实、允许动作与结果；后端按租户/权限过滤并脱敏；写入/查询分离 | 新增 trace/audit 聚合 API/存储/视图；Outbox/Inbox 事件携带引用；common-web SIEM forwarder | S-AC12 可按原引用回查完整链路；跨租户/无权限拒绝；敏感字段后端脱敏；P0-30 S 切片/VS-19 | OPT-20-03, OPT-30-05, OPT-40-02, OPT-50-02 | G + P |
| OPT-70-02 | **Trace UI 真实化（FE-06）**：替换 `TracePage.tsx` `demoEvents/demoOutcome`；真实搜索/时间线/业务结果面板；业务原因优先、技术详情按权限展开；加载/空/失败/陈旧/恢复后重查状态；中英文 | `admin-console/src/pages/trace/**`、`components/business/trace/*`、`services/api.ts` | 真实交易可搜索/展开；权限与脱敏正确；无风险信息泄露；S-AC12/VS-19 | OPT-70-01, OPT-80-03 | F + G |
| OPT-70-03 | **业务指标/告警/日志/SIEM**：Outbox/Inbox 积压、重试/DLQ、回调验签失败、配额触发、快照过期/撤销、连接器延迟/错误、支付尝试/UNKNOWN、策略拒绝；Prometheus/Grafana/Loki 告警；按租户授权/拒绝/导出审计入 SIEM/mock | `deploy/prometheus`、`grafana`、`loki`、`SiemAuditForwarder`、各 runtime metrics | 关键指标看板与告警；审计事件按租户；本地 mock/loki 验证；故障可定位 | OPT-00-03, OPT-10-04, OPT-60-01 | P + O |
| OPT-70-04 | **密钥/审计/安全运营**：Vault 真实接入（PII/商户/适配器密钥）、轮换、审计；移除所有默认基础凭据/明文注入；最小权限账号；安全检查与演练 | `deploy/vault/*`、`PiiVaultService`、`AuthConfigEncryptor`、compose/helm secrets | 真实或目标环境 Vault/密钥切换验证；无明文固定密钥；安全扫描通过；审计留痕 | OPT-00-05 | O + P |

**WS-7 退出标准**：S-AC12 通过；Trace 页面真实数据无 Demo；业务指标/告警与审计可观测。

---

### WS-8 Admin Console 信息架构与体验

| 任务 ID | 目标与实施内容 | 当前证据/文件入口 | 产出与验收 | 依赖 | 主责 |
|---|---|---|---|---|---|
| OPT-80-01 | **两套工作空间 IA/导航/路由**：按 UX 定义 Group 导航（Overview、Maisons、Platform Capabilities、Integration Hub、Platform Operations、Administration）与 Maison 导航（Overview、Commerce、Channels & Boutiques、Business Policies、Integration、Operations、Governance）；仅公开已接通且当前 workspace 有权限入口；SA 最小 Sales Workspace；顶部 56–64px 展示 workspace/环境/市场/语言/身份；侧栏 224–240px；响应式 | `AppMenu.tsx`、`ConsoleLayout.tsx`、`TopBar.tsx`、`App.tsx`、`ConsoleContext.tsx` | 两套导航按授权切换；无权限/未接通不显示；直达路由受限；无残留/迟到响应；VS-20/21/22 | OPT-10-02, OPT-10-05 | F |
| OPT-80-02 | **设计 token/视觉规范整改**：颜色改为规范海军蓝 `#142536/#234560/#19364D`、背景 `#F5F6F8`、边线 `#E2E6EB`、正文 `#182330/#566574`、状态 `#167653/#98600A/#B93838/#285FA5`、装饰 `#B29868` 少量；字体 Inter/PingFang SC/Microsoft YaHei/系统字体；标题/表格字号；金额右对齐/ID 等宽；圆角/阴影/动效/减少动态效果；状态带文字 | `tokens/colors.ts`、`typography.ts`、`spacing.ts`、`breakpoints.ts`、全局样式与页面组件 | 视觉回归对照规范；对比度/状态文字/等宽数字；1440/1366/1280/1024 布局；暗色主题一致性（若保留） | OPT-80-01 | F |
| OPT-80-03 | **Demo 页面去硬编码与全状态体系**：替换 `WorkspacePage`(demoWorkspaces/Brands/Capabilities)、`PolicySimulatorPage`(本地 simulatePolicy)、`IntegrationLandscapePage`(demoIntegrations)、`TracePage`(demoEvents/demoOutcome) 等为真实 API；补齐 loading/empty/restricted/局部不可用/陈旧/版本冲突/待确认/失败/恢复态；模拟数据/外部服务显式标识；列表筛选置顶/重要操作确认/抽屉规范；统一 API 通过 BFF/网关（移除 care/store 直连 8091/18088） | `pages/workspace/WorkspacePage.tsx`、`pages/policy/PolicySimulatorPage.tsx`、`pages/ic/IntegrationLandscapePage.tsx`、`pages/trace/TracePage.tsx`、`services/api.ts`、业务组件 | 逐页真实 API 联调（非组件样本）；无硬编码业务结果；状态覆盖与截图证据；403 不误登出；VS-20～23 | OPT-30-04, OPT-40-05, OPT-60-02, OPT-70-02, OPT-80-01 | F |
| OPT-80-04 | **国际化与格式化完整性**：对齐 `zh.json`/`en.json` 词条（当前行数不一致）；切换语言保留输入/筛选/抽屉/滚动；金额/币种/日期/时区明确；布局不依赖字符串长度；无未翻译硬编码 | `i18n/locales/{zh,en}.json`、各页面 | 词条 key 一致性检查脚本；中英文浏览器全流程；无缺失 key/截断 | OPT-80-03 | F |
| OPT-80-05 | **可访问性与四视口真实 E2E**：WCAG 2.2 AA 键盘主路径、抽屉 Escape/焦点返回、表单错误关联、禁用原因、对比度；1440/1366/1280/1024 关键操作可达；Playwright 真实后端覆盖正常/异常/重试/刷新/权限/双语并保留脱敏证据；区分组件/样本/实联 | `admin-console/e2e/**`、Playwright 配置 | 四视口+双语+关键异常态测试通过；组件与实联证据分列；无阻断/严重缺陷；12/30 前端交付 | OPT-80-01～04, OPT-00-04 | F + C |
| OPT-80-06 | **前端构建/依赖/打包门禁**：生产构建（VITE_USE_MOCKS=false）禁止 dev fallback；类型/构建/Vitest/Playwright 纳入 CI；依赖锁定与契约生成校验；去除仅开发路由/开关进入生产包 | `package.json`、`vite.config.ts`、登录/路由、CI | 生产构建通过且无本地 mock/令牌伪造；类型/构建/测试实际执行；契约一致 | OPT-00-01 | F |

**WS-8 退出标准**：两套 IA/视觉规范达标；所有关键页面真实 API、无 Demo 数据；中英文/四视口/A11y/Playwright 证据齐全；生产构建干净。

---

### WS-9 部署、权限、容量与最终验收

| 任务 ID | 目标与实施内容 | 当前证据/文件入口 | 产出与验收 | 依赖 | 主责 |
|---|---|---|---|---|---|
| OPT-90-01 | **五角色部署/权限实机验证**：四个 runtime API/Worker 与 admin-console 部署一致性；Helm 实际 `helm template`/集群清单验证；ServiceAccount 与 Istio AuthorizationPolicy principal 对齐；NetworkPolicy/mTLS；按应用数据库最小权限账号；移除生产 `ddl-auto=update`/默认密码；环境隔离 | `deploy/helm/**`、`deploy/istio/**`、`deploy/docker-compose*.yml`、DB init scripts | Helm/部署校验通过；最小权限/网络隔离/密钥管理验证；P0-31 S 切片 | OPT-00-02, OPT-00-05, OPT-70-04 | P + O |
| OPT-90-02 | **容量/弹性/恢复演练**：各单元按自身指标扩缩容（API 请求率/RT、Worker 队列深度/最老年龄、Payment 回调/尝试量、Integration 连接器延迟/队列深度）；活动前预扩与压测（20k 并发用户/分钟、页面响应目标按 RFP/NFR 确认）；RTO/RPO、暖备、写 fencing、支付对账后恢复 | HPA/KEDA/Helm/probe、Prometheus、脚本 `deploy/k6/*` | 指标驱动扩缩容；压测报告；恢复演练记录；S 阶段验证部署/权限边界，完整 M 目标另列 | OPT-90-01, OPT-70-03 | P + O |
| OPT-90-03 | **S-AC01～12 自动化与三轮验收**：把退出场景固化为可重复脚本（真实 CE + 明确标记的 OMS A/B、PSP 模拟），每轮从合成初始化开始；收集 SHA/环境/初始化/断言/测试数/脱敏证据；禁止轮间改代码/手改数据库；失败修复后重跑 | `scripts/**`、`e2e-tests/**`、合成数据脚本、证据模板 | 同一最终 main SHA 连续三轮 S-AC01～12 全通过；记录未执行/模拟/人工待验；P0-32/VS-24 | 所有 WS | C + P + G + F |
| OPT-90-04 | **文档、决策与交接**：补充/更新 `docs/development/DECISIONS.md`、运行/回滚/应急/告警手册、API/事件消费说明、验收记录；旧计划只读不改，新版本记录 | `docs/**`、DECISIONS、README/运维文档 | 决策/变更/RACI/证据可追溯；新人可按文档恢复；版本记录完整 | 持续 | C + 各角色 |

**WS-9 退出标准**：五角色与最小权限部署验证；容量/恢复演练记录；三轮 S-AC01～12 通过；文档/移交完整。

---

## 6. 排期与里程碑（T0 = 2026-12-19）

> 以下与 `VERSION-S.md` 交付节点对齐；三条实现线（Platform / Governance / Frontend）并行，Core 逐 PR 独立复核与合并，不等整波结束。

| 阶段 | 日期 | 目标工作包 | 出口门禁 |
|---|---|---|---|
| **P0 基线/Baseline** | 12/19～12/20 | WS-0（CI/迁移/契约/合成数据骨架）、WS-1（工作空间/能力 API、隔离与前端会话）、WS-8（导航/token 骨架） | 12/20 工作区切换/隔离/迟到响应通过；干净构建+门禁基线；合成数据脚本可初始化 |
| **P1 交易与治理并行** | 12/20～12/25 | WS-2（篮拆分/报价/唯一订单/销售页）、WS-3（多维配置/PDP/审批发布/政策 UI）、WS-8（去 Demo 与状态/i18n） | 12/22 合成数据+选行/部分结账通过；12/25 注册客户报价→下单→重试/回读通过；S-AC04～08 稳定 |
| **P2 集成/支付/连续性/追踪** | 12/25～12/28 | WS-4（连接器/双 OMS/库存投影/Integration UI）、WS-5（支付意图/PSP 模拟/收敛）、WS-6（FailureFact/待确认/恢复）、WS-7（追踪 API/Trace UI/指标/SIEM） | 12/28 治理、支付、追踪与 OMS 故障联验通过；S-AC09～12 可运行 |
| **P3 前端冻结/最终加固** | 12/28～12/30 | WS-8 全面收口（四视口、双语、A11y、真实 E2E 证据）、WS-9 部署预检 | **12/30 前端完整稳定**；阻断/严重缺陷为零；证据逐页记录 |
| **P4 冻结回归/三轮验收** | 12/31～1/4 | 只做集成/修复/回归，不新增功能；WS-9 S-AC01～12 三轮同 SHA | **1/4 完整 Version S**；记录限制/未执行/模拟边界/P0-32 差异 |

### 关键依赖图（文字版）

```
WS-0(CI/迁移/契约/合成数据)
  ├─> WS-1(身份/Workspace/能力/隔离/前端会话) ──> WS-3(配置/PDP/审批发布/政策UI)
  │        └─> WS-2(篮/报价/订单/销售页) ──> WS-5(支付意图/收敛/模拟PSP)
  │                  └─> WS-6(连续性/待确认/恢复)
  ├─> WS-4(连接器/双OMS/库存投影) ──> WS-6 / 追踪
  ├─> WS-5 ──> WS-7(追踪/可观测/SIEM)
  └─> WS-8(IA/视觉/去Demo/E2E) ──> WS-9(五角色/容量/三轮验收)
```

---

## 7. 角色分工与协作规则

| 角色 | 本计划主责 | 关键交付/协作 |
|---|---|---|
| **Platform** | WS-0 工程/迁移/契约、WS-2 交易写入、WS-4 集成/OMS、WS-5 支付、WS-9 部署/容量 | 权威写入口、Outbox/Inbox、真实 MySQL/RabbitMQ、部署权限；与 Governance 互审身份/政策/支付边界，与 Frontend 交交易/集成/追踪契约 |
| **Governance** | WS-1 身份/工作空间/能力/隔离、WS-3 配置/PDP/发布、WS-7 追踪/审计 | 服务端范围/脱敏、工作空间授权、政策决策/发布/快照、审计追踪；与 Platform 互审交易与安全边界 |
| **Frontend** | WS-8 全部、WS-2 销售页、WS-3 政策 UI、WS-4 Integration UI、WS-6 恢复 UI、WS-7 Trace UI | 两套导航、视觉 token、真实 API 去 Demo、状态机、双语、A11y、四视口 Playwright；不得用本地假数据/假开关替代后端结果 |
| **Core / Tech Lead** | 独立审核、组合复验、合并、P0-32/S-AC 最终验收 | 按精确 SHA 审核；只合并达标 PR；维护 #5 台账/证据；不承担功能开发；风险裁决 |

协作规则：
- 共享文件/公共契约/数据库变更先由唯一作者落文件，其他角色确认消费者；跨域联调拆 PR，避免并发覆盖。
- 每个任务关联 P0/VS/S-AC 编号与精确 SHA；完成必须附实际运行的测试数、失败数、跳过数（不能只写“通过”），以及失败/未执行的诚实记录。
- 高风险（身份、隔离、政策发布、支付、追踪脱敏、公共契约）必须由未参与实现的独立人员复核。
- 任何与 D-01～14 或既有计划冲突的点先记录 DECISIONS 并交 Tech Lead/产品负责人确认。

---

## 8. 质量门禁与证据要求

沿用 `EXECUTION.md` 的分级门禁并根据本计划覆盖：

| 等级 | 本计划适用 | 具体要求 |
|---|---|---|
| L0 文档/工具 | 所有 | 差异/链接/台账自审、`make harness-check`、JDK 17 `./mvnw clean compile -Dmaven.test.skip=true` |
| L1 功能 | 单模块/单页面 | 定向构建、单测/回归、UI 组件/浏览器测试、真实用例计数与断言 |
| L2 跨模块 | 交易/政策/支付/集成/追踪 | 契约消费者、OpenAPI/Proto/64 事件 Schema、真实 MySQL/RabbitMQ 的空库/升级/重启/重投/故障测试 |
| L3 高风险 | 身份/隔离/资金/政策发布/脱敏/公共接口 | 独立审核精确 SHA、越权/绕过/重放/并发/回滚/E2E 负例、安全扫描/依赖扫描/密钥扫描（缺失不静默通过） |
| L4 波次/退出 | 最终交付 | 最终 main 同一 SHA 连续三轮 S-AC01～12；干净 CI verify；前端真实构建/Playwright/四视口/双语/A11y；真实部署健康；失败/未执行单列 |

**严禁**：把组件样本当实联、H2 当真实 MySQL、跳过/零测试/被吞异常当通过、只靠前端遮罩做权限/脱敏、用本地硬编码/假开关替代业务结果、未经授权写入真实客户数据或生产凭据。

---

## 9. 特性开关、灰度与回滚

| 变更 | 开关/策略 | 启用顺序 | 回滚 |
|---|---|---|---|
| 工作空间/能力强制 | `ce.workspace.enforce`（默认 false） | 记录 → 告警 → 拒绝；Group 先收紧 | 关闭强制保留观察；保留旧登录兼容窗口 |
| 租户查询/缓存隔离 | `ce.ownership.mode=observe/enforce` | observe 数据比对 → enforce | 切回 observe 修复后重开；禁止回退无隔离写路径 |
| 报价/订单强制 | `ce.quote.enforce`（默认 false） | shadow 比对 → 仅新交易 → 全量 | 关闭后保留旧链路但记录风险；订单/库存增量迁移不可逆删除 |
| PDP 政策决策 | `ce.policy.decision.mode=shadow/enforce` | shadow 与旧逻辑并行比对 → enforce | 切回 shadow；旧交易保留原版本；快照签名/有效期 |
| 支付意图/PSP 模拟 | `ce.payment.intent.enforce`、`ce.payment.psp.simulator.enabled`（仅非生产） | 非生产模拟验证 → 受控商户 → 生产关闭模拟 | 关闭开关；按原支付引用查询/对账；不得删除资金事实 |
| 连接器/OMS 切换 | `ce.connector.binding.enforce`、`ce.connector.simulator.enabled`（非生产） | 配置→模拟→灰度品牌→全量 | 切回原授权连接；保留调用记录/追踪；回滚保留历史引用 |
| 连续性待确认申请 | `ce.continuity.pending.enabled` | 受限场景 → 全量 | 关闭后保留已持久化申请可查；不伪造成成功 |
| 发布/政策 | `ce.policy.release.enforce` | prepare → activate → 观察 | 回滚生成新发布版本，不改历史交易/审计 |
| 任何高风险代码变更 | 分支/开关/canary | 独立 PR + 精确 SHA 审核 | git revert + 镜像回滚 + 开关关闭；迁移只增不删 |

---

## 10. 风险、依赖与待决策事项

| 编号 | 风险/待决策 | 影响 | 缓解/需确认 |
|---|---|---|---|
| R-1 | 旧服务与 runtime 双轨、契约/迁移差异 | 双写、租户绕过、迁移冲突 | D-04 兼容窗口与退出时间表；先盘点活跃消费者；统一迁移台账；旧入口收敛归 P0-13 |
| R-2 | 工作空间模型/权限重构影响现有前端路由与 API | 旧页面失效、联调阻塞 | 后端返回兼容字段+开关灰度；前端分阶段切换；严格直达/API 负例 |
| R-3 | 政策决策与发布快照一致性 | 不同交易命中不同版本或离线不一致 | 交易固定 policyReleaseId + 签名快照 + 过期/撤销；shadow 比对；回滚新版本 |
| R-4 | 真实外部系统/凭据/专线不可得 | 无法生产联调 | 按本计划本地 mock/Postman/模拟器先验证；上线前统一切换真实 Vault/IdP/PSP/OMS/SIEM 并留窗口；见 `EXTERNAL_INTEGRATION_LOCAL_GUIDE.md` |
| R-5 | 前端时间紧（12/30）、Demo 页面/词条/视觉整改量大 | 前端交付风险 | 以 VS-20～23 为主线优先真实 API 与关键页；组件/样本单独标记；Core 逐 PR 合并，不留大爆炸 |
| R-6 | 并发与故障测试需要真实设施/时间 | 测试不稳定/假通过 | CI 起 MySQL/RabbitMQ/ES/Keycloak；固定合成初始化；S-AC 三轮脚本化；测试失败阻断合并 |
| R-7 | P0-23/26/27/29 等 M 项被误提前实现或误宣称 | 范围膨胀/资金风险 | 明确列为 out-of-scope；代码开关默认关闭；验收记录单列 M 差距 |
| R-8 | 真实容量/灾备/安全目标（RTO/RPO、20k 并发等）依赖目标环境 | 无法本地闭环 | 本地做部署/脚本/配置验证；目标集群压测与演练前记录未验证项与责任人 |
| R-9 | 安全扫描工具/真实 Vault/IdP 环境缺失 | 门禁被跳过 | 缺失时显式阻塞/登记风险，不默默通过；本地 mock/替代验证保留证据 |

---

## 11. 验收与追踪矩阵（简版）

| 验收 | 关键工作包/任务 | 必交证据 |
|---|---|---|
| S-AC01 两 Maison 同号与隔离 | OPT-10-02/03/04/05、OPT-20-03、OPT-30-01 | 工作空间切换/跨租户直访/缓存/导出/异步/迟到响应负例；后端脱敏 |
| S-AC02 Group 能力授权 | OPT-10-02/03、OPT-30-01/06 | Group 授权→Maison 启用→渠道/门店生效；未授权拒绝 |
| S-AC03 三渠道差异/受限操作 | OPT-30-01/03/06、OPT-80-01/03 | 三渠道实际值/来源/原因；客户端强选拒绝 |
| S-AC04 支付政策草稿隔离 | OPT-30-01/02/04 | 草稿不影响线上；版本/比较 |
| S-AC05 比较无副作用/自批拒绝 | OPT-30-02/03/04 | 模拟不建单/锁库/扣款；UI/HTTP/gRPC 自批拒绝；独立审批 |
| S-AC06 准备/激活/旧交易/回滚 | OPT-30-02/05、OPT-50-01 | 准备后激活；新交易新版本、旧交易原版本；回滚新发布 |
| S-AC07 部分结账与余量 | OPT-20-01/02/05 | 主篮/结账行引用、余量、并发/回滚 |
| S-AC08 篡改/过期/重复下单 | OPT-20-02/03/05 | 篡改拒绝、过期重报、重复只一单、原单回读 |
| S-AC09 PSP 全场景 | OPT-50-01/02/03/04 | 成功/拒绝/未知/重复/非法回调仅一次有效支付记录 |
| S-AC10 双 OMS 授权切换 | OPT-40-01/02/03/05、OPT-80-03 | 真实调用、统一结构、来源/版本/模拟标识；同 SKU 货权隔离 |
| S-AC11 故障分支与恢复 | OPT-60-01/02/03、OPT-40-04、OPT-50-02 | 缺货/超时/鉴权/配置错误分支；保留进度/恢复可查；无虚假承诺 |
| S-AC12 原引用追溯与脱敏 | OPT-70-01/02/03、OPT-30-05、OPT-50-03 | 按原引用全链路回查；权限/租户隔离；后端脱敏 |
| 前端交付 | OPT-80-01～06、OPT-00-04 | 两套 IA、视觉规范、真实 API、状态、双语、四视口/A11y、Playwright/截图证据 |
| 工程/部署 | OPT-00-01～05、OPT-90-01～04 | 干净构建、真实 MySQL/RabbitMQ、迁移/升级/重启、Helm/权限/容量演练、三轮证据 |

---

## 12. 结论与执行建议

1. **不要按旧“功能列表补页面”方式推进**：优先级按业务定位重排为「授权工作空间 → 可信交易主链路 → 政策决策/发布 → OMS/支付/连续性 → 追踪与体验 → 工程验收」。
2. **三个最高杠杆点**：服务端 Workspace/能力授权、QuoteService+PDP 决策引擎、前端四个 Demo 核心页（Workspace/Policy/Integration/Trace）真实 API 化。这四项直接决定 S-AC01～08、10～12 与 12/30 前端验收。
3. **严格控范围**：先交付 S0；M 项（退款额度/共享风险额度/自动恢复核销/完整异常运营）与延后五类保持不开启，避免分散关键路径资源。
4. **质量证据与实现同步**：每个任务在 PR 中同时提交契约、负例、真实设施结果、开关/回滚说明和文档/决策记录；Core 按精确 SHA 独立复核后逐单合入，不等整波结束。
5. **外部系统按已准备路径切换**：Vault/SIEM/Kong/PSP RSA/Keycloak JWKS/RabbitMQ ACL 本地对接/模拟验证已完成，按 `docs/archi/EXTERNAL_INTEGRATION_LOCAL_GUIDE.md` 在上线测试前切换真实地址、证书与凭据并完成安全/生产验收。
