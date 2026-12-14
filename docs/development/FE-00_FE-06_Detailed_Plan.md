# Commerce Engine · FE-00 ~ FE-06 前端组件化开发详细计划

> **版本**：v1.0 | **日期**：2026-12-14 | **依据**：COLLEAGUE-HANDOFF.md (dev-juli) + D-12/D-13/D-15 Roadmap 评估
> **基线分支**：`dev-juli` (b9ee5008) | **总估算**：14.5 人日（含 FE-00 基础设施）
> **前置条件**：FE-01A/FE-01B 已交付（contrib/p0-10-inbox-acceptance, contrib/p0-18-governance-ui）

---

## 0 计划变更说明（vs COLLEAGUE-HANDOFF.md 原序）

| 变更项 | 原文档 | 本计划 | 理由 |
|--------|--------|--------|------|
| **新增 FE-00** | 无 | 前置基础设施包（1d） | 避免每个工作包重复解决相同问题 |
| **FE-02 拆分** | 单包 2-3d | FE-02a(1.5d) + FE-02b(1.5d) | 允许部分并行，降低关键路径长度 |
| **FE-04 提前** | 第 4 位 | 第 3 位（紧接 FE-02） | 依赖轻、与现有 IC 页面匹配度高 |
| **FE-05 置后** | 第 4 位 | 第 5 位 | 后端规则引擎依赖重，等待主线进展 |
| **FE-06 收尾** | 第 6 位 | 第 6 位（不变） | 作为汇总回归，自然放末尾 |

**关键路径**：FE-00 → FE-02a → FE-02b → FE-04 → FE-03 → FE-05 → FE-06
**可并行**：FE-02b 与 FE-04 部分重叠；FE-03 与 FE-05 在数据层就绪前可并行开发 UI。

---

## FE-00 · 基础设施前置包

> **目标**：建立所有后续工作包共享的基础能力，避免重复建设。
> **估算**：1 人日 | **分支**：`contrib/fe-00-infrastructure`

### FE-00-01 组件测试基础设施（0.3d）

**任务**：将 FE-01B 验证过的 Playwright 组件测试配置合入主代码基线。

| # | 动作 | 文件 | 验收标准 |
|---|------|------|----------|
| 1 | 新增 `chromium-components` project | `admin-console/playwright.config.ts` | `npm run test:ui:list` 能列出组件测试文件 |
| 2 | 新增组件测试命令 | `admin-console/package.json` | `test:ui:components` 命令存在且可执行 |
| 3 | 创建 fixture 模板 | `admin-console/e2e/fixtures/_template.tsx` | 模板含 mount/cleanup/unmount 三阶段 |
| 4 | 验证配置 | — | `npm run test:ui:components -- --list` 输出非空 |

**不修改**：现有 `chromium` E2E project；现有 `.auth/setup` 流程。

### FE-00-02 业务组件目录结构（0.2d）

**任务**：按 FE-03~06 的需求预建目录，建立命名规范。

```
admin-console/src/components/business/
├── workspace/          # FE-03: 工作空间与品牌
├── capability/         # FE-03: 渠道矩阵与授权
├── integration/        # FE-04: 集成全景与连接
├── policy/             # FE-05: 政策模拟与比较
└── trace/              # FE-06: 交易追踪与时间线
```

| # | 动作 | 验收标准 |
|---|------|----------|
| 1 | 创建上述目录 | `ls` 确认目录存在 |
| 2 | 创建每个目录的 `index.ts` 导出文件 | 空导出即可，预留接口 |
| 3 | 更新目录文档 | `admin-console/src/components/business/README.md` 说明各目录职责 |

### FE-00-03 Design Tokens 与设计变量（0.3d）

**任务**：提取现有代码中的硬编码值为可复用的 design tokens。

| Token 类别 | 当前硬编码位置 | 目标位置 |
|-----------|--------------|----------|
| 颜色（状态/品牌/语义） | 各组件内联 Tailwind 类 | `src/tokens/colors.ts` |
| 间距（卡片/表格/表单） | 各组件 `gap-*` / `p-*` | `src/tokens/spacing.ts` |
| 字体（标题/正文/数字） | `index.css` body font | `src/tokens/typography.ts` |
| 断点（响应式） | 无统一标准 | `src/tokens/breakpoints.ts` |
| 动画（过渡/加载） | 无统一标准 | `src/tokens/animation.ts` |

