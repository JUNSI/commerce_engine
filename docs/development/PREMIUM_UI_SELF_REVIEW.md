# Premium UI Refinement Round 1 — 审美自检报告

- **日期**: 2026-12-20
- **基线**: `05294301` / tag `v20261220-sidebar-shell`
- **改造范围**: 设计 token、公用原语、Shell/Portal 微调、渠道与精品店（Workspace）、交易管理（Orders）样板页及全局共享组件收敛
- **对标文档**: `docs/archi/Admin-Console-Premium-UI-Refinement-Plan_v1.0.md`（Quiet Luxury Enterprise 方案）
- **验证方式**: 自动化断言 + 亮/暗/移动端截图人工审阅 + 全量门禁

---

## 1. 自动化门禁结果

| 门禁 | 结果 |
|---|---|
| `npm run verify`（i18n parity 3,446 keys、hygiene、tsc、Vitest 30 tests、`build:prod`） | PASS |
| Playwright 全量（含新增 `premium-ui.component.spec.ts`） | 139 passed |
| 本地 H2 `node scripts/run-ui-smoke.mjs`（10 个流程） | PASS |
| 本地 `accessibility-responsive.component.spec.ts`（25 用例：单 h1/可访问名称/无重复 ID/360–1440 无横向溢出/亮暗对比度） | PASS |
| `./mvnw clean compile -Dmaven.test.skip=true` | PASS |
| `make harness-check` | PASS（Trivy/gitleaks 本机未安装，按 D-34 边界跳过） |

新增 `premium-ui.component.spec.ts` 直接断言关键审美约束：

- Workspace：`h1` 计算字体包含 `Source Serif 4`、字号 `30px`；Panel 圆角 `6px`；Panel 标题 `IBM Plex Sans` / `16px` / `600` / `rgb(27,40,54)`；当前工作空间卡圆角 `6px`、边框古铜金 `rgb(139,120,83)`；`main .rounded-xl` 数量为 0；能力矩阵无 `<details>`、通过 info 按钮展开原因；配置表头精确为 `Details / Config key / Effective value / Scope / Status`，无 `Locked` / `Version` 列；展开行展示 `v1`、`GROUP` 与技术说明。
- Orders：`h1` 为 `Order Management`；Tab 为 `Order Management`（不再出现 `Order Orchestration`）；页头 `Create order in Sales Workspace` 仅 1 个；`Refresh` 按钮存在；表头 `Payment status` 不再含 `legacy`；渠道显示本地化 `Web`；金额列与表头右对齐；三列状态（订单/风控/支付）均为 `圆点 + 文本`（3 个状态圆点）；底部 CTA 移除、分页 footer 集成；面板圆角 `6px`。

---

## 2. 对照文档审美要求的逐项自检

