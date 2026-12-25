# External Spokes & Capability Execution Status v1.0

- **Date**: 2026-12-23
- **Status**: Batch 1 landed（平台侧治理/门控/就绪/最小能力）；真实 transport 与凭证接入待 sandbox→staging→prod
- **Baseline / commit**: 见 git log（roadmap `72a1440e` 之后的一批落地提交）
- **关联**: `EXTERNAL_SPOKES_AND_CAPABILITY_ROADMAP_v1.0.md`、`DECISIONS.md` D-127/D-128/D-129、`EVENT_BUS_DR_SLO_DRILL_ADDENDUM_v1.0.md`

## 1. 已落地（Batch 1）

| Roadmap ID | 落地内容 | 形态 | 默认状态 |
|---|---|---|---|
| R0.1 | spokes 去留决策：notification 嵌入 management；fapiao/反欺诈/carrier/OCP/第二市场/social/MyAccess 条件接入；customization 嵌入 commerce | `contracts/dependencies.yaml` lifecycle | 决策冻结 |
| R0.2 | 接入就绪可视化：`GET /api/v1/integrations/spokes`（6 spoke：mode/enabled/endpoint/credential/failClosed）+ Admin「接入就绪」面板 + 模块开关 chips | 只读治理视图 | 默认模拟/关闭，fail-closed 显式红警 |
| R1.1 | OMS live gate：`ce.spokes.oms.mode`；live 未配置 **或 transport 未接线**（`transport-wired=false`）→ 503 fail-closed，接线 switchOms/probeConnector/probeAll/queryAvailability | gate + readiness | simulated |
| R1.2 | PSP live gate（AOP 入口拦截 createIntent/createAttempt/createPayment/initiate）；live 即使配置齐全也 fail-closed（transport 未接线，绝不伪造支付） | gate | simulated |
| R1.3 | OCP/BTQ readiness + `ce.spokes.ocp.mode`；真实增量 feed 待接入 | readiness + gate 预留 | disabled |
| R1.4 | CRM readiness + `ce.spokes.crm.mode`；真实身份校验 transport 待接入 | readiness | simulated |
| R1.5 | 反欺诈 live gate：live 未配置 → 503；live 已配置走真实 HTTP risk 调用，失败保持 RPC_ERROR 不 PASS；simulated 现状保留 | gate | simulated |
| R2.1 | 渠道扩展 mini_program/popup/family：能力矩阵/可售/政策/销售工作区，受 `channelsExtended` 门控；关闭时行为与现状完全一致（政策 JSON 不注入扩展键） | 模型+UI 门控 | 关 |
| R2.2 | 第二 Marketplace / social login：readiness + 模块门（`marketplace2`、`socialLogin`）；连接器/IdP broker 实现待接入 | 门控+就绪 | 关/disabled |
| R2.3 | MyAccess staff-sync：`POST /api/v1/identity/staff-sync` 幂等 upsert + 角色全量替换；disabled → 403；未知 role/缺字段 → 400 无部分写入 | 嵌入 management + 幂等迁移 V9 | 关 |
| R2.4 | Notification 嵌入 management：`GET /api/v1/notifications`、`POST /send`；disabled → 403；enabled 未配置 → 503；配置齐全仅落 PENDING（不伪造 SENT）；幂等迁移 V8 | 嵌入 + 迁移 | 关 |
| R2.5 | fapiao/Documents：readiness + `ce.spokes.fapiao.mode` + fapiao-xforce 适配器 conditional；provider transport 待接入 | readiness | disabled |
| R2.6 | 定制旅程最小落地：quote/quote-line `customization` 持久化（V40 幂等加列）+ 快照/contentHash + 报价/订单 GET 回显；disabled 传入 → 400 | 嵌入 commerce + 迁移 | 关 |
| R2.7 | Carrier readiness + `ce.spokes.carrier.mode`；真实 booking/tracking transport 待接入 | readiness | simulated |
| R3.2/R3.3 | 演练 addendum 文档（checklist + 出口标准）；本地不出演练结论 | 文档 | 待 staging 窗口 |
| 横切 | Helm values 全量新开关默认关/模拟；admin-bff module-availability 扩展 7 键；i18n parity；E2E 覆盖门控开/关与 fail-closed | 治理 | 默认关 |

## 2. 验证（Batch 1 出口）

- 后端：integration 81/81、management 13/13、payment 12/12、commerce 61/61、admin-bff 102/102（含启动/ArchUnit/迁移/新增 gate 测试）；`make harness-check` 全绿。
- 前端：`npm run verify` 全绿（i18n 4210 键 parity）；全量 Playwright **232 passed**（含就绪面板/fail-closed/渠道门控开关两态）。
- 本地 H2 真栈重启后：`run-ui-smoke.mjs` 12 步 PASS（仅预期 403）；live 抽查：spokes 默认 simulated/disabled 且 failClosed=false；module-availability 新键全 false；notification/send 与 staff-sync disabled → 403。
- 红线核查：live/enabled 未配置一律 fail-closed（403/503/400 语义明确）；无模拟冒充 live/SENT/支付成功；租户隔离与权限注解保持。

## 3. 待后续批次（需真实环境/凭证，不得伪造）

1. **真实 transport**：OMS/PSP/CRM/OCP-BTQ/carrier/fapiao/marketplace2 的 production 端点 + `secret:` 凭证引用 + 映射版本化 + 对账；按 sandbox→staging→prod 渐进开 flag。
2. **PSP transport 接线**：当前 live 即使配置齐全也 fail-closed（payment-service 渠道仍为 mock）；接真实渠道后解除。
3. **定制下探**：cart_items/order_items 列与 OMS 传递（本批仅在 quote/quote-line + 订单回显）。
4. **Notification provider transport**：真实短信/邮件/微信发送与重试/DLQ（本批仅 PENDING 落库）。
5. **Social IdP broker / MyAccess SCIM 生产对接 / 第二市场连接器实现**。
6. **Phase 3 演练**：事件总线/DR/密钥轮换/SLO 闭环需 staging 窗口（addendum checklist）。
7. **retired 域归档执行**（R3.1）按 `LEGACY_SERVICE_ARCHIVAL_PLAN.md` 推进。

## 4. 回滚

所有新能力默认关/模拟；逐项 flag 关闭或 revert 对应提交即可回到现状；迁移均幂等加表/加列，回滚不需要删数据；dependencies.yaml 为元数据变更。

## 5. 两轮功能自检（2026-12-23）

### Round 1 — 启用态实测 + 缺陷发现
以启用开关重启本地栈（OMS live+endpoint+credential、OCP live 未配置、notification/myaccess/customization/channelsExtended 开启）实测：
- **发现缺陷 #1（已修）**：OMS `mode=live` 且 endpoint/credential 齐全时，gate 放行后仍走模拟路径返回 `SIMULATED_UNPROBED`（HTTP 200）——**模拟冒充 live**。修复：新增 `ce.spokes.<key>.transport-wired`（默认 false）；live 且 transport 未接线一律 503 fail-closed；readiness `failClosed` 纳入该条件；Helm values 补默认 false；新增/更新单测（integration 84/84）。
- 启用态验证通过：OMS live 未接线 probe/switch/availability → 503；readiness oms/ocp failClosed=true；notification send → 200 且仅 `PENDING`（不伪造 SENT），list 可见；MyAccess sync CREATED→UPDATED 幂等、未知 role 400；customization quote 级+行级回显、订单 GET 回显（`engraving`/`size`）；module-availability 新键按开关返回；前端能力矩阵/销售下拉 6 渠道、就绪面板 live+fail-closed 红警、无 console error。

