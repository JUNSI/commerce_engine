# Admin Console 高级感视觉改造方案（v1.0）

- **版本**: v1.0
- **日期**: 2026-12-20
- **主题**: 从“功能齐全的通用后台”升级为“克制、精致、可信赖的 Richemont 企业管理平台”
- **当前基线**: `05294301` / tag `v20261220-sidebar-shell`（左侧导航 + 严肃字体体系已落地）
- **适用范围**: Admin Console 全局壳层微调、公用组件体系、渠道与精品店（Workspace）、交易管理（Orders/Commerce）、Portal Home 及存量业务页面样式收敛
- **关联文档**: `Admin-Console-Portal-Redesign-Plan_v1.0.md`、`Admin-Console-Portal-Redesign-Plan_v2.0.md`、`Admin-Console-UX-Design-Review_v1.0.md`、`docs/development/DECISIONS.md` D-31/D-36/D-37/D-38/D-39
- **约束**: 本文件为新规划，不修改历史计划文件；不改变权限/路由/Group-Maison 边界/真实数据原则；不提交 `dump.rdb`；全部改动需通过现有及新增门禁。

---

## 1. 设计定位与核心原则

### 1.1 视觉定位：Quiet Luxury Enterprise（静奢企业风）

不是“加更多金色、更多渐变、更多阴影”，而是通过**减法、比例、层级和材质一致性**体现高级感。参考方向：

- 奢侈品牌编辑感：克制的衬线页面标题、宽松留白、极细金属色线条；
- 顶级企业后台：高密度数据仍保持清晰秩序、控件一致、状态可读；
- 冷静可信：低饱和状态色、深海军蓝主色、暖中性画布与白色纸面卡片。

### 1.2 六条原则

1. **少即是多**：一屏只允许一个主强调色；减少胶囊、彩色底、边框层数。
2. **层级先于装饰**：先建立 H1 / Section / Card / Table / Body / Meta 六级层级，再谈颜色。
3. **材质统一**：圆角、边框、阴影、控件高度全部 token 化；同一类元素只用一种形态。
4. **渐进披露**：主视图只呈现决策信息，技术 key、来源、锁定原因、英文描述按需展开。
5. **品牌克制**：海军蓝 + 古铜金 + 克制的衬线标题；金色只做细线、激活指示、eyebrow、品牌字标。
6. **克制动效**：150–200ms 颜色/边框/透明度过渡；不做夸张位移、弹跳或大面积发光。

### 1.3 明确不做

- 不通过增加渐变、玻璃拟态、重阴影、金色大面积背景来“显贵”；
- 不改变现有业务查询、权限、收藏、Group 边界、路由和真实数据/错误处理逻辑；
- 不删除已有测试意图；必要断言仅按新设计更新；
- 不引入外部 CDN 字体；继续使用本地托管字体与系统中文回退；
- 不做后端 API 变更（本方案为前端视觉与组件体系改造）。

---

## 2. 现状诊断（基于“渠道与精品店”“交易管理”截图）

| 问题 | 具体表现 | 观感 |
|---|---|---|
| 彩色胶囊泛滥 | 能力矩阵每格 pill + 底部重复图例；配置表每行 3–4 个彩色 badge；订单状态蓝 pill、风控绿 pill、支付状态纯文本 | 视觉噪音大，像通用 CRUD 模板 |
| 盒子套盒子 | section 标题外置 + 白卡 + 表格边框 + badge 边框；圆角 `rounded-md/lg/xl` 混用 | 材质层级杂乱，线框感强 |
| 标题层级弱 | 页面标题 26px，section 标题只有 `14px font-medium`，部分灰色；表格表头两套字号 | 缺少节奏，内容平铺 |
| 配色语义冲突 | 同一“品牌屋”在页头是绿色 badge、卡片里是灰字；选中状态金色边框 + 蓝色 badge 同时出现 | 强调色多，主次不清 |
| 信息全量平铺 | 配置表 key/英文描述/2 个 chip/值/作用域/解析/锁定/版本 全部展开；能力矩阵每行重复“详情与来源” | 数据密度高但可读性低 |
| 留白失衡 | 订单页 4 行数据下方大片空白 + 孤立 CTA；工作空间页配置表极长 | 页面重心不稳 |
| 控件原生感重 | 手写 36px/40px 小按钮、`text-xs` 下拉、原生 select 外观 | 不够精致 |
| 品牌断层 | 品牌感只存在于侧栏与 Hero，内容区变成普通灰白表格后台 | Richemont 气质没有贯穿主内容 |

---

## 3. 设计系统规范

### 3.1 色彩 Token

#### 主色/中性色（Light）

| Token | 值 | 用途 |
|---|---|---|
| `--surface-page` | `244 245 246`（`#F4F5F6`） | 页面画布，冷灰略带中性，降低蓝灰距离感 |
| `--surface-card` | `255 255 255` | 卡片/表格纸面 |
| `--surface-subtle` | `247 248 249` | 表头、次级面板、hover 底 |
| `--surface-border` | `228 232 236`（`#E4E8EC`） | 1px 默认边框/分隔线 |
| `--surface-border-subtle` | `237 240 243` | 表格行分隔线、弱分隔 |
| `--surface-ink` | `27 40 54`（`#1B2836`） | 主文字/标题 |
| `--surface-secondary` | `79 93 108` | 正文次级信息 |
| `--surface-muted` | `111 123 136` | 元数据/辅助说明（需满足 AA） |
| `--primary-700` | `12 61 94`（`#0C3D5E`） | 主品牌海军蓝、主按钮、重点数字/链接强调 |
| `--primary-800` | `8 47 75` | hover/深色面 |
| `--primary-900` | `6 37 58` | 深色压轴、Hero 渐变 |
| `--gold-600` | `139 120 83`（`#8B7853`） | 古铜金主色：eyebrow、细线、激活指示 |
| `--gold-400` | `201 174 124`（`#C9AE7C`） | 香槟金：深蓝背景上的高光/强调 |
| `--gold-50` | `250 248 243` | 极浅暖金底（仅少量品牌标签/hover） |

