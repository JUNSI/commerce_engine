# Admin Console 左侧导航与严肃字体体系重规划（v2.0）

- **版本**: v2.0（替代 v1.0 壳层与字体部分；v1.0 数据/权限/门户卡片规划继续有效）
- **日期**: 2026-12-20
- **范围**: Admin Console 全局壳层重构（顶部二级导航 → 左侧导航）、中英文字体体系调整、Portal Home 与公共组件的布局/字重适配
- **当前基线**: `5fd14d04` / tag `v20261220-portal-shell`（v1.0 的深蓝顶栏 + 白色横向二级导航 + Portal Home 已落地）
- **关联文档**: `docs/archi/Admin-Console-Portal-Redesign-Plan_v1.0.md`、`docs/archi/Admin-Console-UX-Design-Review_v1.0.md`、`docs/development/DECISIONS.md` D-31/D-36/D-37/D-38
- **约束**: 只新增规划版本，不修改 v1.0；保留既有路由、RBAC 权限矩阵、Group/Maison 工作空间边界、真实数据原则、亮/暗主题 AA 对比度与全部自动化测试意图。

---

## 1. 调整结论

### 1.1 为什么要调整

v1.0 采用「深蓝全宽顶栏 + 白色横向二级导航 + 居中 Hero」的 ServiceNow 员工中心风格，视觉上更接近品牌门户，但作为日常高频使用的管理平台存在三个问题：

1. **导航层级不够稳定**：顶级模块横向排列在 1280px 以下需要横向滚动，下拉菜单在模块较多时容易遮挡内容；运营/治理类条目多时，横向导航扩展性差。
2. **壳层不够“管理平台”**：标准企业管理后台通常采用左侧固定导航承担信息架构，顶部栏只承担全局工具（面包屑、搜索、主题/语言、用户），用户对当前位置和模块分组有稳定预期。
3. **字体偏品牌展示、不够严肃**：当前 `Iowan Old Style / Baskerville / Palatino / Songti SC` 的展示衬线偏书籍/品牌画册感，混合中英文在 Hero、页面标题和卡片标题中显得装饰性偏强；正文 `Inter` 与中文系统字体缺少统一的正式感。

### 1.2 目标形态

- **壳层**：标准管理后台三段式结构——**左侧固定深蓝导航栏（248px，可收起为 72px 图标栏）+ 右侧白色顶部工具栏（64px）+ 冷灰画布内容区**；取消顶部横向二级导航。
- **门户首页**：保留 v1.0 的 Portal Home 数据、权限、收藏、Group 边界与 8/4 栅格，只调整 Hero 为内容区内收敛的横幅（不再跨栏贴边）、移除顶部二级导航占位、卡片标题改为更严肃的 Sans 字重体系。
- **字体**：英文使用 `IBM Plex Sans` / `Source Serif 4` / `IBM Plex Mono`，中文使用 `Source Han Sans SC / Noto Sans SC / PingFang SC` 与 `Source Han Serif SC / Noto Serif SC / Songti SC`；展示衬线仅限品牌字标与 Portal Hero，其余管理界面全部使用中性无衬线标题与正文，减少金色衬线标题的装饰性。
- **兼容性**：`nav[aria-label="Navigation"]`、各角色顶层菜单标签、`#workspace-switcher`、`data-testid="user-menu-button"`、`mobile-menu-button`、现有路由与权限判断全部保持不变；Group 仍然不发起商业 API 请求。

---

## 2. 全局壳层规划

### 2.1 桌面端结构（≥1280px）