**验收标准**：
- [ ] `src/tokens/` 目录存在且含上述 5 个文件
- [ ] 至少 3 个现有组件（EmptyState, DegradedBanner, DataTable）引用 tokens 替代硬编码值
- [ ] `npm run build:prod` 成功，无类型错误

### FE-00-04 i18n 词条预占位（0.2d）

**任务**：为 FE-03~06 预定义 i18n namespace 和 key 规范，避免各包翻译不一致。

**新增 namespace**：

```json
// zh.json / en.json
{
  "workspace": {
    "title": "工作空间",
    "group": "集团",
    "maison": "品牌",
    "brand": "品牌",
    "channel": "渠道",
    "authorization": "授权状态",
    "authorized": "已授权",
    "inherited": "继承",
    "disabled": "停用",
    "restricted": "受限",
    "unavailable": "暂不可用",
    "unsupported": "不支持"
  },
  "integration": {
    "title": "集成全景",
    "connection": "连接",
    "operation": "操作",
    "source": "来源",
    "version": "版本",
    "healthStatus": "健康状态",
    "switchOver": "切换",
    "timeout": "超时",
    "recovery": "恢复"
  },
  "policy": {
    "title": "政策模拟",
    "draft": "草稿",
    "online": "线上",
    "simulation": "模拟",
    "result": "结果",
    "eligible": "符合",
    "ineligible": "不符合",
    "reason": "原因",
    "restriction": "限制"
  },
  "trace": {
    "title": "交易追踪",
    "timeline": "时间线",
    "quote": "报价",
    "policy": "政策",
    "connection": "连接",
    "outcome": "结果",
    "allowedActions": "允许动作",
    "stockout": "缺货",
    "timeout": "超时",
    "pendingConfirmation": "待确认",
    "paymentUnknown": "支付未知",
    "success": "成功"
  }
}
```

**验收标准**：
- [ ] `zh.json` 和 `en.json` 新增上述 namespace，无重复 key
- [ ] 现有 `ic`, `oc`, `sc`, `dc`, `av` namespace 不受破坏
- [ ] `npm run check:api-data` 通过（若有 i18n key 检查）

---

## FE-02a · 控制台框架骨架

> **目标**：建立可复用的 Layout 层（顶部栏 + 可收起导航 + 设计变量）。
> **估算**：1.5 人日 | **分支**：`contrib/fe-02a-console-skeleton`
> **依赖**：FE-00（基础设施）

### FE-02a-01 顶部栏组件 TopBar（0.5d）

**任务**：新建 `src/components/layout/TopBar.tsx`，替换/扩展现有 AppMenu 的顶部区域。

**Props 接口**：

```typescript
interface TopBarProps {
  workspaceSelector?: React.ReactNode  // FE-02b 注入
  environmentBadge?: 'dev' | 'sit' | 'pre' | 'prod'
  languageSwitcher?: React.ReactNode
  userMenu?: React.ReactNode
  onMenuToggle?: () => void  // 触发导航收起/展开
}
```

**行为要求**：
- [ ] 顶部栏固定（`fixed top-0`），高度 56px
- [ ] 左侧：Logo + 环境标识（dev/sit 为橙色 badge，pre 为蓝色，prod 为绿色）
- [ ] 中间：页面标题（从 `PAGE_HEADERS` 读取）
- [ ] 右侧：语言切换（中/英）、用户头像下拉（含退出）
- [ ] 汉堡按钮（仅移动端显示，收起/展开左侧导航）

**验收标准**：
- [ ] Playwright 组件测试：渲染 TopBar，断言环境 badge 颜色正确
- [ ] 键盘可访问：Tab 顺序为 Logo → 标题 → 语言 → 用户 → 菜单

### FE-02a-02 可收起导航 SideNav（0.5d）

**任务**：重构 `AppMenu.tsx` 的导航部分，支持收起/展开状态。

**状态管理**：
- 收起宽度：64px（仅显示图标）
- 展开宽度：240px（图标 + 文字）
- 状态持久化：`localStorage.setItem('sidenav-collapsed', 'true' | 'false')`
- 动画过渡：CSS transition 200ms ease-in-out

**行为要求**：
- [ ] 点击汉堡按钮切换收起/展开
- [ ] 收起状态下，鼠标 hover 菜单项显示 tooltip（文字标签）
- [ ] 当前路由高亮（背景色变化）
- [ ] 支持多级菜单（如 IC 下有 OMS/Adapter/Pay/Logistics 等）