### Round 2 — 默认态回归 + 全量复验
恢复默认开关重启栈：
- 默认 spokes simulated/disabled 且 failClosed=false；OMS 模拟 probe 200（现状不变）；notification disabled→403；customization disabled 传入→400；module 门全 false；前端能力矩阵/销售下拉回到 3 渠道、就绪面板 simulated 无红警、无 console error。
- 后端五模块全量 272 tests 全绿（integration 84 / commerce 61 / payment 12 / management 13 / admin-bff 102）；`npm run verify` 全绿；全量 Playwright **232 passed**；`run-ui-smoke.mjs` 12 步 PASS（403 仅为步骤内故意 mock 的 landscape，已加 403 URL 日志便于诊断）。
- 结论：Batch 1 功能在启用/默认两态均真实可用；live 真实 transport 仍待凭证接入（fail-closed 保持）。

## 6. 页面融合（适配器目录 / 适配器观测 / 运行与治理，2026-12-23）

- **Step 1 统一列表语法**：新增共享 `ConnectorBlock`（类型图标 + 名称/ID + deriveHealth 状态徽标 + 来源/类型/环境 + 最近探测 + 动作），适配器目录与运行与治理复用；目录保留配置元数据网格，运行保留探测/详情动作；运行列表扁平化（移除类型分组头），两页行语法完全一致；`connectorTypeIcon` 共享。
- **Step 2 观测并入运行**：`/av/adapters` 重定向到 `/ic/landscape?tab=runtime`；侧边栏"适配器观测"移除；`AdapterGalleryView` 删除；其唯一独有内容（退役 legacy 适配器探测）成为运行页默认折叠、明确 Legacy 标记的 `LegacyAdapterProbesPanel`（av:view 门控）；重复的连接器上表移除（每页单次 landscape fetching）。
- **验证**：verify 全绿（4191 i18n 键）、Playwright 234 passed（含跨页状态标签一致性断言、重定向断言、legacy 折叠断言）、H2 smoke 12 步 PASS、真栈截图两页行语法一致、无 console error。决策 D-131。

## 7. 全景退役与浏览器复检优化（2026-12-23）

- **全景（Overview）退役**：融合后全景成为连接器实体的第四份重复渲染（自有卡片/网格语法+5 过滤器）。其独有能力已吸收：OMS 切换移入运行与治理行（同 `isSwitchEligible` 门+确认对话框）；连接器事实源已在目录+运行。`/ic/landscape` 默认 `tab=runtime`，`?tab=overview`/缺省 tab 经 replace 导航规范化；侧边栏全景入口移除；`IntegrationLandscape.tsx` 删除；命名退役（integration.title / menu.integrationLandscape → Integration Connectors / 集成连接器）。集成区仅余三视图：OMS 与可售 / 适配器目录 / 运行与治理。
- **浏览器复检优化**：标题层级修正（运行摘要/接入就绪/主数据/遗留探测头与新增目录列表头均为真 h2；目录列表新增"连接器配置 n/n"节头）；目录只读提示紧凑化；运行无匹配态改用共享 EmptyState；集团作用域下运行 OMS 行显示与目录一致的 Maison 专属徽标；共享 `data-testid="connector-block"` 取代旧 overview testid。两页基础排序一致；运行仅将"需要关注"置顶（过滤芯片明示）。
- **验证**：tsc / i18n 4185 parity / hygiene 全绿；Playwright 234 passed；H2 smoke 12 步 PASS；in-app browser 探针确认 URL 规范化、标题随视图、零横向溢出、遗留探测默认折叠、无"全景"残留；真栈 zh 截图两入口行语法一致。决策 D-132。

## 8. 服务目录按 lifecycle 分组改造（2026-12-23）

- **问题**：旧 `/sc/services` 将四种实体（active 可部署 / embedded 内嵌 / conditional 条件 spoke / legacy-retired 归档）混排单表；健康列四种语义等权；lifecycle/deployment/health 三列重复同一事实；分页切断语义组。
- **改造**：共享 `ServiceBlock` 块状行 + 四个 lifecycle 分区，每区一套状态语法：运行服务=真实探针（UP/DOWN/DEGRADED/UNKNOWN+延迟+replicas+discovery）；内嵌模块=中性"内嵌 · 随宿主"+宿主芯片（点击定位宿主行）；条件接入=中性"未监控 · fail-closed"+共享 `ic-spoke-readiness` 缓存的权威 mode chip+fail-closed 徽标+权限门控就绪链接；历史归档=默认折叠区（取代 includeLegacy 开关）。删除冗余 deployment 列；单次全量 fetch（size=200/includeLegacy=true）客户端分组过滤，取消分页；health 过滤仅作用于运行服务；组内 category→name 排序；组计数+运行健康 chips。
- **验证**：tsc / i18n 4190 parity / hygiene 全绿；Playwright 234 passed；H2 smoke 12 步 PASS；browser 探针 5/8/11 行+归档 30 行折叠、宿主跳转定位、aria-expanded 翻转、零溢出；真栈 zh 截图每区语法正确、spoke mode chip 权威（模拟/禁用）、无 console error。决策 D-133。

## 9. 服务目录主轴修正为实体角色 + 网格布局（2026-12-23）

- **修正 D-133**：lifecycle 主轴把适配器撕进内嵌/条件两区并与核心服务混排。新主轴=实体角色（`serviceKind`）：运行服务（active 非 adapter）/ 业务服务与模块（非 adapter 内嵌+条件）/ 适配器与连接器（category=adapter 全生命周期聚拢）/ 历史归档（折叠）。lifecycle 降为卡片内状态语法（`serviceLifecycle`）+ 组内排序（内嵌先于条件）+ 节头构成 chips（内嵌 n / 条件 n），组内混合显式可见。
- **网格布局**：响应式等高卡片网格（1/2/3 列 @ base/md/xl）；卡片=身份+状态语法徽标+category+描述+meta（宿主芯片/discovery/replicas/mode/就绪链接/文档）+版本/详情脚栏。
- **验证**：tsc / i18n 4193 parity / hygiene 全绿；Playwright 234 passed；H2 smoke 12 步 PASS；browser 探针 5/11/8 卡+归档 30 折叠、适配器完全独立（内嵌 2+条件 6）、等高行、零溢出；1440 zh 截图三列网格、卡片语法与权威 mode chip 正确、无 console error。决策 D-134。

## 10. 服务目录退出适配器陈列（2026-12-23，执行 1/2/4/5，3 不做）

- **1 移除适配器分区**：非退役 adapter 单元不再进目录；适配器单一入口=集成中心（目录=配置、运行=健康/就绪）。目录=运行服务 5 + 业务服务与模块 11 + 历史归档 30（折叠）。
- **2 退役适配器留归档**：历史事实，折叠区不变。
- **4 宿主抽屉内嵌反查**：ServiceDetailDrawer 新增"内嵌模块"区（embeddedIn==宿主，共享 `service-registry-all` 缓存，新 `useAllServices` hook；点击跳子抽屉）；adapter-framework/oms-sap-adapter 等内嵌库经 integration-runtime 抽屉可达（实测 6 子：内嵌 2+条件 4）。
- **5 目录不再复述 spoke 治理**：ServiceBlock 移除 mode chip/fail-closed 徽标/就绪链接；ServicesTab 移除 spokeQuery/SERVICE_SPOKE_KEY/权限门；权威 mode/fail-closed 仅在运行与治理就绪面板。
- **验证**：tsc / i18n 4192 parity / hygiene 全绿；Playwright 234 passed（含抽屉内嵌列表新断言）；H2 smoke 12 步 PASS；browser 探针目录无适配器分区/carrier 行、抽屉反查与跳转正确；1440 zh 截图确认；无 console error。决策 D-135。