#### 状态色（降低饱和度，统一面积规则）

| 状态 | 前景色 | 浅底 | 边框 | 用法 |
|---|---|---|---|---|
| Success | `#2F6B55` | `#EEF6F1` | `#CFE3D8` | 生效/通过/已授权 |
| Warning | `#8A6326` | `#FAF5EA` | `#E8D9BC` | 受限/待确认/合成数据 |
| Danger | `#9B3333` | `#FBF1F0` | `#EACDCC` | 不可用/失败/危险 |
| Info | `#3D6485` | `#F0F4F8` | `#D3DFE9` | 信息/继承/链接/当前 |
| Neutral | `#6F7B88` | `#F7F8F9` | `#E4E8EC` | 未启用/未设置/默认 |

**规则**：
- 状态色只用于状态，不用于分类/作用域/类型；
- 表格内状态优先 `6px 圆点 + 文字`（`StatusInline`），不使用带底色的胶囊；只有页面级提示/Alert 可用浅底状态块；
- 分类、作用域、类型、版本使用中性描边 `Tag`（4px 圆角、透明/白底、muted 文字）；
- 古铜金只允许出现在：品牌字标、eyebrow、激活指示（左侧 2–3px 竖线/下划线）、分隔细线、Hero 点缀；**不得用于卡片标题文字**；
- 单页面强调色比例控制为：中性色 90% / 海军蓝 8% / 金色与状态色 2%；
- 选中态只使用一种语言：海军蓝或古铜金细边 + 极浅底色 + 文案，不再同时叠加蓝色 badge。

#### 暗色模式

- 延续语义变量：画布 `#0B1622`、卡片 `#12212F`、次级面 `#182B3C`、边框 `rgba(255,255,255,0.10)`、主文字 `#ECF2F7`、次文字 `#C4D0DC`、muted `#9EADBC`；
- 侧栏继续固定深海军蓝（不随暗色改变明度），使用固定亮色 `sidebar-ink`/`sidebar-gold`；
- 状态色暗色下提高亮度但保持低饱和；所有关键页面/登录页须通过现有 `collectLowContrast` 亮/暗检查；
- 清理 `.dark .bg-primary-50` 等手工覆盖与零散 `dark:` 颜色类，统一由 token 承担主题。

### 3.2 字体体系

继续使用已本地化字体：
- Sans：`IBM Plex Sans` + `Source Han Sans SC / Noto Sans SC / PingFang SC / Microsoft YaHei`
- Display：`Source Serif 4` + `Source Han Serif SC / Noto Serif SC / Songti SC`
- Mono：`IBM Plex Mono`

**调整用法：衬线从“仅 Hero”扩展为“页面编辑感标题”，但严格限定层级：**

| 角色 | 字体 | 桌面 | 移动 | 字重 | 字距/行高 |
|---|---|---|---|---|---|
| Portal Hero H1 | Display | 34–36px | 24–26px | 600 | line-height 1.25–1.3 / tracking 0 |
| 页面 H1（PageHeader） | Display | 28–30px | 22–24px | 600 | line-height 1.25 / tracking 0 |
| 登录页主标题 | Display | 28–30px | 24px | 600 | line-height 1.25 |
| 品牌字标 | Display | 17–19px | 16px | 600 | tracking 0.01em |
| Eyebrow / 眉题 | Sans（英文可大写） | 11–12px | 11–12px | 600 | tracking 0.16–0.18em / gold-600 |
| 区块标题 Section H2 | Sans | 16–17px | 16px | 600 | line-height 1.4 / tracking 0 / ink |
| 卡片/面板标题 | Sans | 15–16px | 15px | 600 | line-height 1.4 / ink |
| Tab 标签 | Sans | 14px | 14px | 500（激活 600） | ink/激活 navy |
| 表头 | Sans | 12px | 12px | 600 | tracking 0.06em / muted / 不用大写字距中文 |
| 正文/表格正文 | Sans | 13.5–14px | 14px | 400 | line-height 1.6 / secondary 或 ink |
| 主单元格（订单号/名称） | Sans/Mono | 13–14px | 13–14px | 500/600 | 单行 |
| 元数据/辅助说明 | Sans | 12px | 12px | 400/500 | muted / line-height 1.5 |
| 编号/API/key | Mono | 12–13px | 12px | 400/500 | line-height 1.5 |
| 数字/金额 | Sans | 继承正文 | 同左 | 500/600 | `tabular-nums` |

**规则**：
- 仅使用 400/500/600 三档字重；中文无斜体、无负字距；
- 页面 H1 与 Hero 使用衬线形成“品牌编辑感”，其余界面标题全部 Sans，避免混用多个衬线标题；
- 表头用 12px muted + 轻字距，去掉重底色/重字重；
- 配置项默认隐藏英文技术描述，展开详情后再展示；或通过前端 i18n 映射本地化；若无法翻译，统一为 mono/technical 辅助样式，不混入正文层级；
- 长客户 ID/订单号统一 mono/`tabular-nums`，长数字可截断 + title/copy；
- 括号统一：中文文案使用全角括号，英文/代码字段使用半角；数字和单位之间保持统一空格规范。

### 3.3 间距、栅格与密度

- 基础网格：4px / 8pt；只使用 `4/8/12/16/20/24/32/40/48/64`。
- 页面容器：max-width `1440px`；桌面 padding `32px`，平板 `24px`，手机 `16px`。
- PageHeader 底边距 `24px`；Section 间距 `32px`；Section 标题与内容间距 `12–16px`。
- Panel padding：桌面 `24px`（密集表格可 `0` 外 padding，由表头/行内 padding 控制）；移动 `16px`。
- 表格：表头高度 `40–44px`；行高单行 `52px`，双行主信息 `60px`；单元格水平 padding `16px`、垂直 `12px`；行分隔线只保留横向 `1px`。
- 表单控件：桌面高 `40px`，移动 `44px`；小型工具条控件最小 `36px`；按钮高度与控件一致。
- 卡片/Workspace 切换卡：min-height `132px`，padding `20–24px`，3 列栅格间距 `16px`。