```
┌──────────────────────┬──────────────────────────────────────────────────────────────┐
│ 左侧导航 248px        │ 顶部工具栏 64px（白色 / 暗色卡片面）                           │
│ ┌──────────────────┐ │ ┌──────────────────────────────────────────────────────────┐ │
│ │ R  RICHEMONT     │ │ │ 面包屑：工作空间 / 当前页面      [搜索 ⌘K] 待办 收藏 主题 语言 头像 │ │
│ │    Commerce Engine│ │ └──────────────────────────────────────────────────────────┘ │
│ ├──────────────────┤ │                                                              │
│ │ 工作空间 ▾        │ │  内容区（冷灰画布 #F3F5F7，max-width 1440px，padding 32px）      │
│ │ Richemont Group  │ │  ┌────────────────────────────────────────────────────────┐  │
│ ├──────────────────┤ │  │ Portal Hero（内容区内横幅，深蓝渐变 + 细金线，280–320px）  │  │
│ │ ▸ 概览            │ │  │ 欢迎语 h1 / 工作空间标签 / 搜索框 / 快捷动作 Chips          │  │
│ │ ▾ 交易            │ │  └────────────────────────────────────────────────────────┘  │
│ │    销售工作区      │ │  ┌──────────────────────────────┐ ┌─────────────────────┐  │
│ │    订单管理        │ │  │ 主栏 8 列                     │ │ 右栏 4 列             │  │
│ │    风控复核        │ │  │ 快捷入口 / 常用功能 / 推荐与最近 │ │ 我的事项 / 收藏 / 状态 │  │
│ │ ▸ 业务政策        │ │  └──────────────────────────────┘ └─────────────────────┘  │
│ │ ▾ 运营与追踪      │ │                                                              │
│ │ ▾ 系统治理        │ │                                                              │
│ │ ▾ 开发者          │ │                                                              │
│ ├──────────────────┤ │                                                              │
│ │ 获取支持  «收起   │ │                                                              │
│ └──────────────────┘ │                                                              │
└──────────────────────┴──────────────────────────────────────────────────────────────┘
```

**关键尺寸**

| 变量/区域 | 桌面端 | 说明 |
|---|---|---|
| `--sidenav-w` | `248px` | 展开态；`--sidenav-rail: 72px` 收起态 |
| `--topbar-h` | `64px` | 移动端可降为 `56px` |
| 品牌区高度 | `64px` | 与 TopBar 齐平，形成完整横向基线 |
| 内容最大宽度 | `1440px` | 居中；数据表格页使用满容器宽度 |
| 内容内边距 | `32px`（≥1280）/ `24px`（≥768）/ `16px`（<768） | 与 8/4 栅格间距 24px 配合 |
| 侧栏菜单项 | 一级 `40px`，二级 `36px`；移动端 `44px` | 触控目标与信息密度平衡 |
| 移除变量 | `--subnav-h`、`--shell-offset` 的二级导航部分 | 不再存在顶部二级导航 |

**布局实现**

- 根容器不再使用全宽固定 TopBar；改为左固定 Sidebar + 右侧内容列（`lg:pl-[var(--sidenav-current)]`）结构，Sidebar 独立滚动，TopBar `sticky/fixed top-0` 位于右侧内容列顶部。
- 内容列 `main` 顶部预留 `--topbar-h`；`ConsoleLayout` 移除 `PortalNav`，改为 `SideNav`。
- 收起状态写入 `localStorage`（`ce:ui.sidebar.collapsed`），刷新后保持；同时写入 `aria-expanded` 和按钮 `aria-label`（展开/收起导航）。
- 动效仅宽度/透明度过渡 `160ms`，遵守 `prefers-reduced-motion`。

### 2.2 左侧导航（SideNav）

**视觉**

- 背景使用现有深海军蓝 `--sidebar-bg: #0C3D5E`，顶部品牌区略深 `--sidebar-bg-alt: #082A44`，右侧 1px `--sidebar-border`；文字使用固定亮色 `--sidebar-ink` / `--sidebar-muted` / `--sidebar-gold`，避免暗色主题下自适应金色变暗导致对比度不足。
- 激活项：`--sidebar-active` 背景 + 左侧 3px 金色竖条 + 白色文字；父级激活仅显示金色图标/文字，不重复填充整块。
- 分组之间使用 1px 低透明度分隔线或 12px 间距；不放装饰性大图/卡片；图标统一 18px 线性图标，右侧 chevron 表示可展开。
- 侧栏顶部品牌区：`R` 单色徽标 + `RICHEMONT` 小号字标 + `Commerce Engine` 品牌字样（Display 衬线，仅此处使用）；收起态只保留 `R` 徽标。
- 品牌区下方为工作空间选择器：完整展示当前工作空间名称、类型（Maison/Group）与合成数据标记；桌面展开态为 `<select id="workspace-switcher" data-testid="workspace-switcher">`；收起态为压缩按钮 + 弹出选择层；移动端抽屉内提供 `#mobile-workspace-switcher`，与 `#workspace-switcher` 保持状态同步（避免重复 ID）。