**验收标准**：
- [ ] 组件测试：切换收起/展开，断言宽度变化
- [ ] 组件测试：持久化验证（localStorage 读写）
- [ ] 组件测试：当前路由高亮正确

### FE-02a-03 Layout 组合与全局状态（0.5d）

**任务**：新建 `src/components/layout/ConsoleLayout.tsx`，组合 TopBar + SideNav + Content。

**结构**：

```tsx
<ConsoleLayout>
  <TopBar onMenuToggle={toggleSideNav} />
  <div className="flex pt-14"> {/* 56px top bar */}
    <SideNav collapsed={collapsed} />
    <main className="flex-1 p-6 overflow-auto">
      {children}
    </main>
  </div>
</ConsoleLayout>
```

**行为要求**：
- [ ] 内容区域自动适应 SideNav 宽度变化
- [ ] 全局加载态（页面切换时显示 skeleton）
- [ ] 全局错误边界（捕获渲染错误，显示 DegradedBanner）

**验收标准**：
- [ ] App.tsx 使用 ConsoleLayout 包裹所有 ProtectedRoute
- [ ] 页面切换时无布局闪烁
- [ ] Playwright E2E：登录后导航到各页面，断言布局正确

---

## FE-02b · 工作空间与环境标识

> **目标**：实现工作空间选择器、环境标识、语言切换的业务逻辑。
> **估算**：1.5 人日 | **分支**：`contrib/fe-02b-workspace-env`
> **依赖**：FE-02a（控制台骨架）

### FE-02b-01 工作空间选择器 WorkspaceSelector（0.6d）

**任务**：新建 `src/components/business/workspace/WorkspaceSelector.tsx`。

**Props 接口**：

```typescript
interface WorkspaceSelectorProps {
  workspaces: Workspace[]           // 当前用户授权的工作空间列表
  currentWorkspaceId?: string       // 当前选中的工作空间
  onChange: (workspaceId: string) => void
  disabled?: boolean
}

interface Workspace {
  id: string
  name: string
  type: 'group' | 'maison'
  brands?: { id: string; name: string }[]
}
```

**行为要求**：
- [ ] 下拉选择器展示工作空间名称（Group/Maison 用不同图标区分）
- [ ] 选择后触发 `onChange`，并写入 `localStorage`（`current_workspace_id`）
- [ ] 切换工作空间后，刷新当前页面数据（React Query `invalidateQueries`）
- [ ] 无授权工作空间时，显示 EmptyState（"无可用工作空间"）

**验收标准**：
- [ ] 组件测试：选择工作空间，断言 `onChange` 被调用且参数正确
- [ ] 组件测试：切换后不残留旧选择（localStorage 更新）
- [ ] 组件测试：无授权时显示 EmptyState

### FE-02b-02 环境与语言标识（0.4d）

**任务**：在 TopBar 中接入环境 badge 和语言切换。

**环境标识规则**：

| 环境 | Badge 颜色 | 显示文本 |
|------|-----------|---------|
| dev | amber | DEV |
| sit | orange | SIT |
| pre | blue | PRE |
| prod | green | 无 badge（隐藏，避免视觉干扰） |

**语言切换**：
- [ ] 切换语言时调用 `i18n.changeLanguage()`
- [ ] 切换后刷新当前页面（不丢失输入状态）
- [ ] 语言偏好持久化到 `localStorage`

**验收标准**：
- [ ] 组件测试：环境 badge 颜色与环境变量一致
- [ ] 组件测试：语言切换后 i18n 语言码正确
- [ ] E2E：切换语言后页面文字变化，URL 参数无变化

### FE-02b-03 全局状态与上下文（0.5d）

**任务**：新建 `src/contexts/ConsoleContext.tsx`，管理工作空间、环境、语言等全局状态。

```typescript
interface ConsoleState {
  workspaceId: string | null
  environment: 'dev' | 'sit' | 'pre' | 'prod'
  language: 'zh' | 'en'
  sideNavCollapsed: boolean
}

type ConsoleAction =
  | { type: 'SET_WORKSPACE'; payload: string }
  | { type: 'SET_LANGUAGE'; payload: 'zh' | 'en' }
  | { type: 'TOGGLE_SIDENAV' }
```

**验收标准**：
- [ ] 所有页面可通过 `useConsole()` hook 访问全局状态
- [ ] 状态变更触发相关组件重渲染
- [ ] 页面刷新后状态从 localStorage 恢复

---

## FE-04 · 集成全景与详情