### 3.4 圆角、边框、阴影

| Token | 值 | 适用范围 |
|---|---|---|
| `--radius-xs` / `rounded` | `4px` | `Tag`、小 chip、状态标签（非 pill） |
| `--radius-sm` / `rounded-control` | `6px` | 按钮、输入框、下拉、卡片、表格容器、面板 |
| `--radius-md` | `8px` | 仅大弹窗/抽屉等大浮层（可选） |
| `--radius-full` | `9999px` | 仅头像、圆点、计数器；禁止常规状态 pill 滥用 |

- 默认卡片/面板：`1px solid border` + 无阴影（或 `0 1px 2px rgba(15,29,43,.03)`）。
- 阴影仅用于真实层级：sticky 操作列轻投影、Dropdown/Popover、Dialog/Drawer；定义 `shadow-overlay` / `shadow-sticky` token，禁止在 TSX 里写任意 `shadow-[...]`。
- 不允许“卡片内再套一层有边框的卡片”；Panel 内表格/列表用分隔线或次级底色区分。
- 图标统一 lucide `16/18px`，默认 stroke `1.75`；图标按钮 36/40px 方形点击区。

### 3.5 动效与焦点

- 过渡：`transition-colors/border-color/opacity` 150–180ms `ease-out`；Sidebar 折叠 200ms；不要卡片 hover 上浮/缩放。
- hover：背景/边框轻微加深（≤1 个 token 档位），不做发光、放大、重阴影。
- focus-visible：2px 外环（`--focus-ring` 钢蓝或香槟金，深色底用金色），offset 2px；所有可交互元素键盘可见。
- `prefers-reduced-motion` 下关闭动画/过渡（现有全局规则保持）。
- 加载态：使用轻量 skeleton + 40px 行高，不用大面积灰块闪烁；空态用清晰图标 + 一句话 + 一个主操作。

---

## 4. 组件改造规范

### 4.1 PageHeader / SectionHeader / Panel / Status

**PageHeader（所有页面唯一标准）**

```
[Eyebrow 可选：模块名 / gold-600 11px uppercase tracking]
H1（Display serif 28–30 600 ink）
[副标题：14px secondary，最多 1 行；不放重复的工作空间名/描述]
[可选的次级元信息：文字 / 圆点分隔，例如：Cartier Maison · 品牌屋 · 合成数据（中性文字，不用彩色 badge）]
                                              [页面级 Actions：次要刷新 / 主按钮]
─────────────────────────────────────────────  1px hairline（底部）
```

- 标题命名规则：侧栏名称 = 面包屑最后一级 = 页面 H1；例如 `/workspace` 统一为 `渠道与精品店`（eyebrow `工作空间`，副标题显示当前 Maison 描述）；交易页保持 eyebrow `交易` + H1 `交易管理`。
- meta 默认不使用彩色 badge；只有风险/合成数据等需要提示的用 1 个轻量 `Tag`，最多 1–2 个。
- 页面级操作放右侧：主操作最多 1 个深蓝实心按钮；刷新/导出等次操作使用 secondary 或 icon button。
- 移除“工作空间名在侧栏/副标题/卡片/页头重复出现”的冗余。

**SectionHeader**

- 结构：`h2 16–17px 600 ink` + 可选一行 `12px muted` 说明；右侧放筛选/操作（同一基线对齐）。
- 所有区块统一使用 SectionHeader + Panel 结构，不在画布上漂浮小标题。
- 间距：section 之间 32px；标题到内容 12–16px。

**Panel / Surface**

- 一个 Panel = 一个白底表面 + 1px 边框 + 6px 圆角；内部 header 用 `SectionHeader` 或轻量分隔，不再套第二个白卡。
- 表格型 Panel：header（可选）→ 表格 → footer（分页/说明）；三个部分共用同一外边框，内部用横向 hairline 分隔。
- 卡片内不重复大边框；内部次级模块用 `surface-subtle` 或留白。

### 4.2 Button / IconButton

- 统一使用共享 `Button`：
  - `primary`：海军蓝实心，白字，仅页面/弹窗主操作；
  - `secondary`：白底 + 1px hairline 边框 + ink 文字，hover 轻微 `surface-subtle` / gold-50；
  - `ghost`：无边框，文字/图标按钮，hover 浅底；
  - `danger`：仅确认类破坏性操作，暗红实心；不在普通页面出现多个 danger。
- 尺寸：`sm` 32–36px / 13px；`md` 40px / 14px；`lg` 44px / 14px；移动端触控目标 ≥44px（可用 padding 扩展点击区）。
- 图标统一 16px，加载态用单 spinner，不重复双图标。
- `IconButton` 固定 36/40px、必须有 aria-label、tooltip。

### 4.3 Input / Select / TextArea / FilterBar

- 统一表单原语：高 40px、14px、圆角 6、1px border、focus ring 2px、placeholder muted；label 13px 500、helper/error 12px。
- 原生 select 统一外观（chevron 图标、右侧 padding、选项样式），避免浏览器默认外观差异；如时间允许升级为共享 combobox，但第一轮至少统一高度/边框/焦点。
- **FilterBar / Toolbar 统一规范**：
  - 位置：表格/列表所在 Panel 顶部，与表格左右 padding 对齐；
  - 布局：左侧筛选控件，右侧结果统计（`共 N 条` 12px muted）+ 刷新 IconButton/次要按钮；
  - 控件：状态等短筛选 160–180px 宽，搜索输入自适应（max-width 360px），高度统一 40px；
  - 标签：统一放在控件上方 12px muted 或占位符（占位符文案必须明确"搜索订单..."）；同一页面不混用“行内标签”和“堆叠标签”；
  - 不再把页面级刷新和表级刷新放两处；页面级刷新放 PageHeader actions，表格级刷新放 FilterBar；
  - 所有筛选状态写入 URL（沿用已有页面能力，不改变业务）。