## 11. 退役非生产可售查询工具（2026-12-23）

- 删除「库存可售查询」非生产工具卡（AvailabilityPanel 623 行）：SKU/数量/渠道/节点/销售主体表单、模拟结果覆盖、查询按钮、集团只读横幅、依赖查询的缓存投影回读（无查询即不可达）。连带删除抽屉 Query Availability 动作、页面 canQueryPermission/handleAvailabilitySuccess/availabilityResetKey/refreshEpoch、barrel export。
- OMS Tab 更名 OMS 绑定 / OMS Binding（tab+侧边栏）；仅余当前绑定摘要、授权与可切换矩阵（切换动作）、切换历史。集团横幅与未绑定空态改述为绑定治理。44 个废弃 i18n 键清理；e2e 改为断言工具缺席+保留切换/历史/过滤/导出；smoke 步骤更名并以缺席守卫替换可售断言（切换流保留）。
- 验证：tsc / i18n 4148 parity / hygiene 全绿；Playwright 234 passed；H2 smoke 12 步 PASS（切换流 intact）；browser 探针无 #availability-sku/库存可售查询、OMS 页=绑定+矩阵+历史、标题匹配、零溢出；maison zh 截图确认；无 console error。决策 D-136。

## 12. 适配器目录采用服务目录式网格卡片（2026-12-23）

- 目录列表改响应式等高卡片网格（1/2/3 列 @ base/md/xl），与服务目录同语法。共享 `ConnectorBlock` 增 `variant`（row/card）与 `badges` 槽：卡=身份头（类型图标+名称/ID）→健康徽标+类型/来源/只读/Maison 专属徽标→描述→两列配置元数据（提供方/映射、实例/环境/版本、认证/凭证、配置来源/版本）→健康路径/详情→固定脚栏（最近探测+查看详情）。运行与治理保持行变体，D-131 单语法不变量跨布局成立。
- 验证：tsc / i18n 4148 parity / hygiene 全绿；Playwright 234 passed（含跨页状态标签一致性）；H2 smoke 12 步 PASS；browser 探针 9 卡等高 330px、脚栏动作、md/390 零溢出；1440 zh 截图三列网格与目录语法一致；无 console error。决策 D-137。

## 13. 块面改白底 + 适配器目录按类型分组（2026-12-23）

- **白底**：ConnectorBlock（row+card）与 ServiceBlock 块面 `bg-surface-page`→`bg-surface-card`（白），图标盒反转为 `bg-surface-page` 保持对比；目录卡/运行行/目录卡统一（暗色主题 token 自动跟随）。
- **类型分组**：目录网格按连接器类型分区（h2+类型图标+标签+计数），序 oms→payment→channel→logistics→sap→crm→其余字母序；组由过滤后列表派生（搜索/类型过滤隐藏空组）；聚合"连接器配置"头退役（i18n 键删除）。运行保持扁平 triage 行+健康过滤芯片；服务目录保持角色分组。
- 验证：tsc / i18n 4147 parity / hygiene 全绿；Playwright 234 passed；H2 smoke 12 步 PASS；browser 探针两页卡面 rgb(255,255,255)、六类型区（OMS 3/支付 2/渠道 1/物流 1/SAP 1/CRM 1）、零溢出；1440 zh 截图白卡+类型组头；无 console error。决策 D-138。

## 14. 内联政策横幅收进提示弹层（2026-12-23）

- 移除两处常驻横幅：页级「集团工作空间 — 集成只读视图」（全 tab）与目录「只读适配器目录」note（含探测芯片）。改由新共享 `HintPopover`（components/ui）承载：Info 小按钮（aria-label=政策标题、aria-expanded/controls/haspopup）→ 非模态白色弹层（role=dialog，标题+描述+探测徽标）；Escape/外部 mousedown 关闭并回焦触发器。集团提示置于作用域条身份旁（仅 isGroup）；目录提示置于工具栏搜索后（双工作空间）。默认零内联政策文本。
- e2e 改为开合弹层断言+跨页面作用域切换的触发器存在/缺席断言。
- 验证：tsc / i18n 4147 parity / hygiene 全绿；Playwright 234 passed；H2 smoke 12 步 PASS；browser 探针零内联 note/status 横幅、两触发器、弹层全文+芯片、Escape/外部点击关闭且 aria-expanded 翻转；1440 zh 开/合截图确认；无 console error。决策 D-139。

## 15. 运维监控关键点扩展 + 服务监控详情页（2026-12-23）

- **后端**：新增 `RuntimeMetricsService` 并行抓取 5 个 Runtime 的真实 `/actuator/metrics`（10s TTL 缓存）：资源（CPU/堆/线程/运行时长/磁盘）、HTTP 流量与错误（总请求/成功/4xx/5xx/5xx 率/平均与最大延迟/进行中）、HikariCP 连接池（活跃/空闲/等待/上限/获取超时）、消息（Inbox/Outbox 待处理与最久滞留、未解决 DLQ）与日志错误/告警计数；缺失指标保持 null、目标不可达 `available=false`+原因（零伪造）；新增租户域汇总 `domainSummary()`（订单/退货、支付意图/对账、待处理事件，逐段 fail-soft）。端点 `GET /admin/api/v1/monitoring/runtime-metrics`、`/monitoring/domain-summary`（权限 dc:infra:view|ic:adapter:view|av:view）。
- **前端**：`monitoringApi` + 共享 `RuntimeMetricsSections`/`DomainSummarySections`/`useMonitoringQueries`；`/dc/infra`、`/dc/services` 卡片显示实时指标芯片 + 「监控详情」链接；新路由 `/dc/infra/:serviceName`、`/dc/services/:serviceName` → `ServiceMonitorDetail`（健康探测+资源/流量错误/连接池/消息失败+租户业务量与失败，返回列表/刷新）；`database` 归类为 infra。运行与治理连接器行新增「监控」链接 → `/ic/connectors/:connectorId`（`ConnectorMonitorPage`：健康概览+探针/操作计数+失败列表+实时探测历史+操作历史+宿主 Runtime 指标，返回运行与治理）。i18n `monitoring.*`、mock、a11y 路由、Playwright 新 spec、真栈 smoke 新步骤。
- **验证**：admin-bff 105 tests 通过（含 RuntimeMetricsServiceTest）；i18n 4260 parity / hygiene / verify 全绿；Playwright 244 passed；H2 smoke 13 步 PASS（新监控详情/回退步骤真栈通过）；实调端点返回 5 Runtime 真实指标与域汇总；zh 截图确认列表芯片、详情分区与连接器监控页；无 console error。决策 D-140。

## 16. 导航重组：适配器按类型子菜单 + OMS 融合 + 运行与治理移入运维监控（2026-12-23）