> **目标**：展示系统集成的连接状态、操作记录、版本信息。
> **估算**：1.5 人日 | **分支**：`contrib/fe-04-integration-landscape`
> **依赖**：FE-02a（布局骨架）
> **对应主线**：D-15 AV-013（适配器画廊活数据）+ D-12 R3-1117（IC 页）

### FE-04-01 集成连接卡片 IntegrationCard（0.4d）

**任务**：新建 `src/components/business/integration/IntegrationCard.tsx`。

**Props 接口**：

```typescript
interface IntegrationCardProps {
  id: string
  name: string                    // 连接名称（如 "OMS-Baison"）
  type: 'oms' | 'payment' | 'logistics' | 'sap' | 'crm' | 'channel'
  status: 'healthy' | 'degraded' | 'unhealthy' | 'disabled'
  version: string                 // 契约版本
  lastOperation?: {
    action: string
    timestamp: string
    success: boolean
  }
  onSwitchOver?: () => void      // 切换操作（仅 OMS 类型）
  onViewDetail?: () => void
}
```

**行为要求**：
- [ ] 卡片展示：图标 + 名称 + 版本 badge + 状态指示灯
- [ ] 健康状态：绿色（healthy）、黄色（degraded）、红色（unhealthy）、灰色（disabled）
- [ ] 点击卡片展开 Drawer 展示详情（复用 `ui/Drawer.tsx`）
- [ ] OMS 类型卡片显示"切换"按钮（双 OMS 场景）

**验收标准**：
- [ ] 组件测试：各状态颜色正确
- [ ] 组件测试：点击卡片触发 `onViewDetail`
- [ ] 组件测试：OMS 卡片显示切换按钮，其他类型不显示

### FE-04-02 集成全景视图 IntegrationLandscape（0.5d）

**任务**：新建 `src/components/business/integration/IntegrationLandscape.tsx`，卡片网格 + 拓扑图双模式。

**Props 接口**：

```typescript
interface IntegrationLandscapeProps {
  integrations: IntegrationCardProps[]
  viewMode: 'grid' | 'topology'
  onIntegrationClick: (id: string) => void
  onSwitchOver: (fromId: string, toId: string) => void
}
```

**行为要求**：
- [ ] Grid 模式：响应式卡片网格（≥1280px 4列，≥768px 2列，<768px 1列）
- [ ] Topology 模式：使用 `@xyflow/react` 渲染拓扑图（节点=集成，边=依赖关系）
- [ ] 筛选器：按类型（OMS/Pay/Logi/SAP）筛选
- [ ] 搜索：按名称模糊搜索

**验收标准**：
- [ ] 组件测试：切换 viewMode，断言渲染内容变化
- [ ] 组件测试：筛选后只显示匹配卡片
- [ ] 组件测试：两个 OMS 切换时触发 `onSwitchOver`

### FE-04-03 详情抽屉 IntegrationDetailDrawer（0.3d）

**任务**：新建详情抽屉组件，展示单个集成的完整信息。

**内容区域**：
- [ ] 基本信息：名称、类型、版本、状态
- [ ] 连接配置：端点、超时、重试策略（密钥脱敏显示）
- [ ] 操作记录：最近 10 条操作的列表（时间、动作、结果）
- [ ] 健康指标：成功率、P99 延迟（如有数据）

**验收标准**：
- [ ] 组件测试：Drawer 打开/关闭动画正确
- [ ] 组件测试：密钥字段显示为 `***`（不脱敏直接失败）
- [ ] 组件测试：操作记录按时间倒序排列

### FE-04-04 页面接入与路由（0.3d）

**任务**：在 IC 页面下新增"集成全景"入口。

| 动作 | 文件 | 内容 |
|------|------|------|
| 新增页面组件 | `src/pages/ic/IntegrationLandscapePage.tsx` | 包装 IntegrationLandscape，接入 React Query |
| 注册路由 | `src/App.tsx` | 新增 `/ic/landscape` 路由 |
| 菜单项 | `src/components/AppMenu.tsx` | IC 分组下新增"集成全景"入口 |
| i18n 词条 | `zh.json/en.json` | `ic.landscape` namespace |

**验收标准**：
- [ ] 访问 `/ic/landscape` 正确渲染
- [ ] 菜单点击可导航到该页面
- [ ] Playwright E2E：导航到页面，断言标题正确

---

## FE-03 · 工作空间与渠道矩阵