### 4.4 Table / DataTable / 分页

- 统一表头：`12px font-semibold muted + 0.06em tracking`，透明或极浅底色，高度 40–44px，无重度边框；
- 行分隔：仅 `1px solid border-subtle` 横线；无网格竖线；最后一行无底边（由 Panel 边界收口）；
- 行 hover：`surface-subtle/60`，不做行高变化/位移动画；
- 主单元格：订单号/名称 13.5–14px 600 ink；第二行日期/渠道 12px muted；数字/金额右对齐 + `tabular-nums`；操作列右对齐，使用 ghost 文字链/图标按钮（如 `详情 ›`），不使用厚重 bordered 小按钮；
- 状态列统一 `StatusInline`（圆点 + 文本）或最多一个中性/轻底色状态；同一行的订单状态、风控决策、支付状态必须使用同一展示语法；
- sticky 操作列：极轻左投影 token（`shadow-sticky`），表头/单元格背景统一；禁止任意 `shadow-[...]`；
- 分页 footer 固定在 Panel 底部一行：左侧结果统计，右侧页码/上下页；如果存在额外引导操作（如“去销售工作区创建订单”），放到 PageHeader actions 或空态中，禁止孤立悬在底部；
- 列数控制：核心表格列 ≤6 列；技术详情/次要列通过展开行/详情抽屉呈现；
- 自定义表格（CapabilityMatrix/BrandList/ConfigTable）统一采用同一 Table 原语与表头/行高/边界规则，不再各自实现一套。

### 4.5 Badge / StatusInline / Tag / Tabs

- **StatusInline**：`6px 圆点 + 12–13px 文本`；颜色仅取状态色前景；不带背景、不带边框、不带图标堆叠；用于表格内状态；必须始终有文本标签（不能只靠颜色）。
- **StatusBadge（轻量版）**：仅用于页面级/详情头部提示：极浅状态底色（无边框或 1px 极淡边框）+ 圆点/图标 + 文本；圆角 4px；取消大面积高饱和 pill。
- **Tag（分类标签）**：中性描边 + muted/ink 文字；用于作用域、类型、版本、渠道编码等；不使用状态色。
- **Tabs**：激活态用 2px 深蓝或古铜金下划线 + ink 600 文字；未激活 muted；移除蓝色下划线+蓝字组合；Tab 区域留白节奏与 PageHeader 对齐；保持键盘左右键/role=tablist 语义。
- **图例**：能力矩阵/配置表不再重复整行图例；如需说明放 SectionHeader 的 help tooltip 或表格 hover title。

### 4.6 Workspace 切换卡

- 卡片：白底、1px hairline、6px 圆角、padding 20–24px、无阴影；顶部左侧淡中性图标（不使用金色方块堆叠），标题 16px 600 Sans，下方 12px muted 类型描述；
- 选中态：`1px primary-700` 或 `gold-600` 边框 + 极浅 `gold-50/primary-50` 呼吸底 + 右侧小 `✓ 当前` 文字（ink/navy），不叠加蓝色 badge；
- 非当前卡 hover：仅边框加深到 `surface-border-strong`/金色 40%，不做上浮/阴影；
- 卡片底部元信息用文字 dot 分隔（`1 个品牌 · 合成数据`），取消重复 badge；
- 当前卡仍为不可重复点击的 button/aria-current，保持可访问性语义。

### 4.7 配置表与能力矩阵（重点）

**生效配置表（Config）**
- 默认折叠为 4 列：`配置项（key mono 12 secondary + 本地化标题/描述 13-14 ink）` | `生效值（mono/数值）` | `作用域（Tag：集团/品牌/渠道/外部）` | `状态（StatusInline：已设置/继承/锁定/未设置/只读）`；操作列只放展开 chevron（可无独立操作列，整行点击展开）。
- 展开行显示：完整描述/技术说明（英文若未翻译，置于深色/中性 tech 区）、来源、锁定原因、值类型/约束、版本号；`锁定` 状态合并到状态列/展开说明，不再单独占列；
- 删除行内重复的类型 chip 堆叠；若必须显示类型，以单个中性 `Tag`（如 `BOOLEAN`）放在 key 旁或展开区；
- 行高：折叠态 56–60px；展开详情用两列 definition grid；减少整页高度与视觉噪音。

**能力矩阵（Capabilities）**
- 列：`能力` + 各渠道（官网/客服中心/门店）；
- 能力单元：标题 14px 600 ink + key 12px mono muted；移除每行蓝色 `详情与来源` 文本链，改为行尾/标题旁 info 图标按钮或整行展开查看原因与来源；
- 状态单元：`StatusInline` 圆点 + 文本（或极轻状态标签），不要大块胶囊 + 多图标；
- 图例：移除底部重复行；若保留说明，放 SectionHeader 右侧 `?` tooltip；
- 表头/行高与品牌表/配置表共用同一套 Table 规范。

**品牌表（Brands）**
- 采用相同 Table 原语：品牌名 14 500/600；渠道用 `Tag`/文本 dot 状态；授权状态 `StatusInline`；操作 `查看能力 ›` ghost/文字按钮；行高 52–56px。

### 4.8 Dialog / Drawer / Empty / Loading / Toast

- 弹窗/抽屉：圆角 8px、overlay 半透明海军蓝、header 标题 17–18px 600 Sans、footer 按钮 right；保持现有焦点陷阱/Escape/焦点恢复；
- Empty：单色线性图标 40px muted + 标题 15 600 + 说明 13 muted + 最多一个次按钮；不要插画式彩色图形；
- Loading：表格 loading 保持行高，轻量 spinner + muted 文案；不在页面顶部堆叠多个 spinner；
- Toast/Alert：浅底状态块 + 小图标 + 文本，圆角 6px，无重阴影。

