# 平台功能定位对齐与优化方向分析 v1.0

- **日期**：2026-12-19
- **判断依据**：`main:docs/development/README.md`、`VERSION-S.md`、`EXECUTION.md`、`UX.md`、`version-s/{CORE,PLATFORM,GOVERNANCE,FRONTEND}.md`、`p0-tasks.json`（main `819859ff`）
- **对照基线**：当前工作区（含已完成的架构补缺口改动）
- **结论摘要**：CE 的定位是「Richemont 中国区多 Maison 无头电商中台」——Group 管技术与资源边界、Maison 管授权内商业规则、渠道/门店/集成/交易/连续性分层建模，交易事实可追溯、未知不假成功、外部主数据只读、OMS/SAP 保留所有权。当前安全/回调/发布骨架已明显补齐，但**离“前端可操作、后端权威决策”的 Version S 目标仍有几类核心业务能力缺口**，优先级最高的是政策决策引擎、交易主链路（购物篮→报价→订单）、真实工作空间/能力授权与前端去 Demo 化，其次是 OMS/PSP 编排闭环、连续性、端到端追踪与工程门禁。

---

## 1. 当前实现与平台定位的主要偏差

| 定位要求（README/VERSION-S/EXECUTION） | 当前证据 | 偏差 |
|---|---|---|
| 两个授权工作空间（Group / Maison），Group 无默认商业数据权限 | `ConsoleContext` 把 `workspaceId` 存 localStorage；`WorkspacePage.tsx` 使用 `demoWorkspaces/demoBrands/demoCapabilities`；菜单 `AppMenu.tsx` 是按角色而不是 workspace 类型裁剪 | 无服务端工作空间/会话权威，前端本地切换 ≠ 授权；Group 与 Maison 信息架构未真正落地 |
| Maison 商业政策由后端决策并可解释 | 已新增 `PolicyReleaseService`（草稿/审批/发布/签名/验证），但 `PolicySimulatorPage.tsx` 仍在本地 `simulatePolicy()` 计算折扣；没有按品牌/渠道/客户类型/金额区间的决策 API；`ConfigEntry` 是通用 key/value | 缺少 Policy Decision Point（决策点）+ 多维作用域/继承/锁定/覆盖/关闭模型；发布结果未接入交易链路 |
| 购物篮部分结账、可信报价、唯一订单写入 | `CartService.splitCheckout` 有基础实现，但 checkout 的优惠/运费仍是 TODO；`CommerceOrderAcceptanceService` 直接按客户端传价建单，没有报价快照/过期校验/金额篡改拒绝；旧 `order-service` 与 runtime 双写路径并存 | 缺少“篮→拆分结账行→可信报价→订单→Outbox”单一权威链路及并发/幂等/失败回滚闭环（P0-11/12、VS-06/07/08） |
| PSP 独占、支付意图固定报价/金额/币种/商户、UNKNOWN 先查原支付 | 已补回调验签、防重放、收据、商户/金额绑定、内部 token；但 `PaymentService` 仍可由 HTTP 直接创建支付，未强制引用报价/订单意图；无支付尝试账本与 UNKNOWN 查询收敛闭环；`Payment ↔ Integration` 结算事件未贯通 | 支付仍是“接口安全”而非完整“交易意图一致 + 状态收敛”业务闭环（P0-21/22、S-AC09） |
| Integration 区分已批准 Connector / 环境连接 / 业务操作绑定；OMS A/B 模拟在外部边界 | `IntegrationRuntimeApplication` 聚合 4 个 OMS 适配器；Baison 回调已安全化；但无品牌绑定、环境连接、业务操作绑定模型；无 OMS A/B 查询与标准语义映射 API；`IntegrationLandscapePage.tsx` 使用 `demoIntegrations` | 缺少连接器治理模型、授权切换、标准结果/故障分类与投影（P0-08/24、VS-13/14/15、S-AC10） |
| 连续性：区分成功/明确拒绝/不可用/未知/配置错误，可保留进度、无虚假承诺 | 当前下单接口遇异常直接报错，无待确认申请、无恢复/重查、无连续性决策输入；`TracePage.tsx` 使用 `demoEvents/demoOutcome` | 连续性只有安全/Outbox 基础，缺业务事实与状态机（VS-17/18/19、S-AC11/12，M 阶段能力除外） |
| 交易可追溯：报价、规则、发布、连接、决策、结果按原引用回查 | 有 TraceId/Outbox 事件和局部 `AuditAspect`，但没有贯穿前端→网关→服务→事件→外部模拟器的统一交易追踪 API/存储；前端 Trace 页为 Demo | 缺少业务交易追踪模型与端到端证据链（P0-30 S 切片、VS-19） |
| Admin Console 真实 API、双语、四视口、WCAG AA、状态齐全 | `WorkspacePage`、`PolicySimulatorPage`、`IntegrationLandscapePage`、`TracePage` 为硬编码 Demo；en/zh 文案行数不一致（1235 vs 1503）；设计 token 仍是 Ant 蓝 `#1677ff` 而非规范海军蓝；`api.ts` 对 403 直接清登录态跳转 | 与 UX 规范存在明显差距：IA/视觉 token/Demo 数据/状态覆盖/i18n 完整性/无障碍与真实 API 联调均需系统整改 |
| 合成数据可重复初始化，明确标识非生产模拟 | `DataSeeder` 在 admin-bff 内种子演示数据；没有按两个 Maison/三渠道/门店/客户/价格来源/销售主体/商户/OMS A/B 的权威初始化接口或脚本 | 需建立独立的、幂等的合成数据初始化/清理机制，不依赖 admin-bff 演示数据（VS-05） |
| 工程门禁/真实设施/安全扫描 | 未安装 Trivy/gitleaks 时 harness 跳过；部分历史测试曾依赖 H2 且已出现陈旧断言；旧服务与 runtime 双轨、Compose 仍有 `ddl-auto=update`；Helm 未实际渲染；大量 legacy 服务未套用租户过滤 | 规则要求真实 MySQL/RabbitMQ、有效 CI 门禁、干净环境构建与安全证据；当前仍有“本地通过≠完整门禁通过”的风险 |