**导航结构与权限**

沿用现有 `PortalNav.tsx` 中的 `MAISON_MENU / GROUP_MENU / SA_MENU` 与 `hasPermission/hasAnyPermission` 判断，不新增第二套权限表；迁移为 SideNav 的配置数组即可。

- **Maison 顶层分组**（必须全部保留可见标签，测试语义不变）：
  - `Overview`（单入口 → `/dashboard`）
  - `Commerce`（展开：Sales Workspace、Order Management、Product Management、Customer Management、Campaigns、After-Sales Management、Store Management、Payment Management、Risk Review）
  - `Channels & Boutiques`（`/workspace`）
  - `Business Policies`（`/policy`）
  - `Integration`（`/ic/landscape`）
  - `Operations & Trace`（展开：Transaction Trace、Waterfall、Replay、Reconciliation、Topology、Adapters、MTTR）
  - `System Governance`（展开：Approval Management、Audit Logs、Config Management、Referential Management）
  - `Developer`（展开：API Catalog、Playground、Events、gRPC Services）
- **Group 顶层分组**：`Group Overview`、`Maisons`、`Platform Capabilities`、`Integration Hub`、`Operations & Monitoring`（Infrastructure、Business Services）、`System Administration`（Service Registry、Saga Management、Config Management、Compliance Rules、Referential Management、Audit Logs、Approval Management、Permission Management）、`Developer`。
- **SA 顶层项**：`Sales Workspace`、`Order Management`；不显示 `Business Policies` 与任何治理菜单。

**交互**

- 桌面端：带子项的父级为 accordion 按钮（`aria-expanded` + `aria-controls`），点击展开/收起；当前路由所属父级自动展开并在路由变化时保持展开；不对父级做 hover 瞬时下拉，避免误触与遮挡。
- 叶子项使用 `NavLink`，`aria-current="page"`；子项缩进 16px，使用 2px 左侧引导线。
- 移动端抽屉：`<1024px` 使用左侧滑出抽屉（宽度 `min(300px, 86vw)`），默认所有分组展开或至少保证现有测试期望的入口可见；支持焦点陷阱、Escape 关闭、关闭后焦点回到 `mobile-menu-button`、锁定 body 滚动；保留 `nav[aria-label="Navigation"]`（桌面）与抽屉内导航标签。
- 收起态（1024–1279 默认或手动收起）：只展示图标，hover/focus 显示 tooltip；有子项时点击弹出右侧 flyout 菜单（支持键盘 Tab/Escape，点击外部关闭）。
- 侧栏底部固定区：`获取支持`（仅 `dp:api:view` 时显示，链到 DevPortal）、当前环境/版本弱化展示、桌面端收起/展开按钮；移动端显示关闭按钮。

### 2.3 顶部工具栏（TopBar）

| 区域 | 内容 |
|---|---|
| 左侧 | 移动端汉堡按钮 `mobile-menu-button`；桌面端导航收起按钮；面包屑（工作空间名称 / 当前模块或页面标题，来自 `routes.ts`） |
| 中部/右侧 | 全局搜索紧凑触发器（`GlobalSearch variant="nav"`，⌘K 仅由单一实例持有）；我的待办、我的收藏文本链接（`md+`）；主题切换、语言切换（保留原 aria-label）；用户菜单按钮 `data-testid="user-menu-button"` |
| 视觉 | 白色 `--surface-card` 背景 + 1px `--surface-border` 底边，深色文字；高度 64px；暗色主题使用深色卡片面 + 保持侧栏深蓝。不再重复展示 `RICHEMONT / Commerce Engine` 品牌字标（品牌区唯一在侧栏） |
| 移除 | 原深蓝顶栏中的工作空间切换器（迁移到侧栏）；原移动端 Bell 代替项改为清晰的“我的待办”链接/移动端用户菜单中可达；不显示无真实未读数的通知角标 |

保留现有用户菜单交互：role menu、ArrowUp/Down/Home/End、Escape 关闭并返回焦点、点击外部关闭。

### 2.4 响应式断点