---

## 5. 页面级改造方案

### 5.1 渠道与精品店（`WorkspacePage`）

**改造目标**：从“多个独立旧组件拼装页”变成“统一 Workspace 管理页”。

1. **标题与上下文**
   - H1 改为 `渠道与精品店`（与侧栏/面包屑一致）；eyebrow `工作空间`；副标题一行：`Cartier Maison · 品牌屋（Maison）· 合成数据`（中性文字 + 一个轻量 Tag 可选，不堆 badge）；
   - PageHeader 右侧：刷新按钮（secondary 40px + Refresh 图标），符合全站操作位置；
   - Group 工作空间时隐藏商业能力/品牌/配置，只保留 Group notice 与技术能力。

2. **页面骨架（从上到下）**
```
PageHeader（H1 渠道与精品店 · 副标题 · 刷新）
Section: 授权工作空间（标题 + 简短提示）—— Workspace 切换卡 3 列
Section Panel: 能力（SectionHeader + 品牌筛选右侧；能力矩阵 Table；无重复图例）
Section Panel: 品牌（SectionHeader + Brand Table）
Section Panel: 生效配置（SectionHeader + 渠道筛选；Config Table 折叠行 + 展开详情）
```

3. **具体处理**
   - 每个 Section 使用统一 `Panel`：白底 1px 边框 6px 圆角，标题在 Panel 内顶部 16px 600 + 说明 12 muted + 右侧筛选（40px 统一控件），内部表格共用表头/行高；
   - 工作空间切换卡按 4.6 改造；
   - 能力矩阵按 4.7 改造：去掉每行蓝色链接与底部图例；行高紧凑，状态圆点+文字，详情图标展开；
   - 品牌表按 4.7 改造：与矩阵同表头；渠道状态用文字/圆点；操作改 ghost；
   - 配置表按 4.7 改造：折叠 4 列 + 展开详情；合并锁定/版本/类型；前端本地化已知配置描述，未知英文描述放在展开技术说明区；
   - 修复文案/术语：`可切换的工作空间` → `授权工作空间`（如保留原意）；`品牌 (1)` 改为统一 `品牌（1）`；中文描述不再混入英文；
   - 整个页面高度预计减少 25–35%，首屏能同时看到工作空间卡 + 能力概览。

4. **验收**：显示 3 个 workspace 卡（当前卡单色强调）；能力表无彩色胶囊满屏；配置表折叠态 4 列；无重复 badge/图例；Group 不请求商业接口；视觉/交互符合 AA 与 360–1440 响应式。

### 5.2 交易管理（`Orders` / `Commerce`）

**改造目标**：从“大卡片 + 原生控件 + 孤立底部 CTA”变成紧凑、可扫读的交易工作台。

1. **PageHeader**
   - eyebrow `交易`；H1 `交易管理`；副标题 `管理订单全生命周期、支付状态及风控复核`；
   - 右侧 Actions：刷新 IconButton/Secondary + 主按钮 `去销售工作区创建订单`（有权限时）；移除卡片底部孤立 CTA；
   - 统一全站标题/操作区结构。

2. **Tabs**
   - `订单管理 / 支付监控 / 风控复核`（统一术语：不再混用“订单编排/订单管理”；保留原路由/权限/状态）；
   - Tabs 放 PageHeader 下方独立 Tab 条或 Panel 顶部 header；激活态深蓝/古铜金下划线 + ink 600；不使用亮蓝下划线；
   - 其它 OC Tab（支付/风控/售后/退款）统一相同 Tab 样式与间距。

3. **Panel + Toolbar + Table + Footer**
```
Tabs
┌ Panel ──────────────────────────────────────────────┐
│ Toolbar：状态 [全部状态 ▾]  搜索 [搜索订单号/客户...]  [刷新]   共 4 条 │
│ Table：订单号/状态/风控决策/支付状态/渠道/客户/金额/操作 │
│ Footer：显示 1–4 共 4 条                              [上一页][1][下一页] │
└──────────────────────────────────────────────────────┘
```
   - Toolbar 按 4.3：控件高度 40、select 160–180px、search 自适应 max 360、label 统一拓扑、结果统计右侧；刷新按钮移入 PageHeader（或仅保留一处，推荐 PageHeader）；Tab 下方留白 16px；
   - Table 按 4.4：
     - 订单号：主行 mono 13.5 600 ink（可复制/链接）；次行日期 + 本地化渠道（`官网 · Web` 等，不再显示裸 `web`）；
     - 状态列：订单状态、风控决策、支付状态全部统一 `StatusInline`（圆点 + 文本）；`支付状态（遗留表）` 改为 `支付状态` + tooltip/info 说明；
     - 客户 ID：mono/tabular 或中间截断 + title；金额右对齐 tabular-nums；操作 ghost `详情 ›`；
     - 去掉厚重 sticky 深阴影，用极轻 `shadow-sticky`；行高 56–60px；仅横向 hairline；
     - 空态与错误态保持真实数据/重试逻辑，不伪造 0。
   - 移除底部孤立 CTA 与大块空白，Panel footer 与表格合并；保留 `订单编排` 相关权限/接口逻辑不变。

4. **其他 OC 页面**
   - `PaymentTab` / `RiskReviewTab` / `AfterSalesTab` / `ReturnRefundTab` 使用同一 PageHeader/Tab/Toolbar/Table/StatusInline 体系；支付监控的只读事实、风险人工决策流程、M-phase 禁用说明保持原逻辑与文案真实。

### 5.3 Portal Home / Shell 微调