| 文档要求 | 实现/证据 | 自检结论 |
|---|---|---|
| 视觉定位：Quiet Luxury Enterprise，减法、克制 | 状态胶囊改为 `StatusInline` 圆点+文本；分类/作用域改为中性 `Tag`；取消卡片 hover 上浮与重阴影；古铜金只用于细线、eyebrow、激活指示与当前态细边 | **符合** |
| 色彩 token 化、低饱和状态色 | `index.css` 更新暖中性画布 `#F4F5F6`、深墨 `#1B2836`、低饱和 success/warning/error/info 色及浅底/边框；`portal-hero`/`portal-cover-*` 改用 `rgb(var(--...))` 变量不再写死 raw hex；亮/暗对比度回归通过 | **符合** |
| 字体层级：Display Serif H1 + Sans 标题/正文 + Mono 编号 | `PageHeader` 使用 `Source Serif 4/思源宋体` 26–30px/600；Section/Panel 标题 Sans 16px/600 ink；表头 12px/600 muted；正文 13.5–14px；配置 key/编号 mono；无 10/11px 文本、无 >600 字重 | **符合** |
| 圆角/边框/阴影统一 | 新原语统一 `rounded-md` 6px、1px hairline、默认无阴影（浮层/sticky 用 shadow token）；Workspace/Orders 面板单层边框、无嵌套卡片；Workspace 主页 `rounded-xl` 清零；配置展开/订单表格无任意阴影值 | **符合** |
| 控件统一：高度 40/36、统一 Button/Input/Select | `Button` 4 variants/3 sizes 重构，主按钮深蓝实心，次按钮白底 hairline，ghost 用于行内操作；`Input/Select` 统一 40px/6px/焦点环；Orders Toolbar 控件统一 40px；Workspace 区块筛选 36px compact | **符合** |
| 表格统一语法 | `DataTable` 重构：表头 12px muted、横向 hairline、行 hover 轻背景、sticky 阴影 token、分页 footer 集成到面板；支持 `embedded` 避免嵌套边框；Workspace 三张表共用同一表头/行高/边界规则 | **符合** |
| 状态语义统一 | `StatusPill` 全局切到 `StatusInline`（圆点+标签，文本始终存在）；分类/作用域用 `Tag`；选中态单色（金色边 + `✓ 当前使用` 文本）；能力矩阵/配置表不再重复图例与多色 pill | **符合** |
| 渐进披露 | 配置表折叠为 4 个数据列 + 展开按钮；展开显示描述、生效值、定义归属、锁定状态、版本、值类型、约束/允许值/范围/解析链；能力矩阵每行 info 按钮展开各渠道来源与原因；已知 key 描述本地化，未知描述仅在展开技术说明中展示 | **符合** |
| Workspace 页面专项 | H1/侧栏/面包屑统一 `渠道与精品店`，eyebrow `工作空间`；副标题单行描述；meta 使用中性文字+圆点；四区结构：授权工作空间卡 / 能力 Panel / 品牌 Panel / 生效配置 Panel；配置 CSV 值格式化逗号空格；整页高度明显下降 | **符合** |
| Orders 页面专项 | PageHeader 含 `交易` eyebrow + `交易管理` H1 + 主 CTA（去销售工作区创建订单）；Tab 术语统一为 `订单管理 / 支付监控 / 风控复核`；Tab 下划线改深蓝+ink；PageHeader 下为 Tabs + 单一交易 Panel（Toolbar + Table + Pagination footer）；移除底部孤立 CTA；渠道本地化；`支付状态（遗留表）`→`支付状态`；金额右对齐；客户 ID mono；行内状态统一 | **符合** |
| Shell / Portal 微调 | 侧栏激活态收敛为轻底+金竖条、hover 与 active token 区分；并修复 `/oc/*` 下销售工作区/交易管理重复激活；Topbar 搜索按钮改白底 hairline；Portal Home 快捷入口取消上浮/重阴影，统一 6px 圆角与低饱和封面渐变；PortalPanel 标题改 Sans 600 ink | **符合** |
| 既有功能/权限/边界不回退 | 角色权限 11 角色 + Group 边界测试通过；Portal Home 收藏/重试/Group 无商业请求测试通过；H2 UI smoke 全流程通过；无后端/API 改动 | **符合** |

---

## 3. 截图人工审阅记录（2026-12-20）

审阅页面：`/workspace`（亮色全页、展开态、暗色）、`/oc/orders`（亮色）、`/oc/orders`（390px 移动端，Group 受限提示与无溢出）。

- **Workspace 亮色**：标题/面包屑/侧栏命名一致；页头层级清晰（金色 eyebrow → 宋体 H1 → 中性说明/元信息 → 右侧次按钮）；工作空间卡片选中态只保留金色细边与 `✓ 当前使用`；能力/品牌/配置三块 Panel 视觉一致；状态列由彩色胶囊转为低饱和圆点+文本，视觉噪音显著下降；配置表已收敛为 4 列数据 + 展开箭头，滚动长度明显缩短；中文描述已本地化，未见中英混排。
- **Workspace 展开态**：能力行 info 按钮展开后以三列呈现各渠道原因/来源；配置展开行以 definition grid 展示描述、生效值、归属、锁定、版本、值类型、允许值/范围/解析链；信息密度可控且保留全部真实数据。
- **Orders 亮色**：页头主 CTA 明确；Tab 与面板工具栏/表格/分页形成单一视觉容器；订单/风控/支付三列状态语法统一；渠道显示 `官网 (Web)` 而非裸 `web`；金额右对齐 tabular；操作列 ghost `详情` 轻量；无底部孤立按钮。
- **暗色 Workspace**：侧栏保持深蓝，页面/卡片层级清晰，选中卡片金色细边与文字可读；对比度自动测试通过。
- **移动端**：无页面级横向溢出，Group 受限提示与切换按钮正常展示。

**自检中发现并修复的问题**：