---

## 2. 具体优化方向

### 2.1 交易主链路：先做“可信报价+唯一订单”，再扩支付

**目标**：注册客户/协助销售可从购物篮选行 → 拆分结账行 → 可信报价 → 下单 → 原单回读 → 幂等重试；金额/价格来源/过期/并发均受控。

具体优化：
1. **购物篮与拆分**（P0-11 / VS-06）
   - 给 `CartService.splitCheckout` 增加：租户/客户/门店归属校验、幂等键、按行数量锁/乐观版本、主篮与结账行双向引用、并发不重复消耗数量、失败原子回滚、Guest 边界测试。
   - `checkout()` 的价格/优惠/运费不要用客户端传值或 TODO；应接报价提供方，保留价格来源和有效期。
2. **可信报价与订单**（P0-12 / VS-07 / P0-07）
   - 新增 `QuoteService` + 契约：绑定商品/数量/币种/客户/渠道/门店/销售主体/市场、价格来源、税额/运费/优惠明细、有效期、报价快照哈希。
   - 下单只接受 `quoteId + commandKey`，服务端校验未过期、金额/币种/明细与快照一致、价格来源可信；拒绝篡改金额/过期报价；同一 commandKey 100 并发只产生一个订单，不同 tenant 同 key 独立；失败/未知不返回假成功。
   - 将 `CommerceOrderAcceptanceService` 从“直接使用客户端价格”升级为“报价消费 + 唯一写入 + Outbox”；旧 `order-service`/Admin BFF 旧写入口收敛，禁止绕过新链路。
3. **支付意图与状态收敛**（P0-21/22 / VS-16）
   - 支付创建必须引用 quote/order 意图（orderNo + amount + currency + merchantId + `paymentIntentId`），禁止任意金额/商户的直接创建路径（或仅保留受控内部通道）。
   - 补支付尝试账本（attempt）、原商户/密钥路由、PSP 查询/对账/UNKNOWN 状态机：未知结果先按原引用查，禁止要求重付或直接判失败；重复/乱序/迟到回调只收敛一次。
   - 将支付成功/退款/结算事件与订单状态、`Integration Runtime` 结算事件贯通；把 S-AC09 成功/拒绝/未知/重复/非法回调纳入真实交易链路测试。