| 断点 | 侧栏 | 顶栏 | 内容 |
|---|---|---|---|
| ≥1280 | 248px 展开（可收起 72px） | 64px，含面包屑 + 搜索 + 快捷链接 | 8/4 双栏；Hero 280–320px；padding 32px |
| 1024–1279 | 72px 图标栏默认，可临时展开为 248px 浮层/推挤 | 64px | 8/4 或 7/5；Hero 260–300px；padding 24px |
| 768–1023 | 隐藏，顶部汉堡打开左侧抽屉 | 56–64px，压缩快捷链接 | 单栏；Hero 240px；快捷入口 2–3 列 |
| 360–767 | 抽屉导航（含工作空间切换） | 56px：汉堡 + 面包屑 + 用户头像；搜索在 Hero/抽屉内 | 单栏；Hero 220px；常用功能 2×2；无页面级横向溢出 |

---

## 3. 字体体系重规划

### 3.1 设计原则

1. **严肃、克制、可读**：管理界面以中性、结构化、低情绪化的字形为主；不使用书籍感旧式衬线（移除 `Iowan Old Style`、`Baskerville`、`Palatino`、`Book Antiqua`、`Georgia` 作为首选）。
2. **英中配对明确**：英文优先 `IBM Plex Sans / Source Serif 4 / IBM Plex Mono`；中文优先思源系列（`Source Han Sans SC / Noto Sans SC`、`Source Han Serif SC / Noto Serif SC`），系统回退 `PingFang SC / Microsoft YaHei / Hiragino Sans GB`、`Songti SC`。
3. **衬线降级为品牌点睛**：展示衬线只用于品牌字标（`Commerce Engine`、登录品牌锁定、侧栏品牌）与 Portal Hero 欢迎 `h1`；其余页面 `h1`、卡片标题、弹窗标题、表单、表格、导航全部 Sans。
4. **字重收敛**：仅使用 400 / 500 / 600 三档；标题最高 600，不使用 700/800 粗黑；中文不使用斜体与伪粗体。
5. **不引入运行时外链字体**：英文展示/正文字体自托管于 `admin-console/public/fonts/`（`woff2`，`font-display: swap`，仅 latin 子集，体积约 60–90KB）；中文优先系统思源/苹方/微软雅黑，若后续要求跨平台完全一致，再按 `unicode-range` 分包自托管常用字子集；禁止 Google Fonts/CDN 请求。

### 3.2 字体 Token（Tailwind `fontFamily` 与 CSS 变量）

| Token | 字体栈 | 用途 |
|---|---|---|
| `--font-sans` / `font-sans` | `"IBM Plex Sans", "Source Han Sans SC", "Noto Sans SC", "PingFang SC", "Microsoft YaHei", "Hiragino Sans GB", "Helvetica Neue", Arial, sans-serif` | 全局正文、导航、按钮、表单、表格、页面 `h1`、卡片标题 |
| `--font-display` / `font-display` | `"Source Serif 4", "Source Han Serif SC", "Noto Serif SC", "Songti SC", "STSong", SimSun, serif` | 仅品牌字标、登录品牌锁定、Portal Hero 欢迎 `h1` |
| `--font-mono` / `font-mono` | `"IBM Plex Mono", "SFMono-Regular", Menlo, Consolas, "Liberation Mono", monospace` | 订单号、引用编号、API 路径、代码/YAML |

**自托管文件（建议）**

- `public/fonts/ibm-plex-sans-latin-400.woff2`、`-500.woff2`、`-600.woff2`
- `public/fonts/source-serif-4-latin-600.woff2`
- `public/fonts/ibm-plex-mono-latin-400.woff2`
- `public/fonts/LICENSES.md`（OFL 授权说明）
- `index.css` 中 `@font-face` 仅声明上述 latin 字体，`unicode-range: U+0000-00FF...`，中文自动回落到系统思源黑体/宋体；`index.html` 只预加载首屏必需的 `ibm-plex-sans-latin-400/500` 或 `source-serif-4-latin-600`（按构建后首屏 LCP 评估，避免过度 preload）。

### 3.3 字号、字重与行高规范