1. 侧栏在 `/oc/orders` 下同时高亮「销售工作区」与「交易管理」——子菜单激活改为精确路径匹配，父级仅由 active descendant 推导。
2. 配置展开行出现无意义的 `- ~ -` 范围与 `ALIPAY,WECHAT_PAY,UNIONPAY` 无空格——限制范围仅在非空时展示，CSV 类型值格式化逗号+空格。
3. 全局 `Button size="sm"` 字号从 12→13px 后，Saga Designer 页头在 1280px 下工具按钮挤压标题导致 `h1` 被压缩为竖排且 Playwright 判定 hidden——为 Saga Designer 页头标题区增加最小宽度使右侧工具组自然换行。
4. 更新旧断言：Workspace 标题统一后 `workspace.component.spec.ts` 的 H1 断言与能力详情按钮定位按新语义更新；`sidebar-layout.component.spec.ts` 更新为新的 ink 色值。

---

## 4. 尚未覆盖 / 下一轮计划（诚实边界）

- 本次为**第一轮**：完成 Stage 0–3 核心范围（token/原语 + Shell/Portal 微调 + Workspace + Orders 样板页），并通过全局共享原语与 token 让其他页面同步获得更克制的按钮/Badge/DataTable/PageHeader 样式；但 **Stage 4 存量页面逐页迁移尚未完成**（Policy、Integration、SC、Trace/AV、DC、DevPortal 及 OC 其他子 Tab 仍可能保留旧 `rounded-xl`、嵌套 Card + DataTable、局部彩色 pill 或旧卡片标题），这些页面需要下一轮按迁移矩阵逐页收敛。
- Portal Home 保留了少量产品化的圆角按钮/心形收藏胶囊与 Hero 装饰，属于设计意图；未在本轮进行逐像素重审。
- 配置项本地化覆盖当前已知 key；未知 key 的后端英文描述仅在展开的技术说明中出现，后续可由后端/前端词条继续补齐。
- 当前未引入 Playwright 像素级截图基线（人工审阅 + DOM/计算样式断言）；后续可在稳定 CI Chrome 环境中补充截图基线。
- 外部环境门禁（真实 MySQL、Docker/Testcontainers、Helm/K8s/Istio、Keycloak/Vault/SIEM/Kong/WAF、真实 PSP/OMS/SAP/CRM、RabbitMQ/ES 故障恢复、连续三轮 S-AC01–12）仍按 D-34 未验证、未声称通过。
- `services/auth-forwarder-service/dump.rdb` 未提交。

---

## 5. 结论

对照 `Admin-Console-Premium-UI-Refinement-Plan_v1.0.md`，**本轮已实现范围内（Shell/Portal 微调、设计系统与公用原语、渠道与精品店、交易管理 Orders）的审美要求判定为 PASS**：标题与命名一致、字体层级清晰、圆角/边框/阴影收敛、状态色低饱和且语法统一、配置与能力信息渐进披露、Orders 页面布局紧凑且操作位置合理，亮/暗/移动端与全部自动化门禁通过。存量其他页面的逐页迁移作为下一轮（Stage 4）继续推进。

---

## 6. Round 2 自检补充（D-41）

**范围**：全局旧圆角/材质收敛、Policy Simulator、Payment Monitoring、Risk Review 单一面板整合及存量页面继承新原语。

| 审美/一致性要求 | 实现与验证 | 自检结论 |
|---|---|---|
| 全局几何统一为 6px 体系 | 对 72 个 TSX/TS 文件执行定向半径归一（`rounded-xl/lg/2xl` 及方向变体 → `rounded-md`），`src` 中无 `rounded-xl/lg/2xl` 残留；新增 `premium-ui` 断言检查 `/policy`、`/ic/landscape`、`/oc/orders?tab=payments` 的 `main` 内旧圆角数量为 0 | **符合** |
| 单层表面、禁止嵌套卡片 | Payment Monitoring 与 Risk Review 从外层 `Card` + 内层 `DataTable` 改为单一圆角 Panel（Toolbar + `embedded` DataTable + 集成 footer/分页）；WorkSafe/Orders 已在前轮达标 | **符合** |
| PageHeader 统一模式 | Policy Simulator 增加 `业务政策` eyebrow、中性 meta、40px 次按钮与金线 section 标题；其余页面继承全局 Display Serif H1 + eyebrow 结构 | **符合** |
| 色彩与状态语言 | 全部共享 `Badge/StatusBadge/StatusInline/Tag` 使用低饱和状态 token 与 4px 圆角；Payment/Risk 状态统一 `StatusInline` 圆点+文本；表格/筛选控件统一 6px + hairline 边框 | **符合**（存量页面徽章密度仍可在后续页面专项继续精简） |
| 视觉审阅 | 审阅 `/policy`、`/ic/landscape`、`/oc/orders?tab=payments` 截图：页头层级/字体、Panel 单一边框、表单控件圆角/高度统一；Payment 统计卡与下方表格不再双层边框；Integration 卡片与筛选条几何统一 | **符合**（Integration 卡片信息密度仍偏高，属后续渐进式披露优化项） |
| 回归门禁 | `npm run verify` PASS（3,446 keys / 30 Vitest / build:prod）；Playwright 141 passed；H2 UI smoke PASS；Maven compile + harness-check PASS（Trivy/gitleaks 缺失跳过） | **PASS** |

