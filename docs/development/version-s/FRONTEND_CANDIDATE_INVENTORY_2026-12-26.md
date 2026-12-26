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