| 层级 | 字体 | 字号/行高（桌面） | 移动端 | 字重 | 字距 |
|---|---|---|---|---|---|
| 品牌字标 `Commerce Engine` | Display | 18–19px / 1.2 | 16px | 600 | 0.01em |
| Portal Hero 欢迎 `h1` | Display | 34–36px / 1.25 | 24–26px / 1.3 | 600 | 0（中文不收紧；拉丁 -0.01em） |
| 页面 `h1`（PageHeader） | Sans | 24–26px / 1.35 | 20–22px | 600 | 0 |
| 区块/卡片标题 | Sans | 16–18px / 1.4 | 16px | 600 | 0 |
| 弹窗/抽屉标题 | Sans | 17–18px / 1.4 | 16px | 600 | 0 |
| 导航一级/二级 | Sans | 14px / 1.4 | 14px | 500（激活 600） | 0 |
| 导航分组眉题 | Sans | 12px / 1.2 | 12px | 600 | 0.08em（英文大写；中文不强制大写） |
| 正文/表格正文 | Sans | 14px / 1.65 | 14px / 1.65 | 400 | 0 |
| 次要说明/元数据 | Sans | 12–13px / 1.55 | 12–13px | 400/500 | 0 |
| 数字/金额 | Sans | 与正文一致，`font-variant-numeric: tabular-nums` | 同左 | 500/600 | 0 |
| 编号/API/代码 | Mono | 12–13px / 1.5 | 12px | 400 | 0 |
| 按钮/控件标签 | Sans | 14px / 1.4 | 14px | 500/600 | 0 |

**全局排版约定**

- 中文正文不使用负字距；取消 `h1..h4 { letter-spacing: -0.01em }` 对中文的全局影响，仅对英文展示标题使用 `-0.01em`。
- 正文 `font-feature-settings: "kern" 1;` 数字统一 `tabular-nums`；订单号/引用/API 路径保持 mono。
- 不使用 `text-transform: uppercase` 作用于中文；英文眉题才使用大写 + 0.08em 字距。
- 卡片/区块标题颜色改为 `--surface-ink`（深炭蓝/暗色亮灰），**不再使用古铜金作为标题文字颜色**；古铜金只保留在激活指示条、品牌徽标、Hero 点缀、细分割线、焦点/选中描边与极少量眉题装饰上。
- 页面正文中减少 18px 以上粗体与衬线混排；Hero 是唯一允许大号衬线的业务页面区域。

### 3.4 组件级改造清单

| 组件/文件 | 改造 |
|---|---|
| `src/index.css` | 新增 `--font-sans/--font-display/--font-mono`；替换 body 与 heading 默认；`@font-face` 本地字体；调整 `--topbar-h:64px`、`--sidenav-w:248px`、`--sidenav-rail:72px`；移除二级导航变量与 `PortalNav` 相关定位样式 |
| `tailwind.config.js` | 更新 `fontFamily` 三组栈；保持现有颜色/圆角/阴影 token；如需可增加 `fontSize` 语义项 |
| `ConsoleLayout.tsx` | 重写为 Sidebar + TopBar + main 结构；移除 `PortalNav` import；保留 skip link；管理收起状态与移动端抽屉状态 |
| 新建 `src/components/layout/SideNav.tsx` | 左侧导航（桌面展开/收起 rail/flyout + 移动抽屉）；复用现有权限菜单配置；`nav[aria-label="Navigation"]`、`#workspace-switcher`；焦点陷阱与路由激活 |
| `TopBar.tsx` | 改为白色工具栏：面包屑、收起/汉堡按钮、搜索触发器、待办/收藏链接、主题/语言、用户菜单；移除品牌重复与工作空间下拉（迁入 SideNav）；保留全部测试选择器与 aria-label |
| `PortalNav.tsx` | 迁移完成后删除，避免双导航维护 |
| `PortalHomePage.tsx` | Hero 去掉负 margin 跨栏贴边，改为内容区内收敛横幅；降低装饰纹理/圆圈存在感；Hero 标题使用新 Display 字体；快捷入口/常用功能标题改 Sans 600；全部真实查询、收藏、Group 边界逻辑保持不变 |
| `PortalPanel.tsx` | 标题从金色衬线改为 `font-sans text-[16px] font-semibold text-surface-ink`，可保留 2px 金色左侧细线或小号金色眉题作为品牌点缀 |
| `PageHeader.tsx`、`Card.tsx`、`Login.tsx` | 页面/卡片/弹窗标题切换新 Sans 600；登录品牌区域保留 Display 字体锁定；检查行高与中文换行 |
| `IntegrationCard.tsx` 等业务卡片标题 | 从 `font-display` 切换为 Sans 600，避免局部衬线残留 |
| `src/config/routes.ts` | 保持路由元数据；更新注释指向 `SideNav.tsx`；面包屑根据 workspace + route meta 生成 |