> **目标**：展示 Group/Maison 层级、品牌列表、渠道授权矩阵。
> **估算**：2.5 人日 | **分支**：`contrib/fe-03-workspace-capability`
> **依赖**：FE-02b（工作空间选择器）
> **对应主线**：D-13 RP-C2（角色落地页与工作台）

### FE-03-01 工作空间总览 WorkspaceOverview（0.5d）

**任务**：新建 `src/components/business/workspace/WorkspaceOverview.tsx`。

**Props 接口**：

```typescript
interface WorkspaceOverviewProps {
  workspaces: Workspace[]
  onSelectWorkspace: (id: string) => void
  onViewBrands: (workspaceId: string) => void
}
```

**行为要求**：
- [ ] 卡片列表展示所有工作空间（Group 和 Maison）
- [ ] Group 卡片显示下属 Maison 数量
- [ ] Maison 卡片显示下属品牌数量
- [ ] 点击卡片进入该工作空间的详情视图

**验收标准**：
- [ ] 组件测试：Group 和 Maison 卡片样式区分正确
- [ ] 组件测试：点击触发 `onSelectWorkspace`

### FE-03-02 品牌列表 BrandList（0.5d）

**任务**：新建 `src/components/business/workspace/BrandList.tsx`。

**Props 接口**：

```typescript
interface BrandListProps {
  brands: Brand[]
  onSelectBrand: (id: string) => void
  onOpenDetail: (id: string) => void
}

interface Brand {
  id: string
  name: string
  logo?: string
  channels: ChannelSummary[]
  authorized: boolean
}

interface ChannelSummary {
  channel: 'web' | 'crc' | 'retail'
  status: 'active' | 'inactive' | 'restricted'
}
```

**行为要求**：
- [ ] 表格展示品牌列表（列：Logo、名称、渠道数、授权状态）
- [ ] 点击行展开渠道详情（内嵌表格）
- [ ] 未授权品牌显示灰色遮罩 + "申请授权"按钮

**验收标准**：
- [ ] 组件测试：未授权品牌样式正确
- [ ] 组件测试：点击行展开/收起渠道详情

### FE-03-03 渠道矩阵 CapabilityMatrix（0.6d）

**任务**：新建 `src/components/business/capability/CapabilityMatrix.tsx`。

**Props 接口**：

```typescript
interface CapabilityMatrixProps {
  brandId: string
  capabilities: Capability[]
  onToggleCapability: (capabilityId: string, enabled: boolean) => void
}

interface Capability {
  id: string
  channel: 'web' | 'crc' | 'retail'
  feature: string              // 如 "下单", "支付", "退换货"
  status: 'enabled' | 'disabled' | 'inherited' | 'restricted' | 'unavailable'
  source?: string              // 继承来源（如 "集团默认"）
  reason?: string              // 不可用原因
}
```

**行为要求**：
- [ ] 矩阵表格：行=功能，列=渠道（Web/CRC/Retail）
- [ ] 单元格展示状态：启用（绿）、禁用（灰）、继承（蓝）、受限（黄）、不可用（红）
- [ ] hover 单元格显示 tooltip（来源 + 原因）
- [ ] 可切换状态的功能显示 Switch 组件

**验收标准**：
- [ ] 组件测试：5 种状态颜色/图标正确
- [ ] 组件测试：Switch 切换触发 `onToggleCapability`
- [ ] 组件测试：hover 显示 tooltip

### FE-03-04 详情抽屉与编辑入口（0.5d）

**任务**：新建 BrandDetailDrawer，展示品牌详情和唯一编辑入口。

**内容区域**：
- [ ] 品牌基本信息（名称、Logo、所属 Maison）
- [ ] 渠道矩阵（复用 CapabilityMatrix）
- [ ] 授权记录（谁、何时、授权/撤销）
- [ ] "编辑"按钮（打开编辑 Modal）

**编辑入口规则**：
- [ ] 只有 `integrator` 或 `sys_admin` 角色显示编辑按钮
- [ ] 编辑时弹出 Modal，提交后走审批链（如需要）

**验收标准**：
- [ ] 组件测试：抽屉关闭后恢复焦点
- [ ] 组件测试：无权限时不显示编辑按钮

### FE-03-05 页面接入（0.4d）

**任务**：在管理端新增"工作空间"页面。