**验收对应**：S-AC07、S-AC08、S-AC09；P0-07、P0-11、P0-12、P0-21、P0-22。

### 2.2 政策治理与决策引擎：发布能力已有，缺“可解释决策”

**目标**：Group 只定技术/资源硬约束，Maison 在授权范围内配置商业政策；草稿/正式隔离、独立审批、不可变发布、运行时固定版本；交易按品牌/渠道/客户类型/金额区间得到确定性、可解释的决策。

具体优化：
1. **配置域模型**（P0-14 / VS-09/VS-22）
   - 把通用 `ConfigEntry(scope: string)` 升级为显式维度模型：`tenant / maison / market / channel(type+instance) / boutique / customerType / sellingEntity`；支持定义、继承、锁定、授权范围覆盖、关闭、来源与限制原因。
   - 实现 Group 硬约束（安全、资源、允许的 connector/扩展、强制规则与委派范围）与 Maison 可覆盖范围的校验；禁止越权覆盖、客户端强行选择受限操作、外部主数据写入（PIM/SAP 等只读镜像）。
   - `ConfigurationService`/`ConfigurationController` 当前的 `findAll()/save()` 必须收口为受作用域授权的读写入口，废弃可绕过治理的通用写接口。
2. **政策决策点（PDP）+ 模拟/比较**（P0-18/VS-11/VS-12）
   - 新增只读决策 API（例如 `POST /api/v1/policy-decisions/evaluate`），输入：品牌/渠道实例/客户类型/金额/币种/门店/销售主体/时间等；输出：资格、限额、商户约束、命中规则、来源、政策版本、原因、拒绝分支；同一输入确定性结果。
   - 支持草稿/正式/已发布版本对比与无副作用模拟：不得建单、锁库、扣款或生成审批事实；前端 `PolicySimulatorPage` 的本地 `simulatePolicy()` 替换为真实决策 API。
   - 将激活的 policy snapshot 分发/拉取到 Commerce/Payment/Integration 运行时，交易记录 policy/release 版本并在回滚时保持旧交易事实不变；管理面离线按有效快照与撤销/过期规则执行（P0-16/17）。
3. **审批与发布联动**（P0-15/16）
   - 审批动作绑定精确内容摘要与基线版本；内容/基线变化强制重审；gRPC/HTTP/UI 全部走同一权威入口；补充冲突并发、自批拒绝、过期重审与审计证据。
   - 把当前 `PolicyReleaseService` 的 `actor` 改为从已验证身份上下文获取（不再信任请求体 actor），并与前端审批链/工作空间权限打通。

**验收对应**：S-AC02、S-AC03、S-AC04、S-AC05、S-AC06；P0-14～18。

### 2.3 身份、工作空间与隔离：从“请求级租户头”升级为“授权工作空间”

**目标**：Group/Maison 两个工作空间由服务端权威授权；Group 默认不能读取 Maison 商业详情；查询/写入/缓存/异步/导出全链路按授权范围隔离；前端切换工作空间无残留与迟到响应污染。

具体优化：
1. **服务端工作空间与会话 API**（P0-04/05/06、VS-03/VS-20）
   - 建立 `Workspace`、`Membership`、`CapabilityGrant`、`ScopeAssignment` 模型；登录/刷新/切换工作空间由后端返回允许的 workspace、角色、能力、数据范围（含 Group 技术视图与 Maison 业务视图边界）。
   - 当前 `ConsoleContext` 仅 localStorage 保存 `workspaceId`，且 `WorkspacePage` 硬编码；改为调用真实接口并处理无权限/受限/过期/失效工作空间。
   - 前端 workspace 切换要取消/隔离旧请求、清理 Query/缓存/选择与未保存编辑；迟到响应校验 workspace 代际；401 与 403 语义区分（权限不足不得一律清登录态）。