---

## 4. Portal Home 适配细节

- **拓扑不变**：仍复用现有独立 React Query（risk/continuity/approvals/care/orders/policy/integration/services/audit）与 Group 白名单；不改数据请求逻辑，确保既有 Group 无商业 API、失败 `—` + 重试、收藏持久化与登出清理行为不回退。
- **Hero 收敛**：
  - 位置：内容区顶部第一块，去掉 `-mx-4/-mx-6/-mx-8` 与负 `mt`，改为 `rounded-md` 内嵌横幅；桌面高度约 `280–320px`，移动端约 `220px`。
  - 背景：保留深蓝渐变 + 极细网格；金色屋顶/圆圈装饰透明度降低到不抢主内容（或移除屋顶线稿），避免门户首页看起来像营销页。
  - 内容：欢迎 `h1` 使用新 Display（`Source Serif 4` / `Source Han Serif SC`）34–36px 600；工作空间标签与快捷 Chips 使用 Sans；搜索框保持居中胶囊（54px 高），保留 ⌘K 与 Group 提示。
  - 内容与 Hero 之间取消重叠负 margin，使用 24px 常规间距；8/4 栅格与卡片间距 24px。
- **卡片标题**：全部改 Sans 600；PortalPanel 标题色改为深色墨色，金色只做细线/小眉题；页面中不再出现古铜金大标题。
- **侧栏与 Portal Home 的联动**：顶栏“我的待办/我的收藏”锚点仍跳到 `#my-items` / `#my-favourites`；左侧导航点击分组项跳转既有路由；移动端抽屉关闭后回到汉堡按钮焦点。

---

## 5. 实施步骤（建议提交拆分）

1. **Tag 基线**：在 `v20261220-portal-shell` 之后、动手前打 `v20261220-pre-sidebar-shell`。
2. **提交 1：字体与设计 token**
   - 添加本地字体文件/授权说明、`font-sans/display/mono`、字号/字重规范、`index.css` + `tailwind.config.js`；
   - 更新 PageHeader/Card/PortalPanel/Login/业务卡片等标题字体使用；先跑 `npm run verify` 与对比度检查。
3. **提交 2：左侧导航壳层**
   - 新增 `SideNav.tsx`，重写 `ConsoleLayout.tsx` + `TopBar.tsx`，保留权限菜单配置与移动抽屉；
   - 删除 `PortalNav.tsx`；
   - 更新 `role-permissions.spec.ts`/新增 `sidebar-layout.component.spec.ts`、`accessibility-responsive` 断点与暗色对比度检查。
4. **提交 3：Portal Home 收敛与回归**
   - 调整 Hero 尺寸/边距/装饰、卡片标题与栅格间距；
   - 跑全量 Playwright、H2 `run-ui-smoke.mjs`、`npm run verify`、`./mvnw clean compile`、`make harness-check`；
   - 更新 `docs/development/DECISIONS.md`（新增 D-39）与 `docs/development/ADMIN_CONSOLE_REMEDIATION_STATUS.md`，打标签 `v20261220-sidebar-shell`。

**回滚**：全部为前端壳层/样式/组件改动，无数据库与后端接口变更；通过上述 tag 或 git revert 可逐提交回退。保留旧 `PortalNav.tsx` 到提交 2 完成前，确保切换可快速恢复。

---

## 6. 验证与验收标准

### 6.1 结构与权限

- [ ] 桌面端 ≥1280px 左侧固定导航展开宽 248px；可收起为 72px 且刷新保持；顶部工具栏高 64px；无顶部横向二级导航。
- [ ] 1024–1279px 默认 72px 图标 rail，可展开；<1024px 使用左侧抽屉并支持焦点陷阱、Escape、关闭返回焦点。
- [ ] `nav[aria-label="Navigation"]` 保留；Maison/Group/SA 顶层标签与权限裁剪保持既有测试期望；Group 仍无商业请求；SA 不显示 Business Policies。
- [ ] `#workspace-switcher` 在桌面侧栏可见且可切换；移动端抽屉内切换后状态与桌面 switcher 同步；`user-menu-button`、`mobile-menu-button` 及语言/主题 aria-label 不变。
- [ ] 所有既有页面路由、按钮、面包屑与新导航高亮一致；当前父级自动展开。