| 动作 | 文件 | 内容 |
|------|------|------|
| 新增页面 | `src/pages/workspace/WorkspacePage.tsx` | 组合 WorkspaceOverview + BrandList |
| 注册路由 | `src/App.tsx` | 新增 `/workspace` 路由 |
| 菜单项 | `src/components/AppMenu.tsx` | 顶部级菜单"工作空间" |
| i18n 词条 | `zh.json/en.json` | `workspace.*` namespace |

**验收标准**：
- [ ] 访问 `/workspace` 正确渲染
- [ ] 菜单高亮正确
- [ ] Playwright E2E：导航到页面，断言标题和关键元素存在

---

## FE-05 · 政策模拟及比较

> **目标**：输入业务参数，模拟政策匹配结果，对比线上与草稿版本。
> **估算**：2 人日 | **分支**：`contrib/fe-05-policy-simulator`
> **依赖**：FE-02a（布局骨架）
> **对应主线**：D-15 AV-017（对比剧场）+ D-12 R3-1115（Campaign 重写）

### FE-05-01 模拟输入表单 PolicyInputForm（0.5d）

**任务**：新建 `src/components/business/policy/PolicyInputForm.tsx`。

**Props 接口**：

```typescript
interface PolicyInputFormProps {
  brands: { id: string; name: string }[]
  channels: ('web' | 'crc' | 'retail')[]
  customerTypes: string[]
  versions: string[]  // 可选版本列表
  onSimulate: (input: PolicyInput) => void
  loading?: boolean
}

interface PolicyInput {
  brandId: string
  channel: 'web' | 'crc' | 'retail'
  customerType: string
  amount: number
  version?: string  // 空=线上版本
}
```

**行为要求**：
- [ ] 表单字段：品牌（Select）、渠道（Radio Group）、客户类型（Select）、金额（Number Input）、版本（Select，可选）
- [ ] 验证：金额为正数、所有必填字段
- [ ] 提交后触发 `onSimulate`，按钮进入 loading 态
- [ ] 输入变更后，旧结果标记为"已失效"（灰色遮罩 + 提示）

**验收标准**：
- [ ] 组件测试：提交时验证必填字段
- [ ] 组件测试：金额输入负数时显示错误提示
- [ ] 组件测试：输入变更后旧结果标记失效

### FE-05-02 模拟结果卡片 PolicyResultCard（0.4d）

**任务**：新建 `src/components/business/policy/PolicyResultCard.tsx`。

**Props 接口**：

```typescript
interface PolicyResultCardProps {
  channel: 'web' | 'crc' | 'retail'
  eligible: boolean
  amount: number
  discount?: number
  reasons: string[]       // 命中原因
  restrictions: string[]  // 限制条件
  isStale?: boolean       // 是否因输入变更而失效
}
```

**行为要求**：
- [ ] 卡片标题：渠道名称 + 版本标识（线上/草稿）
- [ ] 结果：符合（绿色勾）/ 不符合（红色叉）
- [ ] 命中原因列表（展开/收起）
- [ ] 限制条件列表（展开/收起）
- [ ] 失效状态：整体灰色 + "输入已变更，请重新模拟"提示

**验收标准**：
- [ ] 组件测试：eligible=true/false 时图标颜色正确
- [ ] 组件测试：isStale=true 时显示失效提示

### FE-05-03 三渠道对比视图 PolicyComparison（0.5d）

**任务**：新建 `src/components/business/policy/PolicyComparison.tsx`，并排放置三个渠道的结果。

**Props 接口**：

```typescript
interface PolicyComparisonProps {
  results: PolicyResultCardProps[]
  onSimulate: (input: PolicyInput) => void
}
```

**行为要求**：
- [ ] 三列布局（Web / CRC / Retail）
- [ ] 空状态：未模拟时显示 EmptyState
- [ ] 冲突高亮：若某渠道结果与其他不一致，高亮提示
- [ ] 无匹配：所有渠道均不符合时，显示"无匹配政策"提示

**验收标准**：
- [ ] 组件测试：三列布局正确
- [ ] 组件测试：冲突时高亮提示可见
- [ ] 组件测试：无匹配时显示正确空态

### FE-05-04 审批引用与模拟隔离（0.3d）

**任务**：确保模拟操作不会触发真实业务变更。

**行为要求**：
- [ ] 模拟按钮文案为"模拟计算"（非"发布"、"生效"）
- [ ] 模拟结果页显示免责声明："本结果仅为模拟，不影响真实业务"
- [ ] 若用户尝试从模拟结果直接发起审批，弹出确认 Modal