- **集成子菜单按类型**：OMS 适配器与绑定（`?tab=oms` 融合视图）/ 支付适配器 / 渠道适配器 / 物流适配器 / SAP 适配器 / CRM 适配器；移除侧边栏聚合「适配器目录」入口（直链仍可用）。`AdapterDirectoryPanel` 新增 `fixedType`：锁定类型、隐藏类型下拉、URL type 变化同步；类型视图标题 `{{type}}适配器`。OMS Tab=绑定治理（当前绑定/授权矩阵/切换历史）+ OMS 适配器卡（`fixedType="oms"`），标签更名「OMS 适配器与绑定」。
- **运行与治理移入运维监控**：集团菜单=基础设施/业务服务/运行与治理；Maison 菜单新增运维监控区（仅运行与治理，DC 页保持仅集团）；区块权限 `['dc:infra:view','ic:adapter:view']`，路由守卫不变。SideNav 高亮同时比较 tab 与 type，`/ic/connectors/:id` 高亮运行与治理；TopBar 面包屑运行态与连接器监控页改为运维监控；`setTab` 清除 type 参数。i18n 新增适配器类型菜单键并删除废弃 menu.integrationAdapters。
- **验证**：tsc / i18n 4265 parity / hygiene / verify 全绿；Playwright 244 passed（新 IA 测试覆盖六子菜单、支付锁定视图、OMS 融合页 BAISON_V1、运维监控下运行与治理；既有分组/只读/监控测试同步更新）；H2 smoke 13 步 PASS（含折叠区打开辅助、OMS 融合卡+锁定过滤、支付适配器子菜单）；截图确认双空间侧边栏与无 console error。决策 D-141。

## 17. 适配器声明式配置编辑器（validate → apply，开关门控）（2026-12-23）

- **后端**：`IntegrationConfigService.getConnectorConfig` + `GET /api/v1/integrations/connectors/{connectorId}/config`（ic:adapter:config；返回连接器+实例声明式定义用于预填；支付连接器 403，缺失 404）；validate/apply 端点不变（apply 受 `CE_INTEGRATION_CONFIG_APPLY_ENABLED` 默认 false fail-closed，成功写审计）。
- **前端**：`ConnectorConfigEditor` 弹窗（连接器字段 id/name/type/version/owner/simulated/description + 可增删实例：id/environment/endpoint/authMode/credentialRef/provider/mappingProfile/healthPath/timeoutMs；凭证仅非秘密引用 env:/config:/secret:）；客户端+后端校验错误展示；「校验」dry-run 结果（errors / planned changes）；「应用」需当前未改动载荷已校验通过 + `configApplyEnabled` + 二次确认；开关关闭显示 CE_INTEGRATION_CONFIG_APPLY_ENABLED 提示并禁用应用（仍可校验）；应用成功关闭弹窗、刷新 landscape、显示"已应用并写入审计"。入口：详情抽屉「配置」（集团/支付只读/无 ic:adapter:config 权限隐藏，页面级与 RuntimePanel 内部抽屉均接线）；目录工具栏「新建连接器」（权限+Maison+开关门控；支付类型子菜单隐藏；类型随子菜单预设并锁定）。
- **测试**：mock 路由 + 新 `adapter-config` Playwright spec 5 例（编辑校验应用载荷、开关关闭仅校验+支付只读、新建流程、auditor 无权限隐藏、集团只读）；smoke 增加真栈校验→应用（本地验证脚本开启开关）与工作空间切换等待；44 个 i18n 键。
- **验证**：integration-runtime 85 tests 通过；i18n 4309 parity / hygiene / verify 全绿；Playwright 254 passed；H2 smoke 13 步 PASS（真栈预填/校验/应用+审计横幅；仅故意 mock 的 landscape 403）；zh 截图确认预填表单；无 console error。决策 D-142。

## 18. 编辑入口显性化：卡片级「配置」+ 集团只读提示（2026-12-23）

- 用户反馈看不到编辑能力：编辑器原只在详情抽屉内且集团工作空间完全隐藏。新增 `isConnectorConfigurable`（oms/logistics/sap/crm/channel，排除支付），在适配器目录卡片（OMS 融合视图与各类型子菜单）与运行与治理连接器行直接提供「配置」按钮；Maison 直接打开 `ConnectorConfigEditor`；集团工作空间显示**带提示的禁用态按钮**（tooltip 说明切换 Maison 后可配置）；详情抽屉保留；集团只读提示弹层文案补充连接器配置需 Maison；新 i18n 键 configGroupReadOnlyHint。
- 验证：tsc / i18n 4310 parity / hygiene / verify 全绿；Playwright 254 passed（adapter-config spec：卡片按钮直开编辑器、集团禁用态+tooltip、auditor 不可见）；H2 smoke 13 步 PASS（含卡片级配置断言）；双空间 zh 截图确认；无 console error。决策 D-143。

## 19. 适配器生命周期管理落地（上线/下线/退役/恢复/批量 + 历史）（2026-12-23）

- **后端**：V13 幂等迁移（connector_instances.enabled/lifecycle_changed_*；connectors.retired/retired_*），生命周期与健康状态分离；IntegrationLifecycleService + 端点 lifecycle/retire/restore/bulk/history；权限 ic:adapter:lifecycle；开关 ce.integration.lifecycle.enabled 默认 false（Helm false，本地验证脚本 true）。安全门：reason 必填、启用健康门+ack、在用 OMS 绑定禁止下线、retired 只读、幂等、审计+操作事件。landscape 暴露 enabled/retired；config apply 同步 enabled 并拒绝 retired。
- **前端**：parseIntegration 携带生命周期字段；deriveHealth/isSwitchEligible/isConnectorConfigurable 尊重 retired/enabled；目录卡片+运行行「上线/下线」「退役/恢复」（集团禁用+tooltip、开关关闭禁用、支付排除）；生命周期过滤；批量上线/下线（作用于过滤集）；ConnectorLifecycleDialog（原因+未健康 ack+警告）；连接器监控页生命周期历史。
- **验证**：integration-runtime 91 tests 通过；i18n 4342 parity / hygiene / verify 全绿；Playwright 256 passed（含 6 例生命周期 spec）；H2 smoke 13 步 PASS（真栈下线→上线+审计横幅）；zh 截图确认徽标/操作/过滤/批量/确认弹窗；无 console error。决策 D-145；Phase 3（Payment 域）另立项。

## 20. OMS 页面布局重构（适配器网格置顶 + 紧凑绑定/切换表 + 历史折叠）（2026-12-24）

- 移除大「当前 OMS 绑定」详情卡与宽授权矩阵卡；合并为单张紧凑「OMS 绑定与切换」表（连接器/健康/已绑定/已授权/操作；细行；切换+查看详情；表头当前绑定徽标）。切换历史改默认折叠（筛选/导出/分页收进折叠区）。OMS 分支重排：适配器网格+单一工具栏置顶（主体），绑定表次之，历史置底。运行行瘦身（Configure/lifecycle 移至目录卡/抽屉），ConnectorBlock 行操作可换行修复中宽溢出。作用域条保留唯一当前 OMS 摘要。smoke 幂等（步骤起始归一绑定到 primary；断言原因前展开历史）。
- 验证：tsc/hygiene/i18n 4343 全绿；Playwright 266 passed；H2 smoke 13 步 PASS；zh 整页截图主区高度 ~2000→~1070，无三重元数据重复；无 console error。决策 D-147。

