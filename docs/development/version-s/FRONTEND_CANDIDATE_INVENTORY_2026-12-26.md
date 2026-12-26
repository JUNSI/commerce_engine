# Frontend 候选整合清单（2026-12-26）

- **角色**: CE-Frontend（#4）
- **main 基线**: `d5188247`（`docs(version-s): freeze nonessential work and align four roles on integrated delivery`）
- **工程基础来源**: #31 `e622a09a2`（Platform，仅作为隔离联调基础，不在本 UI PR 中引入）
- **产品行为来源**: #32 `f8c859c67`（本 PR 只提取 `admin-console/` 产品体验与行为，不引入其它领域后端/SQL/公共契约）
- **并行候选**: #33 `3d61772de`、#34 `9712021d2`、#35 `218bff92a`、#36 `5af2e5256`

## 本 UI PR 范围（仅 Console、前端锁、前端测试）

- 以 main `d5188247` 为基线，提取 #32 `admin-console/` 的完整 Console 产品体验与浏览器测试资产（七个核心页面入口、英文/中文、交易工作台、政策/审批、集成/追踪、渠道矩阵等）。
- P0-1 真实登录与工作空间联调修复：
  - `admin-console/nginx.conf`：移除 legacy `192.168.65.254:8080` 硬编码；按同源反向代理补齐 `/admin/api/`、Management、Commerce、Payment、Integration 与 inventory 路由；未知 `/api/` 返回 404；同源代理去除浏览器 `Origin`，避免后端显式 CORS allowlist 阻断 Console 部署域名。
  - `admin-console/vite.config.ts`：补齐 `/api/v1/returns`、`/api/v1/refunds`、`/api/v1/reconciliation` dev proxy，与 nginx 路由一致。
  - `admin-console/scripts/check-proxy-config.mjs` + `npm run verify`：静态校验 nginx 与 Vite 24 个 API 前缀、admin BFF 路由、禁止 legacy IP，纳入前端 verify 门禁。
  - `Login.tsx` / `auth.ts` / `ConsoleContext.tsx`：严格使用真实 `/admin/api/v1/auth/login`（无本地登录回退）；工作空间发现失败时清除已签发 token、重置请求代次、停留在登录页；退出清除 token/roles/user/workspace/drafts/sessionStorage 并取消旧请求；401 清理并跳转，403 不误清会话。
  - 新增 `e2e/components/session-delivery.component.spec.ts` 覆盖真实登录表单、服务端工作空间发现与切换、失败登录/工作空间发现失败不落本地 token、退出清理、401/403 行为。
- 未引入 #32 的公共契约重组（`contracts/openapi/active|legacy`）、其它领域 Java、SQL、SDK 生成物；`admin-console/scripts/generate-api-client.js` 保持 main 版本，待 Platform 合并契约组织后再接回契约生成检查。

## #33～#36 去重与提取清单