**本轮发现并确认的剩余边界**：
- OC 其他子 Tab（Product/Customer/Campaign/After-sales/Return/Store 等）及部分 SC/DC/AV 页面仍存在 Card 内嵌 DataTable 或页面自定义控件组合，本轮只统一了半径/token/共享组件，尚未逐页改为单一面板结构。
- Integration/AV/SC 等页面的徽章密度仍高于 Workspace/Orders 样板页，下一轮可按「状态圆点+文本 / 中性 Tag」继续做页面专项减法。
- Portal Home 与 Logout/Empty/Loading 的细节打磨仍可继续；外部环境门禁边界同 D-34。

---

## 7. Round 3 自检补充（D-42）

**范围**：Login 衬线标题、暗色覆盖清理、Tabs/FilterBar 原语、OC 非订单子 Tab 去外层 Card、SC 治理页表格单表面与配置描述本地化、Dialog/Empty 细节。

| 审美/一致性要求 | 实现与验证 | 自检结论 |
|---|---|---|
| Login 标题符合 §3.2 | Login h1 改为 `font-display`（`Source Serif 4 / 思源宋体`）26px 移动 / 30px 桌面、600；`premium-ui` 断言计算字体包含 `Source Serif 4`、30px/600 | **符合** |
| 暗色主题统一由 token 承担 | 删除 `index.css` 的 legacy `.dark .bg-* / text-* / border-*` 覆盖块；`src` 中 `dark:` 颜色类清零；主按钮 manual `primary-600` 统一为 `primary-700 / hover:primary-800`；亮/暗对比度测试通过 | **符合** |
| Tabs/FilterBar 原语化 | 新增 `Tabs`（深蓝下划线 + ink 600、键盘方向/Home/End、roving tabindex）与 `FilterBar`；OC 子 Tab、Order Detail Tab、Orders/Payment/Risk 工具栏均复用 | **符合** |
| OC 页面单层面板 | 移除 OCPage 对非订单子 Tab 的外层 `Card`，Customer/Product/Campaign/Store/After-sales 等直接使用页面画布 + 统一 DataTable Panel | **符合** |
| SC 治理页表面与本地化 | SC Config/Compliance/Referential/Audit/Approvals/Permissions 卡片使用 `bodyClassName="p-0"` + `embedded` DataTable；Config 定义描述本地化并设置合理列宽；作用域/硬约束/外部只读使用 `Tag`，状态使用 `StatusInline`；SC PageHeader 增加模块 eyebrow | **符合**（截图审阅 `/sc/configmgmt` 中文描述与行高清晰） |
| Dialog/Drawer/Empty | Dialog overlay 改深蓝半透明、`shadow-overlay`、标题 17–18px；Empty 图标容器 40px 边框轻底、标题 15/600、说明 13、统一 secondary Button | **符合** |
| 回归门禁 | `npm run verify` PASS（3,446 keys / 30 Vitest / build:prod）；Playwright 143 passed；H2 UI smoke PASS；Maven compile + harness-check PASS（Trivy/gitleaks 缺失跳过） | **PASS** |

**本轮视觉审阅页面**：`/login`、`/oc/customers`、`/sc/configmgmt`（均确认字体层级、6px 几何、单层表格边框与控件一致性）。

**剩余边界（后续可选）**：Integration/AV/SC 部分页面徽章密度仍偏高；部分旧页面（如 SalesWorkspace 长流程、Saga Designer 复杂画布）保留页面专用交互样式，未纳入本轮整体重构；未引入像素级截图基线；外部环境门禁按 D-34 仍不可验证。

---

## 8. Round 4 自检补充（D-43）

**范围**：Integration 徽章减法与 Tabs、SC 治理表格徽章语义、Sales Workspace 页头、Saga Designer 标题、AV Lab 标记。