## 21. 适配器卡片紧凑化 + 元数据点击展开（2026-12-24）

- 适配器网格卡片默认仅展示摘要（图标+名称/ID、健康+类型/来源/生命周期/只读徽标、1–2 行描述）；配置元数据（最近探测、提供方/映射、实例/环境/版本、认证方式、配置来源/版本、健康路径+详情）收进每卡「展开/收起」折叠区（aria-expanded + aria-controls）。脚栏=展开切换+操作按钮。运行行变体不变。新增 i18n lastProbeLabel。
- 验证：tsc / i18n 4344 parity / hygiene / verify 全绿；Playwright 266 passed（目录/OMS 测试改为断言默认折叠、展开后可见）；H2 smoke 13 步 PASS；zh 截图确认紧凑卡片与展开面板（OMS 页主区高度 923 vs 展开 1133）；无 console error。决策 D-148。

## 22. 集成页作用域条精简美化（2026-12-24）

- 单行工具栏+细分隔线：作用域（图标+名称+mono 徽标+仅本页 Tag+集团提示按钮）/ 本页数据源（200px 紧凑下拉）/ 环境 mono 徽标 / OMS 页当前绑定精简芯片（_group 冗长说明移除，提示弹层与 OMS 面板已覆盖） / 右侧：时钟图标+时间（label 收进 title）、短文案「自动刷新」开关、图标刷新按钮（aria-label/title）。新增 i18n autoRefreshShort。
- 验证：tsc / i18n 4345 parity / hygiene / verify 全绿；Playwright 266 passed；H2 smoke 13 步 PASS；zh 截图（集团+Maison）确认 1440 单行不换行；无 console error。决策 D-149。

## 23. 作用域条二次精简（移除重复作用域与 OMS 芯片）（2026-12-24）

- 移除独立「作用域」段（与平台工作空间切换器及下拉显示重复）；移除 OMS 页内联「当前 OMS」芯片（绑定表头已有当前绑定徽标，OMS 面板已解释集团只读）。保留：本页数据源下拉（236px 完整显示）+ 仅本页 Tag + 集团提示按钮、环境徽标、右侧时间/自动刷新/刷新。条=本页数据源 [select] (i) | 环境 dev ... 时间 | 自动刷新 | ↻。
- 验证：tsc / i18n 4345 parity / hygiene / verify 全绿；Playwright 266 passed（集团用例改断言下拉值）；H2 smoke 13 步 PASS；zh 截图确认集团/Maison 单行极简；无 console error。决策 D-150。

## 24. 本页数据源下拉统一为共享 Select 组件（2026-12-24）

- 作用域条原始 <select> 替换为共享 `NativeSelect`（SelectBase：40px 描边触发器、统一悬停/聚焦环、旋转箭头、选项列表带选中对勾与键盘导航；隐藏原生 select 代理保留 #integration-workspace-switch 与 selectOption 语义）；宽度 280px 完整显示选项文案。
- 验证：tsc / i18n 4345 parity / hygiene / verify 全绿；Playwright 266 passed；H2 smoke 13 步 PASS；zh 截图确认触发器与展开面板风格统一；无 console error。决策 D-151。

## 25. 适配器卡片标签分布优化（状态右上角 + 属性下置 + 去重复类型标签）（2026-12-24）

- 卡片头部右上角纵向放置健康徽标 + `cornerBadges`（生命周期：已启用/已停用/已退役）；头部下方徽标行仅保留次要属性（来源、只读、Maison 专属）；移除与分区标题重复的每卡类型徽标（OMS）。右上角 max-w 55% 纵向堆叠，长名称（如 OMS-Baison Canary）完整显示。运行行不变。
- 验证：tsc / i18n 4345 parity / hygiene / verify 全绿；Playwright 266 passed；H2 smoke 13 步 PASS；zh 截图确认右上角状态标签+下方属性行、名称不截断；无 console error。决策 D-152。

## 26. 适配器卡片视觉优化（柔和状态/属性标签 + 紧凑幽灵操作 + 舒适留白）（2026-12-24）

- 状态（健康+生命周期）改为右上角圆点状态（StatusInline），属性改为无边框柔和 MetaTag（模拟来源警示色、只读/Maison 专属中性）；操作按钮由描边 secondary 改为紧凑幽灵按钮（32px 高）单行排布；Button 接入 cn/twMerge 支持尺寸覆盖。按反馈加大留白：卡片 p-3.5、头部 gap-2.5、角标/徽标 gap-1.5、描述 mt-2、底栏 pt-3、网格 gap-4、展开面板 p-3。
- 验证：tsc / i18n 4345 parity / hygiene / verify 全绿；Playwright 266 passed；H2 smoke 13 步 PASS；zh 截图（集团+Maison）确认留白舒适、状态点右上角、柔和属性标签、单行操作；无 console error。决策 D-153。

## 27. 不可操作按钮直接隐藏（2026-12-24）

- 卡片操作（上线/下线、退役/恢复、配置）在不可操作场景（集团只读、lifecycle 开关关闭、无权限、支付归属）不再渲染禁用态，直接隐藏；只读说明保留于集团提示弹层与 OMS 面板注记；展开/查看详情保留。清理废弃 i18n 键 configGroupReadOnlyHint；e2e 更新为断言按钮缺席+提示/详情存在。
- 验证：tsc / i18n 4344 parity / hygiene / verify 全绿；Playwright 266 passed；H2 smoke 13 步 PASS；zh 截图确认集团卡片仅 展开+查看详情；无 console error。决策 D-154。

## 28. 连接器抽屉优化：移除「打开适配器」+ 分区横线（2026-12-24）

- 移除抽屉脚栏「打开适配器」按钮及 onOpenAdapters 接线（Drawer/RuntimePanel/Page），删除废弃 i18n 键 integration.openAdapters；抽屉内容区块（连接详情/健康状态/授权与绑定/最近操作）统一用横线分隔（border-t + pt-4）。
- 验证：tsc / i18n 4343 parity / hygiene / verify 全绿；Playwright 266 passed；H2 smoke 13 步 PASS；zh 截图确认脚栏仅「关闭」、各分区横线清晰；无 console error。决策 D-155。

## 29. 运行与治理（监测）页移除切换按钮（2026-12-24）

- 移除 `RuntimePanel` 连接器卡片的「切换」操作及 `canSwitch/onSwitchOver` 属性接线（`IntegrationLandscapePage` 同步移除）；OMS 切换仅保留在「OMS适配器」的 OMS 绑定与切换表（`OmsBindingPanel`）中。e2e 用例改为在 OMS 绑定表切换并断言监测页无 Switch Over；smoke 流程同步改为在 OMS适配器页完成切换、监测页仅校验无切换按钮与时间线记录。
- 验证：`npm run verify` 全绿（i18n 4343 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 266 passed；真栈 H2 smoke 13 步 PASS（403 仅故意 mock 的 landscape）；无未预期 console error。决策 D-156。

## 30. 适配器接口配置展示补齐（接口端点 + 超时）（2026-12-24）