| 来源 | 已包含/已覆盖 | 仍缺失/不在本 UI PR | 建议 |
|---|---|---|---|
| #33 `fe02-console-session` | 服务端工作空间发现 `/api/v1/workspaces`、session token 交换、切换取消在途请求（generation/abort）、`current_workspace_id` 清理、401/403 区分、退出清理、迟到响应隔离已由本 UI PR 的 Console/API/Context 实现，并补充 P0-1 浏览器用例 | #33 的 `/admin/api/v1/auth/validate` 五范围校验依赖 Governance #7 新增接口，当前 main 未提供；#33 的 `workspace-session.component.spec.ts` 中 A→B→denied→A 全矩阵用例未逐条复制（现有 workspace/session 用例覆盖主要路径）；不引入 #33 的截图二进制 | #33 以本 UI PR 替代；待 #7 合并 validate 契约后，由 Frontend 在现有 workspace 流程补五范围复核与剩余 A→B→denied→A 用例 |
| #34 `vs05-synthetic-data` | 无（本 UI PR 不含 seed） | #34 的 `scripts/seed-synthetic-data.sql`、`docs/development/SYNTHETIC_DATA.md`；Core 复核指出 18 条 INSERT 中 9 条缺 Admin BFF 表、3 条字段不匹配、自增 ID 错联、按 SKU 跨范围清理风险 | 由 Frontend 单独提 **合成数据 PR**（修复表/字段/父子 ID/范围清理/重复执行/事务回滚并补验证），不并入 UI PR；可与 Java 篮 PR 并行 |
| #35 `vs08-trading-ui` | 当前 #32/本 UI PR 使用更新的 `pages/commerce/SalesWorkspacePage.tsx` + `sales-basket-flow`、`sales-workspace-orders`、`sales-reference-options` 浏览器用例，覆盖零售选客选品、改数量、部分结账、报价、订单、支付意图与断线恢复；#35 的 `TradingWorkbench.tsx`/`useTradingSession.ts` 未被采用 | #35 的 `useTradingSession` 单测、`TradingWorkbench` ；#35 的 `admin-bff` `CartProxyController`/`LocalDevAuthInterceptor`/各 `application-local.yml` 属 Admin BFF/Platform-Governance 领域；#35 的 UUIDv7/一次提交稳定键行为需对照 #32 页面补齐验证（当前页面已按 workspace+quote 存键，需在 P0-2 真栈复验） | 以本 UI PR 的 SalesWorkspacePage 为唯一 UI 入口；请 Core 标记 #35 UI 部分被替代，#35 的后端 proxy/local profile 片段交 Governance/Platform 评估是否仍需提取；Frontend 在 P0-2 补 UUIDv7/断线重放浏览器断言 |
| #36 `vs06-basket-backend` | 本 UI PR **不含 Java/SQL**；#32 分支已有更新版 `services/cart-service` 领域实现（`CartController` `/api/v1/carts`、`CartOwnershipService`、`CartLineLink`、主篮/结账行链路、V4 split-checkout SQL、CartIntegrationTest），但 #32 混有公共 `OwnershipEnforcementFilter` 等跨域改动 | 需由 Frontend 单独提 **Java 购物篮 PR**：以 #31 工程基础（迁移编号/V40 主子行/报价契约）对齐 #32 篮领域与 #36 的 `CartAdminController`、`GrpcMetadataInterceptor`、`CartExceptionHandler`、范围/并发测试；`OwnershipEnforcementFilter` 公共改动需 Platform/Governance 确认唯一作者后再合；不重复引入 #36 已包含的相同测试 | Java PR 单独面向 main，仅含 `services/cart-service` 领域 Java/SQL（及必要测试），不含 Console；由 Platform 复核事务，Governance 复核权限，合并后再与 UI PR 联验 P0-2/P0-3 |

## P0-1 验证证据（本 UI PR）

- `cd admin-console && npm ci`：PASS（Node 本机 v26.3.0；CI 仍按 Node 20 锁定安装执行）
- `cd admin-console && npm run verify`：PASS（i18n 4992 keys、hygiene、proxy config check、tsc、Vitest 33 tests、生产构建）
- 全量 Playwright：见提交对应日志（component + chromium 双 project；本次新增 session-delivery 3 用例）
- 生产构建真实联调（`npm run build:prod` 后静态 dist + 同源代理规则对接本地真实四 Runtime + Admin BFF，空浏览器缓存、无 Mock、真实 dev login 回退关闭）：
  - 失败真实登录 → 停留 `/login`、无 token、刷新仍停留 `/login`
  - `admin/local-dev` 真实登录 → `/dashboard`，`GET /api/v1/workspaces` 200，初始 Group 会话 `group-richemont`
  - 服务端工作空间切换 `group-richemont → maison-cartier → maison-vca → maison-cartier`，每次 `POST /api/v1/workspaces/{id}/session` 200 且 token `workspaceId/tenant` 分别为 `maison-cartier/maison-a`、`maison-vca/maison-b`
  - 退出登录 → `/login`，token/roles/user/workspace/sales draft/oidc sessionStorage 全清，刷新保持登出
  - 证据：`/tmp/ce-p01-prod-login-report.json`、`/tmp/ce-p01-workspace-maison.png`（本机临时证据，脱敏摘要见 #4）
- 限制：本机无 `nginx` 二进制与 Docker，无法直接执行 `nginx -t`/容器构建；已用 `check-proxy-config.mjs` 验证配置路由并为生产构建执行等价同源代理联调。真实 nginx 容器验证待具备 nginx/Docker 环境补跑。