2. **数据范围强制下沉**（B 系列缺口延续）
   - 将 `TransactionScope` 强制落到所有 legacy/runtime 读写、分页、聚合、导出、缓存 key、ES 索引/别名、文件路径、异步消费者、定时任务、Saga；不要只停在过滤器与 ownership 旁表。
   - 当前 `OrderController`/`PaymentController` 等旧服务仍有按 id/列表跨租户直访风险，`admin-bff` 数据范围依赖 token/header；需统一 `ScopeResolver`/repository 层约束与跨租户负例测试（同号数据、缓存、迟到响应、导出、后台任务）。
   - 后端负责 PII 脱敏与字段级权限，前端 `MaskedField` 只作展示；Group 管理视图不返回商业明细。
3. **授权能力显式化**（VS-21）
   - Group 分配能力 → Maison 启用 → 渠道/门店生效；菜单/按钮/路由由服务端 `allowedActions` 驱动，禁止仅靠前端隐藏。
   - 补权限矩阵、受限直达路由和服务端 API 拒绝的自动化测试。

**验收对应**：S-AC01、S-AC02；P0-04/05/06；F-03 能力矩阵。

### 2.4 Integration / OMS / 连续性

**目标**：区分已批准 Connector、环境连接、业务操作绑定；两个 OMS 可在授权下切换，统一标准语义，明确来源/版本/模拟标记；外部失败不产生假成功，交易可恢复。

具体优化：
1. **连接器治理模型与 API**（P0-08/24、VS-13/14/15）
   - 新增 `ConnectorDefinition`、`ConnectorInstance`（环境/凭据/端点）、`MaisonConnectorBinding`（品牌授权）、`OperationBinding`；统一适配器只通过 `Integration Runtime` 访问其他外部系统，Payment 独占 PSP。
   - 强化 `adapter-framework` 输出类型化结果：成功/明确拒绝/超时/不可用/鉴权失败/未配置/未知，带来源、版本、有效期、模拟标志；禁止把异常吞掉返回成功。
   - 将 `IntegrationLandscapePage` 的 `demoIntegrations` 换成真实连接查询/详情/故障定位 API；按品牌切换时来源同步刷新。
   - 实现 OMS A/B 标准查询、库存可售投影（不含虚假承诺）、按 SKU 隔离货权/节点；生产禁止装载非生产模拟器（通过配置/环境校验）。
2. **业务连续性状态机**（VS-17/18/19，S 切片）
   - 定义 `FailureFact`/`ContinuityDecision`：区分明确缺货、技术超时、UNKNOWN、鉴权错误、配置错误；按策略返回允许动作（严格确认/保存篮/无库存承诺的待确认申请）。
   - 待确认申请必须持久化、保留输入与幂等键、刷新可找回、只有真实持久化成功才显示已接收；未知不得显示失败或重复扣款；恢复后按原引用查询/继续。
   - 前端 `TracePage` 与交易页接真实状态/允许动作/原引用；`TracePage` 当前 `demoEvents/demoOutcome` 必须替换。
3. **财务/退款 M 阶段边界**：P0-23（退款额度、非实时支付）、26（共享风险额度）、27（自动恢复/核销）、29（完整异常运营）明确不在本项目前段交付，避免提前建设或宣称完成；只需保留 S 切片的安全入口与门禁。

**验收对应**：S-AC10、S-AC11；P0-08/19/20/24/25/28/30 S 切片。

### 2.5 Admin Console / UX：从“功能演示页”转为“受控操作台”

按 `UX.md` 逐条整改：
1. **信息架构与导航**
   - 按 Group 导航（Overview、Maisons、Platform Capabilities、Integration Hub、Platform Operations、Administration）与 Maison 导航（Overview、Commerce、Channels & Boutiques、Business Policies、Integration、Operations、Governance）重排；当前 `AppMenu.tsx` 是单一长菜单（OMS/Pay/Logi/SAP/System Center/AV/DevPortal），与定位不符。
   - 只公开 S 阶段已接通且当前 workspace 有权限的入口；技术工具按权限展开；SA 使用最小 Sales Workspace；Group 默认不显示商业详情。
   - 补齐顶部 56–64px 的 workspace/环境/市场/语言/身份切换；侧栏 224–240px（当前 256px）；窄屏行为与抽屉 440–560px。
2. **视觉 token 与组件规范**
   - `tokens/colors.ts` 当前品牌蓝 `#1677ff` 等与 UX 规范不符；替换为规范色板（`#142536/#234560/#19364D`、背景 `#F5F6F8`、文字 `#182330/#566574`、状态色 `#167653/#98600A/#B93838/#285FA5`），状态必须带文字不仅靠颜色；字体栈补 PingFang SC/Microsoft YaHei；金额右对齐、等宽 ID、圆角/阴影/动效/减少动态效果。