- **后端**：`IntegrationGovernanceService.landscape` 连接器视图新增所选实例的 `endpoint`、`timeoutMs`（只读、不暴露凭证引用，仅保留既有 `credentialConfigured`）；集成运行时 91 测试通过（landscape 断言返回 `sim://oms-baison` 且包含 `timeoutMs` 键）。
- **前端**：`IntegrationConnector`/`parseIntegration` 透传 `endpoint`、`timeoutMs`；`AdapterDirectoryPanel` 展开元数据与 `IntegrationDetailDrawer` 连接详情新增「接口端点」「超时」；新增 `integration.endpoint` / `integration.timeoutMs` 双语键；mock landscape 补齐字段，Playwright 与真栈 smoke 断言展开 OMS 卡片可见接口端点。旧版按接口清单/字段映射的写入口仍保持退役，接口配置统一由连接器实例声明式配置承载。
- **验证**：`npm run verify` 全绿（i18n 4345 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 266 passed；真栈 H2 smoke 13 步 PASS（仅故意 mock 的 landscape 403）；真实 H2 栈 OMS-Baison 卡片展开显示接口端点 `sim://oms-baison`，抽屉同步显示；决策 D-157。

## 31. OMS 页面重构：切换并入卡片 + 当前生效 OMS 与对接 API 清单（2026-12-24）

- **后端**：新增 `GET /api/v1/integrations/oms/effective`（`ic:adapter:view`），返回当前 Maison 绑定 OMS 的生效连接器/实例配置、绑定更新时间、最近切换、运行开关/spoke 就绪与 9 项真实对接接口清单：穿透（实时可售查询）、主动请求（健康探测、Saga→admin-bff 兼容下单/取消钩子）、OMS 推送（已接线 Baison Webhook + 仅契约的 handoff.accepted/allocated/shipped 事件）、本地投影（可售投影读取）；模拟/旧兼容/仅契约/未接线/fail-closed 均如实标注，不伪造。集成运行时 92 测试通过（新增 effective 端点配置与分组断言、Group 空态、权限注解）。
- **前端**：移除「OMS 绑定与切换」表；符合条件的 OMS 卡片直接显示主按钮「切换」并保留绑定校验（已绑定卡片显示「当前生效」标记）；切换历史保留为折叠 `OmsSwitchHistoryPanel`。新增 `OmsEffectivePanel`：当前生效 OMS 配置网格（实例/环境、提供方/映射、接口端点、健康路径、认证、超时、配置来源、授权/绑定时间、最近切换）+ 运行态 chips（OMS 接入模式、模拟器、健康探测、回调验签）+「对接 API 清单」分类筛选与块状卡片（平台入口/目标接口/协议鉴权/状态）。Mock 路由动态维护绑定与 effective 数据；Playwright 覆盖卡片切换、effective 更新（BAOZUN inventory path/未接线 webhook）、分类筛选、Group 只读空态、历史展开；smoke 改为卡片切换并断言当前生效面板内容。
- **验证**：`npm run verify` 全绿（i18n 4414 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 266 passed；真栈 H2 smoke 13 步 PASS（仅故意 mock 的 landscape 403）；真实 H2 栈截图确认布局清晰、接口分类计数（主动请求 3 / 穿透 1 / OMS 推送 4 / 本地投影 1）、1440 无横向溢出、无 console error。决策 D-158。

## 32. 对接 API 清单改为行级表格（2026-12-24）

- `OmsEffectivePanel` 的「对接 API 清单」由双列卡片改为行级表格（每接口一行）：接口/用途（名称+说明）、交互方式（分类徽标+方向）、平台入口、目标接口、协议/鉴权、状态；保留分类筛选与计数，表格外包裹 `overflow-x-auto max-w-full` 避免页面横向溢出。新增 `colInterface`/`colPattern`/`colState` 双语键。
- 验证：`npm run verify` 全绿（i18n 4417 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 266 passed；真栈 H2 smoke 13 步 PASS；真栈 zh 截图确认 9 行表格对齐、无横向溢出、无 console error。决策 D-159。

## 33. 对接 API 清单表格样式强化（2026-12-24）

- 行级清单升级为标准网格表格样式：表头 `bg-surface-subtle` + 明确底/左分隔线；单元格使用可见横纵边框（`border-surface-border/70`）；表体奇偶行轻量底色 + hover 高亮；外层圆角边框容器 + 内部横向滚动。列保持：接口/用途、交互方式、平台入口、目标接口、协议/鉴权、状态。
- 验证：`npm run verify` 全绿（i18n 4417 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 266 passed；真栈 H2 smoke 13 步 PASS；真栈 zh 截图确认网格表格样式、列对齐、无页面横向溢出、无 console error。决策 D-160。

## 34. 当前生效 OMS 改为卡片背景高亮，移除当前生效概览块（2026-12-24）

- 移除 `OmsEffectivePanel` 中原「当前生效 OMS」配置概览块（连接器/配置网格、运行态 chips、最近切换），仅保留「对接 API 清单」行级表格，并在标题下用一行上下文标明当前生效 OMS：`基于当前生效 OMS：{{name}} · {{provider}} / {{mapping}}`。
- 当前生效 OMS 卡片改为 `bg-status-info-bg` 背景色 + `border-status-info-border` 边框高亮（`aria-current="true"` + sr-only 当前生效），移除可见「当前生效」标签；移除未用 `connectors` prop；新增 `interfaceInventoryContext`/`loadFailed` 双语键。
- 验证：`npm run verify` 全绿（i18n 4419 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 266 passed；真栈 H2 smoke 13 步 PASS（含卡片高亮唯一性与清单上下文断言）；真栈 zh 截图确认当前生效卡片背景高亮、无概览块、9 行网格表格清晰、无页面横向溢出、无 console error。决策 D-161。

## 35. 其余适配器页面统一生效高亮与对接 API 清单（2026-12-24）

- **后端**：`GET /api/v1/integrations/adapters/{type}/effective`（`ic:adapter:view`；旧 `/oms/effective` 保留兼容）返回 `highlightedConnectorIds` 与按类型的真实接口清单：OMS 9 项不变；支付 4 项（Payment Runtime/PSP 只读，`EXTERNAL_OWNED`）；渠道 7 项（TmallAdapter 能力/契约，`CAPABILITY_ONLY`/`CONTRACT_ONLY`）；物流 5 项（LogiAdapter 能力、SF 回调未接线、签收事件契约）；SAP 6 项（3 项本地主数据投影 + PO 适配器能力 + 事件契约）；CRM 7 项（admin-bff 兼容代理接口、Webhook、同步记录，启用时 `LEGACY_COMPAT`，禁用时 `INACTIVE`）。
- **前端**：`OmsEffectivePanel` 重命名泛化为 `AdapterInterfaceInventoryPanel`，所有类型适配器页（支付/渠道/物流/SAP/CRM）复用同一上下文行 + 分类筛选 + 网格表格；`AdapterDirectoryPanel` 通过 `highlightedIds` 用背景色高亮生效/启用连接器（OMS 为当前绑定；其他类型为启用且未退役/禁用连接器；CRM 无启用连接器时不高亮并显示暂无启用连接器）；新增 `CE_TO_EXTERNAL`/`EXTERNAL_TO_CE` 方向与 `EXTERNAL_OWNED`/`CAPABILITY_ONLY` 状态，通用推送分类为非 OMS 显示「推送 / Push」，OMS 保持「OMS 推送」。
- **验证**：integration-runtime 93 tests 通过；`npm run verify` 全绿（i18n 4483 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 268 passed（新增全类型页面用例：支付/渠道/物流/SAP/CRM 清单行数、上下文、状态与卡片高亮）；真栈 H2 smoke 13 步 PASS（OMS + 支付页清单断言）；真栈逐页核对行数/高亮数：支付 4/2、渠道 7/1、物流 5/1、SAP 6/1、CRM 7/0，无 console error。决策 D-162。