## 审查整改与 P0-2/P0-3 验证补充（2026-12-26 第二轮）

- **账号与恢复隔离**
  - 新增 `admin-console/src/utils/salesStorage.ts`：所有 `ce:sales:*` 状态按当前登录主体（token sub/userId）写独立作用域并保留主体标记；旧无主体键按兼容规则读取，跨主体记录不读取、不自动重放，另一主体的兼容键在覆盖前归档。
  - 会话 401 清认证但保留草稿；同主体重新登录可用原键恢复。退出登录仍清除全部本地草稿/会话。
  - 恢复流程在任何 401/403 后停止后续自动恢复（包括原篮读取 403 不再提交原 pending split 键/正文）。
  - `ConsoleContext.activateWorkspace` 要求 session 同时具备 workspace、有效未过期且范围匹配的 token；缺失/范围不符清除认证并回登录页。
  - 新增组件回归：A 未决拆篮 → 401 → B 同 Maison 不读取/不重放、A 返回仍用原键恢复；403 停止恢复；缺 token 登录/已有 token 引导均拒绝。

- **P0-2 订单与支付对齐**
  - 下单请求切换 Platform #39 严格合同：仅发送 `cartId`（checkout cartNo）、`shippingAddress`（仅允许地址字段）、`draft: true`；`X-Channel` 规范化；报价页增加收件人/电话/城市/详细地址输入并按主体保存。组件测试内置严格 #39 绑定器，旧字段/错误 cartId/缺失地址/非法渠道直接 400。
  - 错号回读保护：创建回执、创建后回读、手工原单回查均校验 `orderNo/orderNumber`（及返回的 `quoteNo`）；错号/错报价读取不覆盖已确认订单、不关联支付；回读失败保留已校验创建回执。支付意图上下文优先订单自身报价，不把订单和另一报价拼接；新增错号回读及支付关联回归。
  - 支付意图幂等键在查询/创建前按主体持久化；首次提交丢响应后，同页/刷新遇到列表查询 503 或网络异常继续用原键、原参数重试，只生成一个意图；列表查询 403 不发起新写入，权限恢复后可查询回原意图；已有 UNKNOWN 只走原引用查询。新增 `sales-payment-recovery.component.spec.ts` 4 个用例。

- **本轮实测**
  - `cd admin-console && npm run verify`：PASS（i18n parity 4997 keys、hygiene、proxy gate、tsc、Vitest 33、`build:prod`）。
  - 全量 Playwright：**346 passed**（含新增支付/隔离/错号回归；`transformation-console` 两 toast 严格定位去抖，不改断言语义）。
  - 生产构建 + 同源代理 + 本机真实四 Runtime/Admin BFF（空缓存、无 Mock）：
    - P0-1 复验：31 个真实 API 调用全部 2xx、0 console error；失败登录无 token、真实登录/工作区切换/退出清理通过。
    - P0-2 真实部分结账+可信报价：`CRT2B530CB9ADE848` 拆 1 留 2 → checkout `CRT1751AB606A9047` → quote `QTE-4D0FD8A7A90A4171B766`，余量 2、引用可追溯；证据 `/tmp/ce-p02-partial-prod-report.json`。
    - P0-3 生产构建真实页面核查：Group Overview、Maison Workspace、Channel Matrix、Policy & Approval、Sales Workspace、Order & Payment、Integration & Trace 及 Trace 原引用页面，共 8 路由 × 中/英 × 1440/1366/1280/1024px，64 张截图，刷新保持标题，0 console error，0 非 2xx API，四视口无页面横向溢出；Trace 使用真实最近引用 `QTE-4D0FD8A7A90A4171B766`。证据 `/tmp/ce-p03-prod-report.json`、`/tmp/ce-p03-screenshots/`（本机临时证据，不提交二进制）。