| 审美/一致性要求 | 实现与验证 | 自检结论 |
|---|---|---|
| Integration 卡片减少彩色胶囊 | 健康状态改 `StatusInline` 圆点+文本；来源/支付专属/只读/已绑定改中性 `Tag`（模拟来源金色 Tag）；环境移入次级元信息行；取消 hover 上浮/重阴影，图标容器改中性 36px 细边框 | **符合**（截图审阅 `/ic/landscape`：卡片秩序清晰、无胶囊泛滥） |
| Integration 顶部上下文条与 Tabs | Scope/环境改安静文本，OMS 健康用 `StatusInline` + `Tag`；Tab 条迁移共享 `Tabs`（深蓝下划线 + ink 600、方向键/Home/End、保留 `ic-tab-*`/`ic-panel-*`） | **符合** |
| SC 表格徽章语义 | 合规动作/类型/分类/角色/审计动作改中性 `Tag`，布尔启用/灰度和状态改 `StatusInline`，配置描述本地化与合理列宽（Round 3 已建立） | **符合** |
| Sales Workspace 品牌延续 | 页头增加 `交易` eyebrow + Display Serif H1、细线底部、quiet synthetic 文案，与 Orders/Workspace 同源；Group 受限态同步 | **符合**（截图审阅 `/commerce`） |
| Saga Designer / AV | Saga Designer 紧凑 H1 改 Display Serif；AV Lab 标记改金色 `Tag` | **符合** |
| 回归门禁 | `npm run verify` PASS（3,446 keys / 30 Vitest / build:prod）；Playwright 143 passed；H2 UI smoke PASS；Maven compile + harness-check PASS（Trivy/gitleaks 缺失跳过） | **PASS** |

**剩余边界**：本次未新增像素级截图基线（保持人工截图审阅 + DOM/计算样式断言）；`SalesWorkspace`/`Saga Designer` 的复杂画布与流程内部仍以功能稳定为先，未做结构性重排；外部环境门禁按 D-34 仍不可验证。

---

## 9. Round 5 自检补充（D-44）

**范围**：全站跨页巡检（H2 实时数据）、缺失 i18n key 修复、DC/DevPortal/AV/SC 路由 Tab 与 Service Registry 面板统一、Trace/AV/Developer 页头 eyebrow。

| 审美/一致性要求 | 实现与验证 | 自检结论 |
|---|---|---|
| 跨页巡检无溢出/异常 | 巡检 15 个代表路由：全部 `overflow=0`、6px 圆角、无 console/page error；H2 登录/工作区流程正常 | **符合** |
| 无裸 i18n key | 补齐 `menu.businessServices`、`devportal.eventsTitle`、`devportal.grpcTitle`；脚本校验 SideNav/routes 动态 key 在 zh/en 均无缺失；i18n parity 3,449 keys | **符合** |
| DC 页面标题/面包屑/Tab 一致 | PageHeader `Operations & Monitoring` eyebrow + `Infrastructure` / `Business Services` H1；路由 meta 与侧栏子项同名；路由 Tab 改深蓝下划线；zh `dc.title` 去除多余英文 | **符合**（截图审阅 `/dc/infra`、`/dc/services`） |
| Developer Portal / AV / Trace 页头 | 增加 `Developer` / `Operations & Trace` eyebrow；Developer Portal 路由 Tab 改深蓝下划线；AV 组内激活态改下划线；Trace 工作空间 meta 改安静文本 | **符合** |
| SC Service Registry | 主 Tab 改共享下划线风格（保留焦点/方向键与 dirty guard）；Services/Dependencies 去重复 Card 标题，改 `FilterBar + embedded DataTable` 单一面板 | **符合**（截图审阅 `/sc/services`） |
| 回归门禁 | `npm run verify` PASS（3,449 keys / 30 Vitest / build:prod）；Playwright 145 passed（新增迁移导航/i18n 用例）；H2 UI smoke PASS；Maven compile + harness-check PASS（Trivy/gitleaks 缺失跳过） | **PASS** |

**本轮视觉审阅**：`/ic/landscape`、`/commerce`、`/sc/services`、`/dc/infra`、`/devportal/apis`、`/av/waterfall`（页头层级、Tabs 下划线、Panel 单层边框、Tab 文案与侧栏/面包屑一致）。

**剩余边界**：未引入像素级截图基线；复杂画布/长流程内部（SalesWorkspace、Saga Designer）保持功能优先；外部环境门禁按 D-34 仍不可验证。

---

## 10. Round 6 自检补充（D-45）