## 36. 适配器接口清单关联开发者中心（2026-12-24）

- **后端**：新增 `GET /api/v1/integrations/adapter-interfaces/catalog`（`ic:adapter:view|dp:api:view`），返回 OMS/支付/渠道/物流/SAP/CRM 六类共 38 项规范化接口目录（含 `adapterType`）；补全开发者中心事件 schema：`oms.handoff.accepted`、`oms.shipped`、`store.updated`（DevPortalController + 前端静态回退事件目录）。
- **前端**：`AdapterInterfaceInventoryPanel` 每行在 `dp:api:view` 权限下提供「开发者中心」链接：推送事件打开 `/devportal/events?query=<event>`，其他接口打开 `/devportal/apis?query=<path/entry>`；`ApiCatalog` / `EventCatalog` 支持 `?query=` 深链搜索。`useApiCatalog` 拉取适配器接口目录并追加「集成适配器接口 / Integration Adapter APIs」分组（含接口名称/类型/模式/目标/协议鉴权/状态说明，详情来源标注「适配器接口目录（Integration Runtime）」）。
- **验证**：integration-runtime 94 tests 通过；admin-bff 105 tests 通过；`npm run verify` 全绿（i18n 4489 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 270 passed（新增 API/Event 深链与目录分组用例）；真栈 H2 smoke 13 步 PASS；真栈点击链路验证 OMS 实时可售 → 开发者中心 API 目录显示「集成适配器接口」与端点，订单接管确认 → 事件目录显示事件；无 console error。决策 D-163。

## 37. 平台术语统一为「适配器 / Adapter」（2026-12-24）

- 中文统一「适配器」，英文统一「Adapter/Adapters」：i18n 双语全部文案、前端 defaultValue/提示文案、后端用户可见消息（健康详情、生命周期/配置校验与错误、探测提示、合成描述）、admin-bff 只读提示、mock/e2e/smoke 断言，以及 `contracts/openapi/active/inventory.yaml` 摘要（重新生成 `runtimeContracts.ts`）。API 路径、权限键、数据库表/字段与事件字段名（`connectorId` 等）保持不变以确保契约兼容。
- 验证：integration-runtime 94 tests 通过；admin-bff 105 tests 通过；`npm run verify` 全绿（i18n 4489 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 270 passed；真栈 H2 smoke 13 步 PASS；真栈 zh 页面巡检（OMS/运行与治理/开发者中心）已无「连接器」文案。决策 D-164。

## 38. 补充功能点：发票服务经 OMS 透传 + 平台保留只读查询页面（2026-12-24）

- **OMS 对接 API 清单**（`IntegrationGovernanceService.buildEffectiveOmsInterfaces`，并自动进入 `adapter-interfaces/catalog` 与开发者中心「集成适配器接口」分组）新增两项：
  - `fapiao-passthrough`：分类「穿透」/ 方向 `CE_TO_OMS` / 平台入口 `POST /api/v1/fapiao` / 目标 `OMS fapiao passthrough endpoint` / 状态「未接线」（`NOT_WIRED`）；新增契约骨架 `contracts/integrations/fapiao-oms.yaml`（`CE_TO_OMS`、HTTP/JSON、幂等/超时/重试/失败假设，传输未接线）。
  - `fapiao-query`：分类「本地投影」/ 方向 `LOCAL` / 平台入口 `GET /admin/api/v1/fapiao` / 目标 `fapiaos (platform read-only query page)` / 状态「仅契约」（`CONTRACT_ONLY`）；平台保留只读发票查询页面（按订单号/发票号查询本地 fapiao 记录，不触发 OMS 调用），页面与聚合接口尚未接线，不伪造发票数据。
- **服务元数据**：`contracts/dependencies.yaml` 发票服务描述补充「经 OMS 透传，平台保留只读查询页面」；`contracts/openapi/legacy/fapiao.yaml` 描述同步。
- **前端/i18n**：新增 `integration.omsEffective.items.fapiao-passthrough` / `fapiao-query` 中英名称与说明；OMS 清单现有 11 项（主动请求 3 / 穿透 2 / 推送 4 / 本地投影 2）；mock 与 Playwright 断言同步（`fapiao-passthrough` 显示「未接线」、`fapiao-query` 显示「仅契约」）。
- **验证**：integration-runtime 94 tests 通过；`npm run verify` 全绿（i18n 4493 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 270 passed；真栈 H2 smoke 13 步 PASS；真栈 OMS 页 11 行清单含两项新接口，开发者中心 `?query=fapiao` 同时返回两项；`make harness-check` PASS（顺带修正过时的服务目录 `showArchive` 检查）。决策 D-165。

## 39. 发票查询菜单与只读页面落地（2026-12-25）

- **菜单入口**：Maison 侧边栏「交易管理」下新增「发票查询」（`/commerce?tab=fapiao`，权限 `oc:order:view`）；集团/SA 导航不变。
- **页面**：`FapiaoTab` 只读页（说明「发票申请/开具/红冲经 OMS 透传，平台仅保留只读查询」），支持按订单号或发票号查询本地发票记录（发票号/订单号跳转/类型/抬头/金额/状态/开票时间/外部流水号/PDF）；显式初始空态、必填校验、无结果、503 失败关闭与重置；不触发 OMS 调用、不修改发票状态、不伪造数据。
- **后端**：admin-bff `GET /admin/api/v1/fapiao?orderNo=|fapiaoNo=`（`oc:order:view`，3s 超时，只读）代理到 fapiao-service 新增只读 `GET /admin/api/v1/fapiao`（`FapiaoAdminQueryController`，仅查本地记录）；fapiao 服务不可用返回 503 `Fapiao service unavailable`（真栈已验证），无本地伪造回退。`service.fapiao.url` / `SERVICE_FAPIAO_URL` 接入 admin-bff 配置、compose、local H2 脚本；`contracts/dependencies.yaml` 与 `contracts/admin-api/oc.yaml` 同步。顺手修复 `UfapiaoApplication` 的 `@EntityScan`/`@EnableJpaRepositories` 使 fapiao-service 上下文测试可启动。
- **验证**：fapiao-service 5 tests、admin-bff 110 tests 通过；`npm run verify` 全绿（i18n 4528 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 274 passed（新增 fapiao-query 2 例）；真栈 H2 smoke 13 步 PASS（含交易管理 → 发票查询页面）；`make harness-check` PASS；真栈 503 fail-closed 实测；`./mvnw clean compile -Dmaven.test.skip=true` PASS。决策 D-166。

## 40. 全局横排输入框/按钮高度统一 + 报价文案去除「可信」（2026-12-25）