- **仍待上游/未执行**
  - **Platform**：#39 订单入口与 quote HTTP 合同尚未合入同一候选。本机旧栈为 #32 后端，仅复验到真实部分结账/报价；真实 Retail 下单、原号回读、支付关联与续付需 Platform 提供统一可联验 SHA 后执行，当前不计通过。
  - **Governance**：`/api/v1/workspaces` 服务端工作空间提取需进入 main，合并 #51 后真实登录才持续可用。
  - P0-3 失败/403/503/权限拒绝和双语交互由既有及新增组件用例覆盖；生产构建真实栈本轮验证正常路径、刷新、双语与视口，未把组件结果当作实联。
  - 独立 Java 购物篮 PR 仍受 #36 Governance 鉴权/归属接口未闭合及 Platform 迁移版本登记约束；独立合成数据 PR 需与 Admin BFF 表结构及 Governance 身份样例对齐，未混入本 UI PR。

## S-AC10 前端真实可用性调用与按钮收敛（2026-12-26 第三轮）

- **销售工作台真实可用性面板**
  - `SalesWorkspacePage` 在购物篮行步骤嵌入 `InventoryAvailabilityEvidence`，按当前 SKU、数量、渠道、门店节点（store code）和销售主体调用真实 `POST /api/v1/inventory/availability`（不发送 `simulateResult` 覆盖），并在返回可缓存/有投影时调用真实 `GET /api/v1/inventory/sellable` 读取缓存。
  - 页面直接展示 Integration Runtime 返回的状态、来源、适配器/连接器、版本、映射来源、实例、范围、观测/过期时间、`inventoryPromise=false`、`allocationImplemented=false`、明确拒绝/可重试/可缓存事实；模拟/真实来源用 badge 明示，不把模拟来源显示为真实。
  - 缓存投影与最新查询的来源/版本/连接器不一致时显示显式 warning，不将旧缓存当作当前结果；OUT_OF_STOCK 等非可售结果不读取/不显示缓存成功，也不承诺库存。
  - 权限门禁 `ic:adapter:availability`：无权限角色按钮禁用并提示，无请求发出；对象变更（SKU/数量/渠道/门店）重置旧结果，避免迟到结果混用。
  - 新增 `sales-availability-evidence.component.spec.ts` 3 用例（真实 OMS 调用无 simulate 覆盖 + OMS 切换来源/版本与缓存一致性、OUT_OF_STOCK 不缓存、无权限不请求），覆盖 1024/1280/1440 无横向溢出。

- **移除不必要按钮**
  - 按用户要求移除 Adapter Directory 顶部“批量上线 / 批量下线”（`Enable filtered` / `Disable filtered`）两个按钮及页面批量弹窗入口；保留单适配器 enable/disable/retire/restore 生命周期与后端 API 不变。
  - `adapter-lifecycle.component.spec.ts` 改为断言批量按钮不渲染，并保留单条生命周期回归。

- **本轮验证**：`npm run verify` PASS（i18n parity 5030、hygiene、proxy gate、tsc、Vitest 33、`build:prod`）；全量 Playwright **352 passed**（含新增 3 个可用性证据用例与批量按钮移除断言）；JDK17 `./mvnw clean compile -Dmaven.test.skip=true` PASS；`make harness-check` PASS；`git diff --check` clean。
- **真实生产构建联调（本机真实四 Runtime/Admin BFF，空缓存）**
  - 在 `/commerce` 创建购物篮后点击“查询可售库存”，真实调用 `POST /api/v1/inventory/availability` 200、`GET /api/v1/inventory/sellable` 200：
    - 初始绑定 `OMS-Baison v2.1.0`，`source=OMS_SIMULATOR:oms-baison`，`mappedFrom=BAISON_V1`，缓存投影来源/版本一致。
    - 通过 Integration OMS UI 真实切换到 `OMS-Baison Canary v2.2.0` 后再次查询，页面显示 `OMS-Baison Canary` / `OMS_SIMULATOR:oms-baison-canary` / `v2.2.0`，`mappedFrom=BAISON_V1`，缓存读取与最新结果一致；随后切回 `OMS-Baison` 主绑定。
    - 0 console error；证据 `/tmp/ce-sac10-prod-report.json`、`/tmp/ce-sac10-shots/availability-baison.png`、`availability-canary.png`。
  - 说明：本机两端均为受控模拟 OMS（同 provider 两个实例），不代表真实外部 OMS 或完整双 OMS 验收；Platform 仍需处理绑定切换瞬间旧库存/缓存一致性问题（若缓存返回旧 source/version，前端已显式展示差异 warning）。