- 侧栏：保持深蓝 248/72、品牌区与工作空间选择器；激活项由“整块亮蓝 + 金竖条”收敛为 `rgba(255,255,255,0.06)` 轻底 + 左侧 2px 金色指示 + ink 文字；菜单图标 muted，激活金；分组文字 12px muted；hover 轻底；品牌区保持衬线字标，环境徽标弱化为底部细字。
- Topbar：白色纸面 + hairline 底边；面包屑用 ink/muted 两级；搜索入口改为更轻的 ghost/secondary 胶囊按钮（无重边框）；图标按钮 36px；用户菜单保持。
- Portal Home：Hero 深蓝渐变保持不变，但减少装饰线稿到极低透明度；标题改为 Display Serif 36 600；快捷入口卡标题 Sans 600 16；PortalPanel 标题 Sans 600 16 ink + 小号金色 left accent；卡片 padding 24、圆角 6、边框 hairline；快捷入口封面渐变降低 saturation、避免高亮蓝块；我的事项/收藏列表增加行高留白与数字 tabular-nums；空态图标/文案保持克制。
- Login：品牌区保留，输入/按钮统一新控件规范；不要新增装饰图形。

### 5.4 存量页面迁移矩阵

| 页面/模块 | 主要迁移内容 |
|---|---|
| `/workspace` 渠道与精品店 | PageHeader/Section/Panel/Table/WorkspaceCard/Config/Capability/Brand（参考实现） |
| `/commerce`、`/oc/orders` 交易/订单 | PageHeader/Tabs/FilterBar/Table/StatusInline/Pagination footer/CTA 迁移 |
| `/oc/payments`、`/oc/risk-review`、`/oc/aftersales`、`/oc/customers`、`/oc/products` | 统一 Tab/Table/Filter/Status/Badge/控件高度与圆角 |
| `/policy` 业务政策 | PageHeader/Panel/Tabs/Badge/Tag/Table 统一样式 |
| `/ic/landscape` 集成 | Panel/Status/Table/Tag/Button 统一；健康状态用统一 StatusInline/StatusBadge |
| `/sc/*` 系统治理 | 统一 PageHeader/Panel/Table/Toolbar/Modal/Drawer；去掉旧彩色 badge/混用圆角 |
| `/trace`、`/av/*` | 统一表格/时间线/Tag/状态样式，保留真实数据与 Lab 标识 |
| `/dc/*`、`/devportal/*` | 统一卡片/表格/控件/Tab/空态；避免旧样式回流 |
| 全局 UI 空态/加载/Error/Toast | 统一视觉语法，保留文案真实性与重试逻辑 |

迁移方式：先完成 Shell + Portal + Workspace + Orders 作为“样板页”，通过后按模块批量替换组件 class/原语，最后用清单扫描残留旧样式（`rounded-xl`、`text-xs` 控件、彩色 pill 等）。

---

## 6. 技术实施方案

### 6.1 文件与架构

- **Token 层**：`src/index.css`
  - 更新 light/dark CSS 变量（颜色/边框/状态/圆角/阴影/字体/焦点）；
  - 新增 `--font-*` 保持现有本地字体；
  - 清理手工 `.dark .bg-*` 覆盖和 raw hex 自定义类（`.portal-hero`/`.portal-cover-*` 改用 `rgb(var(--...))`）；
  - 保留 `@media (prefers-reduced-motion)`。
- **Tailwind 配置**：`tailwind.config.js`
  - 扩展 `borderRadius`（`card/control/tag`）、`boxShadow`（`elite-hairline/overlay/sticky`）、`fontSize` 语义（可选）、保持现有 `colors`/`fontFamily`；
  - 如需响应式容器查询，评估 `@tailwindcss/container-queries`（v3 插件）或统一按已有断点；至少不要把侧栏折叠导致的内容区宽度变化交给视口断点处理。
- **类名合并**：新增 `src/utils/cn.ts`：
  ```ts
  import { clsx, type ClassValue } from 'clsx'
  import { twMerge } from 'tailwind-merge'
  export function cn(...inputs: ClassValue[]) { return twMerge(clsx(inputs)) }
  ```
  复用已有依赖，不新增包；组件内部统一用 `cn` 避免类名冲突。
- **共享组件**（`src/components/ui/` 或既有路径）：
  - `PageHeader`：支持 eyebrow、Display H1、subtitle、quiet meta、actions、底部 hairline；统一 props 兼容现有页面；
  - `SectionHeader` / `Panel`：统一 section/panel 容器；
  - `Button` / `IconButton`：统一 variant/size；替换页面手写按钮；
  - `Input` / `Select` / `TextArea`：统一高度/焦点/label；工具栏筛选复用；
  - `FilterBar` / `Toolbar`：统一筛选布局与结果统计；
  - `Table` 原语（或升级 `DataTable`）：`TableHead`/`TableRow`/`TableCell` 样式约定；自定义矩阵表/配置表/品牌表也可复用类函数或 `TableShell`；
  - `StatusInline` / `StatusBadge` / `Tag` / `Tabs`：新状态展示语法；
  - `WorkspaceCard`（抽取现有 WorkspaceOverview 的卡片，替换旧样式）；
  - `ConfigTable` / `CapabilityMatrix` / `BrandList`：按 4.6/4.7 重写样式，保持 props/数据逻辑兼容。
- **页面层**：
  - `WorkspacePage` 重构 JSX 结构为 PageHeader + Sections/Panels，保留所有现有 query/reload/capabilities/config/channel/brand 逻辑、权限与 Group 分支；
  - `OrderTab` / `DataTable` / `oc` 页面样式迁移，保留数据加载、筛选、分页、风险/支付状态逻辑与权限；
  - 其他页面按迁移矩阵替换旧 class。
- **i18n**：
  - 新增/调整文案（如页面标题统一、`支付状态`、`订单管理`、配置项本地化、tooltip 说明）必须 zh/en 同步，运行 `check-i18n-parity`；
  - 静态 `t('key')` 不得出现缺失 key；不删除既有用于其他页面/测试的 key，必要时保留兼容别名。