- **横排控件高度统一**：盘点并修复全站筛选/表单横排中 40px 输入框/选择器与 36px `Button size="sm"` 混排问题：发票查询查询/重置、售后筛选/新增/发送评论、支付筛选、待确认申请刷新、退换货新建/查单、活动筛选新增、对账导出、审计/审批/权限工具栏、服务目录清空/刷新、适配器目录批量/新建、集成页作用域条刷新；`HintPopover` 增加 `size` 并在 40px 工具栏使用 `md`（40px）。动态遍历 40 个 Maison/Group 路由的横排控件 DOM 审计零高度不一致；发票查询页 e2e 断言输入框/按钮均为 40px。
- **报价文案去「可信」**：销售工作区分区标题改为「报价和下单」（英文 Quote & Order），生成按钮改为「生成报价」，步骤/提示/空态/追踪事件本地化/导航描述等全部去除「可信」（英文去除 trusted）；同步更新 smoke 与 trace Playwright 断言。
- **验证**：`npm run verify` 全绿（i18n 4528 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 274 passed；真栈 H2 smoke 13 步 PASS；`make harness-check` PASS；真栈页面核对显示「报价和下单 / 生成报价」且无「可信」，发票查询页控件高度 [40,40,40,40]。决策 D-167、D-168。

## 41. 已支付订单状态闭环 + 订单确认文案/渠道只读设计（2026-12-25）

- **已支付生命周期**：payment runtime 在支付成功后（事务提交后回调）调用 commerce runtime `POST /api/v1/orders/{orderNo}/payment-succeeded`，commerce runtime 将 `DRAFT/CONFIRMED/PENDING_PAYMENT/WAITING_CALLBACK` 推进为 `PAID`（`draftOrder=false`、写 `order.paid.v1` Outbox 与追踪；幂等；外部市场订单拒绝 403）；admin-bff 对历史遗留 `DRAFT+已支付` 数据按真实支付结果归一展示为 `PAID`，订单列表/详情透出 `paymentStatus`、`readOnly`、`channelGroup`。依赖/网格/策略补充 payment-runtime → commerce-runtime 新内部端点。
- **确认文案与动作**：「确认草稿 / Confirm draft」统一改为「确认订单 / Confirm Order」（按钮、确认弹窗、批量确认、OpenAPI/API 目录摘要）；仅未支付、风控通过且 DTC 渠道的草稿订单可确认；已支付（含遗留 DRAFT+PAID）订单不展示确认/取消按钮、不可批量选择。
- **渠道设计（参考目标架构图）**：DTC touchpoints（web/mini_program/crc/retail/popup/family）由 Commerce Engine 自有；Marketplace（tmall/taobao/marketplace/marketplace2/jd/douyin/pdd 及 TMALL/MARKETPLACE sourceSystem）为外部体系，订单仅同步只读展示。commerce runtime 对 marketplace 订单拒绝 confirm/cancel/payment-succeeded（403）；前端新增 `oc.orderChannels`（官网/微信小程序/天猫（外部同步）等）、「外部同步 · 只读」徽标、详情只读提示，且只保留「详情」动作（无复选框/确认/取消/风控/Saga）。e2e mock 订单补齐官网、微信小程序、已支付、遗留 DRAFT+已支付与天猫同步只读样本。
- **验证**：commerce-runtime 65 tests 通过；payment-service 65 tests 通过（排除需 Docker 的 PaymentIntegrationTest）；admin-bff 110 tests 通过；`npm run verify` 全绿（i18n 4546 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 276 passed；真栈 H2 smoke 13 步 PASS；真栈支付成功后订单显示已支付且无确认订单按钮（日志确认 `POST /api/v1/orders/{orderNo}/payment-succeeded` 200）；`make harness-check` PASS；`./mvnw clean compile -Dmaven.test.skip=true` PASS。决策 D-169。

## 42. 销售工作区「下一步」提示移入各步骤卡片（2026-12-25）

- 移除「当前交易进度」标题行右侧独立的「下一步：…」胶囊提示，仅保留标题/说明与「新建订单」按钮；五个步骤卡片（购物篮/部分结账/报价/订单/支付意图）各自内置带箭头的指引文案，当前待执行步骤以「下一步：…」+ 金色箭头强调，其余步骤弱化展示；支付完成后的连续性/待支付/完成提示仍归入支付步骤卡片。
- 验证：`npm run verify` 全绿（i18n 4546 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 276 passed；真栈 H2 smoke 13 步 PASS；真栈 zh 页面核对步骤卡片内指引文案完整、头部无独立提示。决策 D-170。

## 43. 销售进度步骤提示优化：单行换行与订单步骤状态一致（2026-12-25）

- 去掉步骤提示中的「下一步:」前缀并精简购物篮/部分结账提示（`填写客户、门店与商品` / `选择购物篮行并部分结账`），1440px 下五个步骤提示均单行、卡片等高（72px）；提示行使用 `min-w-0 break-words` + 首行对齐箭头，窄屏可自然换行。
- 提示状态化：已完成步骤不再残留过期操作提示（支付步骤保留支付后连续性/待支付/完成提示）；订单步骤仅在真实 `order` 存在时显示订单号，移除未加载 `order` 时回退显示 `savedOrderNo` 的逻辑，修复“待开始 + 旧订单号 + 基于报价创建订单”矛盾。
- 验证：`npm run verify` 全绿（i18n 4546 / hygiene / contracts / tsc / vitest 33 / build）；全量 Playwright 276 passed；真栈 H2 smoke 13 步 PASS；真栈 zh 1440 截图/尺寸核对通过。决策 D-171。

## 44. 平台核心能力补全改造（权限纵深 / 外部 Transport / 同步 / DTC / PSP / 通知 / 身份）（2026-12-25）

- 完整方案与验收基线：`docs/development/PLATFORM_CORE_TRANSFORMATION_PLAN_v1.0.md`；逐项执行状态与验证证据：`docs/development/PLATFORM_CORE_TRANSFORMATION_EXECUTION_v1.0.md`；决策 D-172~D-175。
- **权限与零信任**：权限目录单一事实源（`contracts/permissions/catalog.yaml` + harness `check_permission_catalog.py`）、20 项高风险权限 MFA/step-up、权限有效视图、MyAccess SCIM/签名 Webhook/离职即时吊销、内部服务 HMAC 签名与 scope、PII 自由文本脱敏。
- **微服务与系统能力**：统一 `SpokeHttpTransport`（超时/幂等重试/熔断/凭证引用/审计/遥测）与 `SpokeOperationsController`（OMS 全链路、CRM 身份、Carrier）；OCP/BTQ 与 Marketplace 只读同步（checkpoint/幂等/失效/只读 403）；DTC 统一入口（渠道/作用域/幂等/服务端价格）；PSP live transport（支付未知→查询、退款、对账）；Notification provider transport（模板/consent/重试/SENT 确认）；Social Login OIDC PKCE/state/userinfo。
- **治理/UI/验证**：`check_transformation_governance.py` 纳入 harness；Spoke Prometheus 告警；Admin BFF 改造验收聚合端点 + Admin Console `/dc/readiness` 改造验收页 + 权限页有效权限面板；`mock-external-services.mjs`、`verify-transformation.mjs`、`run-transformation-verify.sh`；H2 真栈 transformation verify **13/13 PASS**；`npm run verify` PASS；全量 Playwright **282 passed**；默认栈 UI smoke **13 steps PASS**；`make harness-check` PASS；`./mvnw clean compile -Dmaven.test.skip=true` PASS。
- **默认开关**：新增高风险开关 Helm/运行时全部默认 false（live/sync/transport-wired/social/myaccess revocation/internal signing）；验证脚本仅本地临时开启，生产需注入真实端点/凭证引用。真实外部 sandbox/集群 DR 演练仍需在对应环境窗口执行，本批未伪造集群演练结果。