3. **去除 Demo/硬编码，接真实 API**
   - 重点替换：`WorkspacePage.tsx`（demoWorkspaces/demoBrands/demoCapabilities）、`PolicySimulatorPage.tsx`（本地 `simulatePolicy`）、`IntegrationLandscapePage.tsx`（demoIntegrations）、`TracePage.tsx`（demoEvents/demoOutcome）；当前这些页面无 loading/empty/restricted/degraded/stale/conflict/pending/failed/recovery 真实状态。
   - `services/api.ts` 中 care/store 直连 `localhost:8091/18088` 绕过 BFF/网关，需统一经网关/BFF 与环境配置；登录页本地 dev fallback 禁止在生产构建存在（`Login.tsx` `createToken`/`inferRoles`）。
   - 模拟数据与外部服务必须页面明确标识；列表筛选置顶、重要操作确认、一个配置只有一个主要编辑入口、其他页面展示实际值/来源/版本并跳转。
4. **i18n、可访问性与视口验收**
   - 对齐 `zh.json`/`en.json` 词条（当前数量差 268 行），切换语言保留输入/筛选/抽屉状态；金额/币种/日期/时区格式化明确。
   - 按 WCAG 2.2 AA 做键盘主路径、抽屉 Escape/焦点返回、表单错误关联、禁用原因、对比度审计。
   - 补齐 Playwright 真实后端回归：1440/1366/1280/1024、中英文、主要异常态与截图证据；当前 E2E 主要是组件级，必须区分“仅组件/样本”和“真实 CE 实联”。

### 2.6 可观测性与追溯：从“日志/Trace 页 Demo”到“交易事实时间线”

具体优化：
- 统一 correlation/trace 传播：前端请求 → 网关/BFF → 领域服务 → Outbox/Inbox → 适配器/PSP 模拟边界；事件携带 tenant/source/release/policy/connector/quote 引用。
- 新增交易追踪查询 API：按 `orderNo/quoteId/paymentNo/commandKey` 返回报价快照、政策版本与命中原因、连接器调用与外部结果、支付尝试、订单状态、允许动作、异常事实；后端脱敏、按权限/租户隔离。
- 补业务指标与告警：队列深度/最老任务年龄、Outbox 失败、Inbox 重复/陈旧/隔离、回调验签失败、租户配额、策略快照过期/撤销、连接器延迟/错误分类；接入 Prometheus/Grafana/Loki 与 SIEM 审计事件。
- 当前 `TracePage` 用 `demoEvents` 替换为真实时间线；交易日志默认展示业务原因，技术详情按权限展开（FE-06/VS-19/P0-30 S 切片）。

### 2.7 工程门禁、迁移与部署：把“本地通过”变成“可复验门禁”

1. **CI 质量门禁（P0-02）**
   - 把编译、真实 MySQL/RabbitMQ 集成测试、OpenAPI/Spectral、64 个事件 Schema 校验、前端 type/build/vitest/Playwright、密钥/依赖扫描（Trivy/gitleaks 不可用时显式阻塞或登记风险，不能默默跳过）设为必需；修掉仓库中陈旧测试断言（本轮已修复若干），避免 H2 代替 MySQL 被当作验收。
   - 保留 `make harness-check` 作为最低工程检查，但不能以它代替完整门禁。
2. **迁移与单写入口（P0-01/13）**
   - 建立统一迁移台账（旧服务 V1/V2/V3 与 runtime owner 迁移的重复/校验差异），真实 MySQL 验证空库、升级、重复启动、未知历史拒绝；移除 Compose 中生产语义的 `ddl-auto=update`/`FLYWAY_ENABLED=false` 绕过。
   - 收敛旧 `order-service`/Admin BFF 交易双写入口，只留 Commerce Runtime 权威写路径；旧入口保留需通过契约/兼容层统一鉴权与幂等。