**验收标准**：
- [ ] E2E：点击模拟后，网络请求为 `POST /api/v1/policy/simulate`（非 `/apply`）
- [ ] E2E：模拟结果页可见免责声明

### FE-05-05 页面接入（0.3d）

| 动作 | 文件 | 内容 |
|------|------|------|
| 新增页面 | `src/pages/policy/PolicySimulatorPage.tsx` | 组合 PolicyInputForm + PolicyComparison |
| 注册路由 | `src/App.tsx` | 新增 `/policy/simulator` 路由 |
| 菜单项 | `src/components/AppMenu.tsx` | 运营分组下新增"政策模拟" |
| i18n 词条 | `zh.json/en.json` | `policy.*` namespace |

---

## FE-06 · 交易追踪和界面回归

> **目标**：整合 FE-02~05 的能力，以时间线展示交易全链路追踪。
> **估算**：1.5 人日 | **分支**：`contrib/fe-06-trace-ux`
> **依赖**：FE-02a/02b、FE-03、FE-04、FE-05
> **对应主线**：D-15 AV-005/010（TRACE 聚合页 + L2 瀑布）

### FE-06-01 时间线组件 TraceTimeline（0.5d）

**任务**：新建 `src/components/business/trace/TraceTimeline.tsx`。

**Props 接口**：

```typescript
interface TraceTimelineProps {
  events: TraceEvent[]
  onEventClick?: (eventId: string) => void
}

interface TraceEvent {
  id: string
  timestamp: string
  type: 'quote' | 'policy' | 'version' | 'connection' | 'result' | 'action'
  title: string
  description: string
  status: 'success' | 'failure' | 'pending' | 'timeout' | 'unknown'
  metadata?: Record<string, string>
}
```

**行为要求**：
- [ ] 垂直时间线，按时间顺序排列
- [ ] 事件类型用不同图标区分（报价=计算器、政策=文件、连接=插头、结果=勾选/叉）
- [ ] 状态用颜色区分：成功（绿）、失败（红）、待处理（黄）、超时（橙）、未知（灰）
- [ ] 点击事件展开详情（Drawer）
- [ ] 无权限查看的事件显示"无权查看"占位（不补造数据）

**验收标准**：
- [ ] 组件测试：各类型图标正确
- [ ] 组件测试：各状态颜色正确
- [ ] 组件测试：无权限事件显示占位，无数据补造

### FE-06-02 交易结果面板 TraceOutcomePanel（0.4d）

**任务**：新建 `src/components/business/trace/TraceOutcomePanel.tsx`，展示最终结果和允许动作。

**Props 接口**：

```typescript
interface TraceOutcomePanelProps {
  outcome: 'stockout' | 'timeout' | 'pendingConfirmation' | 'paymentUnknown' | 'success'
  allowedActions: string[]
  onAction: (action: string) => void
}
```

**行为要求**：
- [ ] 结果展示：大图标 + 标题 + 描述
- [ ] 允许动作列表：按钮组，按优先级排序
- [ ] 点击动作触发 `onAction`

**验收标准**：
- [ ] 组件测试：5 种结果状态展示正确
- [ ] 组件测试：允许动作按钮可点击

### FE-06-03 整合页面 TracePage（0.3d）

**任务**：新建 `src/pages/trace/TracePage.tsx`，整合时间线 + 结果面板。

**布局**：
- [ ] 左侧：筛选器（时间范围、交易类型、状态）
- [ ] 右侧：时间线（占 2/3 宽度）
- [ ] 底部：结果面板（固定或随滚动）

**验收标准**：
- [ ] 页面可访问 `/trace`
- [ ] 筛选器变更后时间线更新

### FE-06-04 回归测试（0.3d）

**任务**：验证 FE-02~05 的组件在 FE-06 中正确复用。

| 复用组件 | 来源 | 验证点 |
|---------|------|--------|
| WorkspaceSelector | FE-02b | 筛选交易时切换工作空间 |
| IntegrationCard | FE-04 | 时间线中展示连接事件 |
| PolicyResultCard | FE-05 | 时间线中展示政策事件 |
| EmptyState | 现有 | 无交易记录时显示 |
| DegradedBanner | 现有 | 数据加载失败时显示 |

**验收标准**：
- [ ] `npm run test:ui:components -- --fail-on-flaky-tests` 全绿
- [ ] `npm run test:ui:smoke -- --fail-on-flaky-tests` 全绿
- [ ] `npm run build:prod` 成功

---

## 验收与门禁

### 每包通用验收清单