| 要求 | 实现与验证 | 自检结论 |
|---|---|---|
| 页面标题统一放顶部 | 新增 `PageTitleContext`：`PageHeader` 注册标题，TopBar 渲染唯一 `h1`（小号 workspace › eyebrow + 20px Display Serif 标题）；内容区大标题块删除，保留 compact subtitle/meta/actions；Dashboard/Login 保留自身唯一 h1；Sales Workspace 改 PageHeader，Saga Designer 注册标题 | **符合**（截图审阅 `/workspace`、`/oc/orders`、`/policy`、`/sc/configmgmt`） |
| 输入框/下拉框尺寸统一 | Shared `Input/Select/TextArea/DatePicker` 维持 40px/6px/统一焦点；Workspace 筛选与 OC/SC/DC/Sales 原始控件归一为 40px/6px/hairline/focus-ring；Orders/Payment/Risk 短筛选宽度统一 `sm:w-48` | **符合**（关键表单截图与既有表单测试通过） |
| 无障碍/回归 | 每页仍保持唯一可见 `h1`（TopBar 或 Hero/Login），无横向溢出，亮/暗对比度通过；i18n 3,449 keys；Playwright 145 passed；H2 UI smoke、Maven compile、harness PASS | **PASS** |
| 技术路线决策 | 明确继续 Tailwind + tokens + shared primitives，不整体迁移 AntD（避免双设计系统/主题冲突/体积与全量重写成本）；后续仅按需引入 headless combobox/popover | **已记录** |

**剩余边界**：未引入像素级截图基线；极端复杂的长流程页面内部保持功能优先；外部环境门禁按 D-34 仍不可验证。

---

## 11. Round 7 自检补充（D-46）

| 分析问题 | 改造与验证 | 自检结论 |
|---|---|---|
| 销售工作区无当前步骤/下一步 | 顶部新增 5 阶段交易进度摘要（购物篮→部分结账→可信报价→订单→支付意图），基于真实状态显示当前/完成/待开始、ID 与“下一步”引导；当前区块边框强调 | **符合**（H2 smoke 销售全流程通过） |
| 无状态摘要、禁用态误导 | 禁用按钮统一中性灰底+灰字+cursor-not-allowed（共享 Button + 13 文件清理）；销售各步骤增加可见禁用原因 callout；seed 来源收进“数据来源”details | **符合** |
| 堆叠列表代替表格 | 待确认申请列表改标准表格（表头/StatusInline/mono ID/tabular 时间/操作列/共享 Button）；OrderDetail 遗留支付与风险复核同步改表格 | **符合** |
| 布局密度/表单宽度 | 销售步骤 1 改 3 列栅格扩大客户/门店/商品下拉宽度；标签统一 13px、控件 40px；原订单回读/连续性标为辅助工具/异常处理 | **符合** |
| 验证 | `npm run verify` PASS（3,478 keys / 30 Vitest / build:prod）；Playwright 145 passed；H2 UI smoke PASS（销售完整流程）；Maven compile + harness PASS | **PASS** |

**剩余边界**：Saga Designer 等复杂画布保持专业编辑器布局；像素级截图基线仍未引入；外部环境门禁按 D-34 仍不可验证。

---

## 12. Round 8 自检补充（D-47）

| 要求 | 改造与验证 | 自检结论 |
|---|---|---|
| 平台所有下拉统一自定义样式 | 新增 `SelectBase`（统一 40px 触发器、旋转 chevron、浮层列表、选中高亮+勾选、hover/active 态、右缘自动对齐、键盘导航/点外关闭、sidebar 深色变体）；`NativeSelect` 适配存量 `<select>` JSX 并保留原生代理；`Select` 原语同源重建 | **符合**（销售工作区与侧边栏截图目检） |
| 覆盖所有页面 | 15 个存量 `.tsx` 调用点 + Workspace 品牌/渠道筛选全部迁移；`grep "<select"` 仅剩 `SelectBase` 原生代理 | **符合** |
| 兼容既有测试/夹具 | 原生代理转发 `id/name/data-*` 与事件形态，修复 `ApprovalChainTestPage` `data-testid` 丢失导致的选择器失效；新增自定义 listbox Playwright 用例 | **符合**（Playwright 147 passed） |
| 门禁 | `npm run verify` PASS（3,478 keys / 30 Vitest / build:prod）；Playwright 147 passed；H2 UI smoke PASS；Maven compile + harness PASS | **PASS** |

**剩余边界**：Saga Designer 等复杂画布编辑器保留专用布局；外部环境门禁按 D-34 仍不可验证。

---

## 13. Round 9 自检补充（D-48）