- **Hygiene 门禁增强**（可选但建议）：
  - 在 `check-frontend-hygiene.mjs` 增加清单：业务页面禁止新增 `rounded-xl/rounded-2xl`（Dialog 等白名单除外）、禁止 raw hex className、禁止 `text-[10px]/[11px]`、禁止新增 `min-h-[...]` 任意值（或限制白名单）、禁止新增 `.dark .bg-*` 手工覆盖；
  - 防止改造后被旧样式回流。
- **不改变**：
  - 所有 API 调用、React Query key/retry、错误处理、Group 接口白名单、权限判断、收藏 key/清理、最近引用 key；
  - 路由路径、测试选择器（`nav[aria-label="Navigation"]`、`#workspace-switcher`、`data-testid`、role 标签）；
  - 本地字体文件与 OFL 说明；不使用外链。

### 6.2 风险与兼容性

- 视觉改造会影响截图/部分文案断言，但不应改变交互语义；优先保留 aria-label、button/link 角色、测试文案或提供兼容 i18n key。
- 拆除旧 Workspace 页面局部样式时，避免影响 Group 技术能力分支与商业能力权限过滤；保留现有单元/组件/权限测试。
- 暗色模式改造需逐页跑 `collectLowContrast`；状态色/中性色调整后重新验证 AA。
- 性能：只使用本地字体和 CSS 变量；避免引入大型 UI 库或新图标库。

---

## 7. 分阶段实施与门禁

### Stage 0 — 基线冻结
- 打 tag `v20261220-pre-premium-ui`（当前 `05294301`）。
- 截取 `/workspace`、`/oc/orders`、`/dashboard` 在 1440/390、亮/暗主题的参考截图，建立人工对比基线（可放 `e2e/screenshots/premium-refinement/`，不强制像素快照断言，先人工评审）。
- 确认现有 `npm run verify`、Playwright 135、H2 smoke 基线通过。

### Stage 1 — Token 与基础原语（先不动页面结构）
- 更新 `index.css`/`tailwind.config.js` 色彩、圆角、阴影、字体层级、焦点 token；
- 新增 `cn`、`SectionHeader`/`Panel`、Button/IconButton、Input/Select、StatusInline/StatusBadge/Tag/Tabs、Table 样式约定；
- 增强 hygiene 检查（按需）；
- 跑 `npm run verify` + `accessibility-responsive`；
- 产出：新组件在 Story/Playground 或示例页可用（可用测试页/现有页面局部验证）。

### Stage 2 — 壳层 + Workspace 样板页
- 微调 SideNav/TopBar/Portal Home 视觉 token；
- 按 5.1 重做 `WorkspacePage`（复用新原语，保留数据/权限/Group 分支）；
- 更新/新增 Workspace 相关组件测试（配置折叠状态、状态圆点、无重复图例、Group 边界）；
- 截图对比 1440/390 + 亮/暗对比度；
- 跑 `accessibility-responsive`、`agent/role-permissions`、`portal-home`、`workspace.component` 等回归。

### Stage 3 — 交易管理 + 其他 OC 页面
- 按 5.2 重做 `OrderTab` / `index.tsx` 交易页及 `DataTable`/`Pagination`/工具栏；
- 统一 `PaymentTab`/`RiskReviewTab`/`AfterSalesTab`/`ReturnRefundTab` 的 PageHeader/Tabs/Table/StatusInline；
- 更新 `role-permissions`、`masked-field`、`portal-home`、H2 smoke 相关选择器（如仅文案/视觉变化，保留语义选择器优先）；
- 跑全量 Playwright。

### Stage 4 — 存量页面批量迁移
- 按 5.4 迁移 Policy / Integration / SC / Trace / AV / DC / DevPortal；
- 运行样式残留扫描（`rg 'rounded-xl|rounded-2xl|text-\\[10px\\]|bg-primary-50'` 等）并逐项确认；
- 更新 `docs/development/DECISIONS.md` D-40 与 `ADMIN_CONSOLE_REMEDIATION_STATUS.md`。

### Stage 5 — 全量门禁与收口
- `npm run verify`（i18n parity、hygiene、tsc、Vitest、build:prod）；
- 全量 Playwright（既有 + 新增视觉/组件用例）；
- 本地 H2 `node scripts/run-ui-smoke.mjs`；
- `./mvnw clean compile -Dmaven.test.skip=true`；
- `make harness-check`（Trivy/gitleaks 不可用按 D-34 说明边界）；
- 打 tag `v20261220-premium-ui`；不提交 `dump.rdb`。

---

## 8. 验收标准（Definition of Done）

### 视觉与设计系统
- [ ] 页面 H1 = 侧栏标签 = 面包屑最后一级；工作空间/交易页无重复上下文；PageHeader 全站统一（eyebrow/H1/subtitle/meta/actions/hairline）。
- [ ] 全局卡片/表格/控件/标签圆角统一为 6px（Tag 4px，头像/圆点除外）；无业务页面 `rounded-xl/2xl` 混用。
- [ ] 页面/卡片/表格默认只有 1 层 1px hairline 边框；无卡片套卡片、无重阴影；阴影仅用于浮层/sticky 列。
- [ ] 控件高度桌面 40px、移动 44px；按钮/输入/下拉/工具栏一致；按钮层级最多 1 个主按钮 + 次按钮/ghost。
- [ ] 表格状态统一 `StatusInline` 圆点+文本；分类/作用域用中性 Tag；同一页面无多色 pill 泛滥；能力矩阵无重复底部图例；配置表折叠态 4 列且无重复锁定/版本列。
- [ ] 单页强调色遵循 90/8/2；金色不用于卡片/表头/正文标题；选中卡只使用一种强调语法。
- [ ] 字体层级严格按 3.2：页面 H1 为 Display Serif 28–30/600；区块/卡片标题 Sans 600；表头 12/600 muted；正文 13.5–14；编号 mono；无 10/11px 文本、无大于 600 字重。
- [ ] 配置项英文描述不直接混入中文正文（已本地化或收敛到展开详情技术说明区）；渠道展示本地化（不裸 `web`）；`支付状态（遗留表）` 改为业务文案 + 说明；术语统一（交易/交易管理/订单管理）。
- [ ] 亮/暗主题关键页面 WCAG AA 对比度通过；focus-visible 清晰；`prefers-reduced-motion` 生效。