```markdown
- [ ] 所有新增组件有 TypeScript 类型定义
- [ ] 所有新增组件有 Playwright 组件测试（≥3 个用例/组件）
- [ ] 所有用户可见文案有 i18n 词条（zh + en）
- [ ] `npm run check:api-data` 通过
- [ ] `npm run build:prod` 成功
- [ ] `npm run test:ui:smoke -- --fail-on-flaky-tests` 通过
- [ ] 无 console.error/warning（开发环境）
- [ ] 无 accessibility 严重问题（Axe 扫描）
```

### 全局门禁（FE-06 末执行）

| 门禁 | 条件 | 验证方式 |
|------|------|----------|
| **GC-01** | 组件测试覆盖率 ≥80%（新增文件） | `npx playwright test --reporter=json` 解析 |
| **GC-02** | 构建产物无 mock 代码 | `grep -r "withFallback\|mockData" dist/ || true` |
| **GC-03** | i18n 词条完整（zh/en 零 diff key） | 脚本比对 `zh.json` 和 `en.json` 顶层 keys |
| **GC-04** | E2E 冒烟测试全绿 | `npm run test:ui:smoke` |
| **GC-05** | 无 TypeScript 严格模式错误 | `npx tsc --noEmit` |

---

## 依赖与阻塞矩阵

| 工作包 | 前置依赖 | 阻塞风险 | 缓解措施 |
|--------|---------|---------|----------|
| FE-00 | 无 | 低 | 独立开发，1d 内完成 |
| FE-02a | FE-00 | 低 | 纯前端，无后端依赖 |
| FE-02b | FE-02a | 低 | 纯前端，无后端依赖 |
| FE-04 | FE-02a | 低 | 合成数据即可验证展示 |
| FE-03 | FE-02b | 中 | 需工作空间数据接口；可用合成数据先行 |
| FE-05 | FE-02a | 高 | 需规则引擎接口；建议降级为纯 UI 原型 |
| FE-06 | FE-02b/03/04/05 | 中 | 整合包，依赖前三者交付 |

---

## 交付物清单

| 工作包 | 分支名 | 交付文件 | 测试报告 |
|--------|--------|---------|----------|
| FE-00 | `contrib/fe-00-infrastructure` | `playwright.config.ts` 更新、`src/tokens/*`、`src/components/business/README.md`、i18n 更新 | 组件测试配置验证输出 |
| FE-02a | `contrib/fe-02a-console-skeleton` | `TopBar.tsx`、`SideNav.tsx`、`ConsoleLayout.tsx` | TopBar/SideNav/Layout 组件测试报告 |
| FE-02b | `contrib/fe-02b-workspace-env` | `WorkspaceSelector.tsx`、`ConsoleContext.tsx`、App.tsx 更新 | WorkspaceSelector/语言切换组件测试报告 |
| FE-04 | `contrib/fe-04-integration-landscape` | `IntegrationCard.tsx`、`IntegrationLandscape.tsx`、`IntegrationDetailDrawer.tsx`、`IntegrationLandscapePage.tsx` | 3 组件 + 1 页面 E2E 报告 |
| FE-03 | `contrib/fe-03-workspace-capability` | `WorkspaceOverview.tsx`、`BrandList.tsx`、`CapabilityMatrix.tsx`、`BrandDetailDrawer.tsx`、`WorkspacePage.tsx` | 4 组件 + 1 页面 E2E 报告 |
| FE-05 | `contrib/fe-05-policy-simulator` | `PolicyInputForm.tsx`、`PolicyResultCard.tsx`、`PolicyComparison.tsx`、`PolicySimulatorPage.tsx` | 3 组件 + 1 页面 E2E 报告 |
| FE-06 | `contrib/fe-06-trace-ux` | `TraceTimeline.tsx`、`TraceOutcomePanel.tsx`、`TracePage.tsx` | 2 组件 + 1 页面 E2E 报告 + 回归测试报告 |

---

## 每日站会汇报模板

```markdown
**昨日完成**：
- [任务 ID] [任务描述] ([耗时]h) → [状态]

**今日计划**：
- [任务 ID] [任务描述] ([预计]h)

**阻塞**：
- [问题描述] → [需要谁协助] → [期望解决时间]

**风险**：
- [风险描述] → [缓解措施]
```

---

> **签核**：前端负责人 / 协调人 / 产品 → 周架构会备案
> **更新规则**：任务完成→回填实际耗时；新增/废弃须周架构会审批