| 要求 | 改造与验证 | 自检结论 |
|---|---|---|
| 每个页面顶部解释说明块去掉 | `PageHeader` 移除 `subtitle` 支持；所有页面调用点删除 subtitle（销售工作区、OC 全部 Tab、订单详情、风控复核、政策模拟、Saga、SC 各子页、集成、DC、开发者门户、Trace、AV、Workspace）；仅保留功能性 meta 与操作按钮 | **符合**（`/oc/products`、`/commerce`、`/workspace`、`/policy` 截图目检，标题下方不再出现解释性句子） |
| 头部布局不塌陷 | 无 meta/actions 时 `PageHeader` 返回 null；只有 actions 时按钮右对齐；有 meta 时图标仅随 meta 渲染；TopBar 唯一 h1 与面包屑保持不变 | **符合** |
| 测试/门禁 | 更新 Workspace 集团治理断言为 `groupScopeNotice`；`npm run verify` PASS（3,478 keys / 30 Vitest / build:prod）；Playwright 147 passed；H2 UI smoke PASS；Maven compile + harness PASS | **PASS** |

**剩余边界**：页面内功能性提示（表单/禁用原因/空态引导）保留；外部环境门禁按 D-34 仍不可验证。

---

## 14. Round 10 自检补充（D-49）

| 要求 | 改造与验证 | 自检结论 |
|---|---|---|
| 导航工作空间下方奇怪信息行 | 移除桌面/移动侧边栏工作空间选择器下方的 `品牌屋（Maison） · 合成数据` 元信息行，仅保留选择器与切换加载态（加载 spinner 仍保留） | **符合**（侧边栏截图目检，选择器与导航之间层级干净） |
| 功能不回退 | 工作空间切换、收起/展开、移动抽屉、选项下拉与权限导航逻辑未改动 | **符合**（Sidebar/Workspace 组件测试通过） |
| 门禁 | `npm run verify` PASS（3,478 keys / 30 Vitest / build:prod）；Playwright 147 passed；H2 UI smoke PASS；Maven compile + harness PASS | **PASS** |

**剩余边界**：外部环境门禁按 D-34 仍不可验证。

---

## 15. Round 11 自检补充（D-50）

| 要求 | 改造与验证 | 自检结论 |
|---|---|---|
| 删除页面头部 `品牌屋（Maison） · 合成数据` 等说明性元信息 | 移除 Policy、Workspace 头部 meta 与装饰图标；移除 Sales 头部数据来源折叠及报价区价格来源标签；移除 Trace 头部 Workspace scope 行；`PageHeader` 无 meta 时操作按钮右对齐 | **符合**（Policy/Workspace/Sales/Integration/Trace 截图目检：顶部干净，刷新按钮靠右） |
| 排查并清理平台其他同类出现位置 | Portal Home hero badge 仅保留工作空间名称；Integration 范围条去掉类型前缀与合成数据 Tag；WorkspaceOverview 卡片去掉类型行与合成数据、保留品牌数；侧边栏此前已清理（D-49） | **符合**（`grep workspace.synthetic` 无 UI 引用；仅保留事务结果内的功能性来源字段与订单状态 pills） |
| 测试/门禁 | 更新 Workspace 治理测试去掉 Synthetic 断言；`npm run verify` PASS（3,478 keys / 30 Vitest / build:prod）；Playwright 147 passed；H2 UI smoke PASS；Maven compile + harness PASS | **PASS** |

**剩余边界**：外部环境门禁按 D-34 仍不可验证；i18n 中保留未使用的旧 key 以兼容未来复用。

---

## 16. Round 12 自检补充（D-51）

| 要求 | 改造与验证 | 自检结论 |
|---|---|---|
| 审计并移除不必要的刷新按钮 | 删除平台所有通用 “刷新/Refresh” 手工按钮（销售工作区待确认列表、SC 配置/合规/参考数据/审计、Saga、服务注册三 Tab、AV 四视图、Trace、OC 六列表/订单/支付/风控/售后、订单详情、Workspace、DC、集成、政策模拟）；RuntimePanel 标题图标改为 Activity | **符合**（10 个主要路由 UI 扫描 `刷新/Refresh` 可见按钮均为 0） |
| 保留必要动作 | 仅保留错误态“重试/Retry”、业务语义查询命令（原订单/报价重新查询、库存同步、可用性重试查询）及开发者门户动态目录加载动作 | **符合** |
| 布局/测试/门禁 | 清理未使用按钮/图标/状态与解构变量；Playwright 断言刷新按钮已移除；`npm run verify` PASS（3,478 keys / 30 Vitest / build:prod）；Playwright 147 passed；H2 UI smoke PASS；Maven compile + harness PASS | **PASS** |