### 页面专项
- [ ] Workspace 页：工作空间、能力、品牌、配置四区统一 Section/Panel；能力矩阵行高紧凑、详情按需展开；配置表默认折叠可展开查看来源/锁/版本/类型；整页视觉高度较基线下降 ≥25% 且首屏层次清晰。
- [ ] 交易页：Header 含刷新/创建订单动作；Tabs 统一命名与下划线；Toolbar 统一控件；表格状态/渠道/客户 ID/金额/操作一致；无孤立底部 CTA；分页与表格 footer 合并；无大片无效空白。
- [ ] Portal Home/Shell 微调后保持既有 Portal Home 数据/收藏/重试/Group 无商业 API 行为与无障碍；Hero/侧栏风格与内容页一致。
- [ ] 其他页面按迁移矩阵完成，无残留旧圆角/旧表头/彩色 pill 爆发式混用。

### 门禁
- [ ] `npm run verify` PASS（含 i18n parity 3,430+ keys、hygiene、tsc、Vitest、build:prod）。
- [ ] Playwright 全量 PASS（既有 135 + 新增/更新视觉组件用例），包含 360/390/768/1024/1280/1440 无横向溢出、单 h1、可访问名称、亮/暗对比度。
- [ ] 本地 H2 UI smoke PASS（登录/工作空间/政策/集成/销售/追踪/403/语言/响应式/登出）。
- [ ] `./mvnw clean compile -Dmaven.test.skip=true`、`make harness-check` PASS（外部环境门禁边界仍按 D-34 不声称通过）。
- [ ] 提交拆分为可回滚阶段；不提交 `dump.rdb`；计划文件不改。

---

## 9. 关键页面目标示意

```
Workspace（渠道与精品店）目标结构
┌ 顶栏（面包屑 Cartier Maison › 渠道与精品店） ─────────────────────────────┐
│ 工作空间 eyebrow（金色小字）                                                 │
│ 渠道与精品店（Display Serif H1）                                             │
│ Cartier Maison · 品牌屋（Maison）· 合成数据        [刷新]                     │
├─────────────────────────────────────────────────────────────────────────────┤
│ 授权工作空间                                                                 │
│ [ Richemont Group ]  [ Cartier Maison ✓ 当前 ]  [ Van Cleef & Arpels ]       │
├─────────────────────────────────────────────────────────────────────────────┤
│ ┌ 能力                                      [品牌：全部 ▾] ───────────────┐ │
│ │ 能力          官网 Web       客服中心 CRC      门店 Retail               │ │
│ │ 活动折扣       ● 已启用      ● 未启用         ● 不可用      ⓘ           │ │
│ │ ...（无重复底部图例；点击 ⓘ 展开来源与原因）                              │ │
│ └────────────────────────────────────────────────────────────────────────┘ │
│ ┌ 品牌（1） ─────────────────────────────────────────────────────────────┐ │
│ │ Cartier  官网 · 生效  客服中心 · 生效  门店 · 生效  已授权   查看能力 ›   │ │
│ └────────────────────────────────────────────────────────────────────────┘ │
│ ┌ 生效配置                                 [渠道：官网 Web ▾] ────────────┐ │
│ │ 配置项                        生效值    作用域    状态                    │ │
│ │ security.require_mfa           true     集团      已设置   ›             │ │
│ │  Group security hard constraint（展开查看）                              │ │
│ └────────────────────────────────────────────────────────────────────────┘ │
└─────────────────────────────────────────────────────────────────────────────┘

Orders（交易管理）目标结构
┌ 交易 eyebrow                                                                 │
│ 交易管理（Display Serif H1）                                                  │
│ 管理订单全生命周期、支付状态及风控复核              [刷新] [去销售工作区创建订单] │
│ ─────────────────────────────────────────────────────────────────────────── │
│ 订单管理   支付监控   风控复核                                                │
│ ┌ Toolbar：状态 [全部状态 ▾]  搜索 [搜索订单号/客户...]     共 4 条            ┐ │
│ │ 订单号/时间·渠道      状态    风控决策   支付状态   渠道     客户 ID    金额  操作 │
│ │ ORD-4F7B...          ● 草稿  ● 通过    ● 未支付   官网 Web  3132...   ¥77,000  详情 › │
│ │ 2026/12/20 11:39 · 官网                                               │
│ │ ─────────────────────────────────────────────────────────────────────── │
│ │ Footer：显示 1–4 共 4 条                            [上一页] [1] [下一页]  │
│ └────────────────────────────────────────────────────────────────────────┘ │
└─────────────────────────────────────────────────────────────────────────────┘
```

---

## 10. 总工时/优先级建议（供排期参考）

| 优先级 | 阶段 | 说明 |
|---|---|---|
| P0 | Stage 0–2 | Token/原语 + Shell/Workspace 样板页，先验证高级感方向与门禁 |
| P0 | Stage 3 | 交易/订单页，直接对应截图问题，统一表格/状态/操作 |
| P1 | Stage 4 | 其他业务页面批量迁移，保证全站一致性 |
| P2 | 持续 | 视觉截图基线、强化 hygiene 扫描、暗色细节与微动效打磨 |

**结论**：本方案不是“再换一套配色”，而是建立一套可执行的**克制型高级设计系统**：以 token 统一材质、以衬线/无衬线分层建立编辑感、以 StatusInline/Tag/Panel/Table 原语减少视觉噪音、以渐进披露压缩技术信息，并以 Workspace 与 Orders 作为样板页逐步覆盖全站。