### 6.2 字体与视觉

- [ ] 全局正文/导航/标题为 `IBM Plex Sans` + 中文思源黑体/苹方/微软雅黑回退；品牌与 Hero 为 `Source Serif 4` + 中文思源宋体/宋体回退；编号为 `IBM Plex Mono`。
- [ ] 应用中不再以 `Iowan Old Style`、`Baskerville`、`Palatino`、`Book Antiqua` 作为首选字体；除品牌字标与 Portal Hero 外，页面/卡片/弹窗标题不再使用 `font-display`。
- [ ] 仅使用 400/500/600 字重；无中文斜体/伪粗体；中文正文无负字距；卡片标题不再使用金色文字。
- [ ] 无外部字体网络请求；本地字体 `font-display: swap`；首屏无不可见文字（FOIT）。
- [ ] 亮/暗主题所有关键页面通过现有 WCAG AA 对比度检查；固定深蓝侧栏只使用固定亮色 token。

### 6.3 响应式与自动化门禁

- [ ] 360/390/768/1024/1280/1440 所有代表路由无页面级横向溢出，单 `h1`、控件可访问名称、无重复 ID。
- [ ] `npm run verify`（i18n parity、hygiene、tsc、Vitest、build:prod）通过。
- [ ] Playwright 全量（既有 129 + 新增侧栏/字体/响应式用例）通过。
- [ ] 本地 H2 `node scripts/run-ui-smoke.mjs` 在新壳层下全流程通过（登录/工作空间切换/政策/集成/销售/追踪/403/语言/响应式/登出）。
- [ ] `./mvnw clean compile -Dmaven.test.skip=true` 与 `make harness-check` 通过；Trivy/gitleaks 缺失仍按 D-34 边界说明。
- [ ] 不提交 `services/auth-forwarder-service/dump.rdb`；不修改 v1.0 计划文件。

---

## 7. 布局骨架示意

```
Desktop ≥1280
+----------------------+--------------------------------------------------------------+
| R  RICHEMONT         | 工作空间 / 当前页面      [搜索 ⌘K]  我的待办  我的收藏  主题 语言 头像 |
|    Commerce Engine   |--------------------------------------------------------------+
|----------------------|                                                              |
| 工作空间 [Richemont ▾]|  ┌────────────────────────────────────────────────────────┐  |
|----------------------|  │ Portal Hero 280–320px：欢迎回来，{name}，今天想处理什么？  │  |
| ▸ 概览               |  │ [ 搜索订单、报价、客户、政策、API… ]  [快捷动作 Chips]       │  |
| ▾ 交易               |  └────────────────────────────────────────────────────────┘  |
|   销售工作区          |  ┌───────────────────────────────┐  ┌─────────────────────┐  |
|   订单管理            |  │ 快捷入口（3 列封面卡）           │  │ 我的事项（真实计数）  │  |
|   风控复核            |  │ 常用功能（4 列磁贴 + ♡）         │  │ 我的收藏             │  |
| ▸ 业务政策           |  │ 推荐与最近                      │  │ 平台状态             │  |
| ▸ 集成               |  └───────────────────────────────┘  └─────────────────────┘  |
| ▾ 运营与追踪          |                                                              |
| ▾ 系统治理           |                                                              |
| ▾ 开发者             |                                                              |
|----------------------|                                                              |
| 获取支持      «收起   |                                                              |
+----------------------+--------------------------------------------------------------+
```

### 字体渲染示例（中英混排）

- 品牌/ Hero（Display Serif，600）：`Commerce Engine` / `欢迎回来，admin，今天想处理什么？`
- 页面/卡片（Sans，600）：`订单管理` / `Risk Review` / `快捷入口` / `Platform status`
- 正文（Sans，400）：`当前工作空间仅展示已授权的业务数据与治理范围。`
- 编号（Mono，400）：`ORD-20261219001`、`REL-ACTIVE-001`