**剩余边界**：外部环境门禁按 D-34 仍不可验证；i18n 保留旧 key 以兼容。

---

## 17. Round 13 自检补充（D-52）

| 要求 | 改造与验证 | 自检结论 |
|---|---|---|
| 底部导航改为两个小图标按钮 | 侧边栏底部「获得支持」「收起导航」及旧环境徽章行整体移除；「收起导航/展开导航」变 40px 图标按钮放 TopBar 左侧（移动菜单右侧，桌面端显示）；「获得支持」变 40px HelpCircle 图标链接放 TopBar 右侧工具区（权限 `dp:api:view` 控制）；`DEV` 环境徽章移至 TopBar 工具区（lg+） | **符合**（桌面展开/收起、360px 移动端截图目检；移动端无溢出） |
| 交互/权限/状态保持 | 折叠状态持久化、无障碍名称、rail flyout、移动抽屉关闭与焦点恢复保持；移动端也可通过 TopBar 图标访问支持 | **符合**（sidebar-layout + accessibility-responsive 28 passed） |
| 测试/门禁 | 更新 sidebar-layout 断言支持在 header、折叠按钮在 header；`sidebar.environment` zh/en 词条新增（parity 3,479）；`npm run verify` PASS；Playwright 147 passed；H2 UI smoke PASS；Maven compile + harness PASS | **PASS** |

**剩余边界**：外部环境门禁按 D-34 仍不可验证。

---

## 18. Round 14 自检补充（D-53）

| 要求 | 改造与验证 | 自检结论 |
|---|---|---|
| 评估 TopBar 按钮必要性并精简 | 保留：全局搜索（⌘K）、获取支持图标（权限控制）、语言切换、账户菜单（头像/角色/退出）；删除：我的待办/我的收藏顶栏快捷链接（Dashboard 已有区块）；主题切换移入账户菜单（全尺寸可用）；DEV 环境标识移入账户菜单头部（Workspace · DEV） | **符合**（桌面 1440、移动 360 截图目检，无溢出；账户菜单展示主题与退出） |
| 功能与测试不回退 | 搜索、语言切换（H2 smoke）、支持链接权限、账户登出、移动抽屉/折叠/焦点恢复保持；sidebar-layout 增加 TopBar 不再有 My tasks/My favourites 断言 | **符合**（组件用例 7 passed） |
| 门禁 | `npm run verify` PASS（3,479 keys / 30 Vitest / build:prod）；Playwright 147 passed；H2 UI smoke PASS；Maven compile + harness PASS | **PASS** |

**剩余边界**：外部环境门禁按 D-34 仍不可验证。

---

## 19. Round 15 自检补充（D-54）

| 要求 | 改造与验证 | 自检结论 |
|---|---|---|
| 1. 检查工作空间切换功能与数据并修复问题 | H2 真栈验证三工作空间切换：token/tenant/maison/workspace 头、Workspace 能力/品牌/当前卡、Portal 数据、订单（VCA 空/ Cartier 列表）、政策生效版本（REL3792…/REL2157…）、集成绑定 OMS（Baison/Baozun）、销售参考数据（Client A/B）、Group 限制、折叠 rail 弹层、移动抽屉切换均正常。修复：切换不再删除上一工作空间 `ce:sales:*` 状态（Cartier 建篮→切 VCA→切回可恢复）；切换时先持久化 `current_workspace_id` 再清缓存/重挂载；在 `/oc/orders/:id` 切换工作空间自动返回 `/oc/orders` | **符合**（新增 workspace 切换 Playwright 用例通过；真栈脚本验证） |
| 2. 导航栏滚动不显示滚动条 | 桌面与移动侧边导航增加 `no-scrollbar`（`scrollbar-width:none` / `::-webkit-scrollbar{display:none}`），短视口下仍可滚动且无滚动条 | **符合**（computed `scrollbarWidth: none`，截图无滚动条） |
| 3. 一二级导航背景区分度 | 二级子菜单改为深色内嵌圆角面板（`bg-sidebar-alt/75` + 细边框 + 内边距），一级项保留侧栏底色；桌面和移动抽屉同步；子项文本/内边距微调 | **符合**（展开「交易」截图目检，层级清晰） |
| 门禁 | `npm run verify` PASS（3,479 keys / 30 Vitest / build:prod）；Playwright **149 passed**；H2 UI smoke PASS；Maven compile + harness PASS | **PASS** |

**剩余边界**：外部环境门禁按 D-34 仍不可验证。