3. **部署与权限（P0-31/VS-24）**
   - 四应用五角色运行/镜像/Helm 与 Compose 一致性；Helm 实际 `helm template`/k8s 验证；ServiceAccount 与 Istio AuthorizationPolicy principal 对齐；数据库最小权限账号；开发/测试/预发/生产隔离与 secrets（Vault/K8s Secret，禁止明文默认值）。
   - 补 HPA/KEDA 自定义指标、预扩容/容量测试、RPO/RTO 演练；当前网络策略/Ingress/ServiceAccount 只是配置模板，未在集群验证。
4. **合成数据与验收脚本（VS-05/VS-24）**
   - 建立幂等、可重置的合成数据初始化 API/脚本：两 Maison、三渠道、每品牌门店、注册/VIC 客户、商品/价格来源、销售主体、商户、货权、OMS A/B、测试 PSP；非生产外部模拟必须显式标记，无法在生产装载。
   - 把 S-AC01～12 固化为可重复自动化脚本并保留每轮 SHA/环境/证据，满足同一最终 SHA 连续三轮退出条件。

---

## 3. 建议优先级与执行顺序

### P0 近期（对应 Version S 12/30 前端与 1/4 验收的关键路径）

1. **VS-03/VS-20 工作空间与授权闭环**：服务端 workspace/capability API + 前端真实切换/迟到响应/缓存隔离 + 恢复 Group/Maison 导航和规范视觉 token。
2. **VS-05～08 交易主链路**：篮拆分并发/归属修复 → 可信报价 → 唯一订单/Outbox/幂等 → 交易销售页真实联调；补齐 S-AC07/08。
3. **VS-09～12 政策治理与决策**：配置多维模型 + 强制 Group 约束 + PDP/模拟/比较 + 审批发布接入真实身份 + 前端去本地模拟；补齐 S-AC02～06。
4. **页面去 Demo 化**：`WorkspacePage`/`PolicySimulatorPage`/`IntegrationLandscapePage`/`TracePage` 接真实 API 与完整状态；补齐中英文、四视口、A11y 与 Playwright 实联证据。

### P0 中期（Integration / Payment / 连续性 / 追踪）

5. **VS-13～16**：连接器实例/品牌绑定、双 OMS 标准语义与模拟边界、受控 PSP 意图与支付状态收敛、Integration 页面接真实连接状态；补齐 S-AC09/10。
6. **VS-17～19**：FailureFact/ContinuityDecision/待确认申请持久化与恢复、交易追踪 API 与 Timeline 真实数据；补齐 S-AC11/12。
7. **P0-02/13/31/32**：CI 有效门禁、单写入口收敛、五角色部署/最小权限/真实 Helm 验证、三轮 S-AC 退出证据。

### 明确延后（不要现在投入或宣称完成）

- P0-23 退款额度/非实时支付、P0-26 共享风险额度/限额新增接单、P0-27 自动恢复/核销、P0-29 完整异常运营；
- Developer Portal 非核心扩展、非核心列表翻新、批量操作/复制配置、高级政策编辑/复杂模拟、额外 Adapter/外部系统扩展；
- OMS 分配/路由/实物履约、SAP ERP/FICO 记录、真实客户数据与生产环境发布。

---

## 4. 关键验证指标（优化是否真正到位）

- **业务主路径**：浏览器完成选客户/商品 → 改数量 → 部分结账 → 报价 → 下单 → 刷新/重试/回读；失败不产生假成功，S-AC07/08 可自动复跑。
- **治理闭环**：草稿不影响线上；自批经 UI 和直接 API 均拒绝；准备后激活，旧交易保留旧版本，回滚生成新发布；S-AC04/05/06 可自动复跑。
- **外部故障**：OMS A/B 切换、拒绝/超时/未知/鉴权错误分支可区分，保留输入与允许动作，恢复后可查；S-AC10/11/12 可自动复跑。
- **隔离与安全**：两 Maison 同号数据、跨范围直访、缓存、异步、导出、迟到响应无串读；伪造 Header/签名/过期 token 全部拒绝；前端不承担权限/脱敏。
- **工程证据**：干净环境编译 + 真实 MySQL/RabbitMQ 集成 + 前端真实构建/E2E/视口/双语/A11y + 安全扫描 + `helm template`/部署健康 + 三轮同 SHA 退出记录。
