/**
 * Static reference snapshot for the Developer Portal.
 *
 * This file is a bundled fallback only. Backend OpenAPI discovery is the
 * preferred source when available. Event schemas and gRPC definitions below
 * mirror the backend's built-in reference definitions and are NOT a live
 * registry snapshot. Base URLs are intentionally blank: all Playground traffic
 * must go through the BFF proxy (/admin/api/v1/proxy).
 */
export const STATIC_REFERENCE_SNAPSHOT = {
  updatedAt: '2026-12-20',
  source: 'bundled-apiData',
} as const

export interface ApiSchemaField {
  name: string
  type: string
  required?: boolean
  description?: string
  example?: string
}

export interface ApiParam {
  name: string
  in: 'query' | 'path' | 'header' | 'body'
  required?: boolean
  type: string
  description?: string
  enum?: string[]
  default?: any
}

export interface ApiResponse {
  code: string
  description: string
  example?: string
  fields?: ApiSchemaField[]
}

export interface ApiEndpoint {
  method: 'GET' | 'POST' | 'PUT' | 'DELETE' | 'PATCH'
  path: string
  summary: string
  description?: string
  parameters?: ApiParam[]
  requestBody?: {
    contentType: string
    example: string
    required?: boolean
    fields?: ApiSchemaField[]
  }
  responses: ApiResponse[]
  sagaType?: string // 关联的 Saga 定义类型（如 place-order, payment 等）
  serviceId?: string // 所属服务标识（用于 Playground 代理调用）
  source?: 'dynamic' | 'static'
}

export interface ApiGroup {
  id: string
  name: string
  description: string
  version: string
  status: 'stable' | 'beta' | 'draft' | 'unknown'
  serviceUrl: string
  swaggerUrl?: string
  endpoints: ApiEndpoint[]
  serviceId?: string // 所属服务标识（用于 Playground 代理调用）
  source?: 'dynamic' | 'static'
}

export interface ProtoField {
  name: string
  type: string
  number: number
  required?: boolean
  description?: string
}

export interface ProtoMessage {
  name: string
  fields: ProtoField[]
}

export interface ProtoService {
  name: string
  package: string
  methods: Array<{ name: string; request: string; response: string; description?: string }>
  messages: ProtoMessage[]
  source?: string
}

export interface EventSchemaField {
  name: string
  type?: string
  required?: boolean
  description?: string
  example?: string
}

export interface EventSchema {
  name: string
  ceType: string
  status: string
  description: string
  example: string
  fields?: EventSchemaField[]
  version?: string
  changelog?: string
  source?: string
}

// ───────────────────────────────────────────────
// Core Commerce APIs
// ───────────────────────────────────────────────

export const apiGroups: ApiGroup[] = [
  {
    id: 'order',
    name: 'Order Service',
    description: '订单域北向契约（含 draft/审批/风控/退货/补发）',
    version: 'v1',
    status: 'stable',
    serviceUrl: '',
    endpoints: [
      {
        method: 'POST', path: '/api/v1/orders', summary: '创建订单（含 draft 标记）',
        description: '【幂等创建】通过 Idempotency-Key 实现精确一次创建。流程：1) 幂等性检查（idempotencyRepository 查重，相同 Key 不同参数返回 409）→ 2) 生成 16 位订单号（UUID 截断大写）→ 3) 初始化 DRAFT 状态并标记 draftOrder=true → 4) 持久化订单及行项（OrderItem 含 lineId/skuId/priceSnapshot）→ 5) 记录幂等凭证 → 6) 同步 ES 索引 → 7) 发布 order.created 领域事件（Outbox 模式）。下游：库存服务监听预留、风控服务异步评估。异常：DB 唯一约束冲突时自动回滚，ES 同步失败不影响主事务（异步补偿）。',
        sagaType: 'place-order',
        parameters: [
          { name: 'Idempotency-Key', in: 'header', required: true, type: 'string', description: 'UUID 幂等键，相同 Key 30min 内重放返回同一订单' },
          { name: 'X-Channel', in: 'header', required: true, type: 'string', description: '渠道', enum: ['WEB','WECHAT','PHONE','RETAIL','TMALL','CCP','CRC'] },
        ],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ customerId: 1001, amount: 2999, currency: 'CNY', channel: 'WEB', items: [{ sku: 'SKU001', productName: 'Product A', quantity: 1, unitPrice: 2999, totalPrice: 2999, currency: 'CNY' }] }, null, 2),
        },
        responses: [
          { code: '201', description: '创建成功', example: '{ "data": { "id": 1, "orderNo": "A1B2C3D4E5F67890", "status": "DRAFT" }, "traceId": "trace-xxx" }' },
          { code: '409', description: '幂等重放参数不一致或并发冲突' },
          { code: '422', description: '参数校验失败（如金额/行项不匹配）' },
        ],
      },
      {
        method: 'GET', path: '/api/v1/orders/{id}', summary: '查询订单详情',
        description: '【只读查询】通过主键 ID 查询订单聚合根，自动加载关联的 OrderItem 列表。实现：JPA findById，未找到抛出 DcException(ORDER_NOT_FOUND)。无缓存层，直接查库。下游：无。异常：404 订单不存在。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单主键 ID' }],
        responses: [
          { code: '200', description: '订单完整数据（含 items/history）' },
          { code: '404', description: '订单不存在' },
        ],
      },
      {
        method: 'GET', path: '/api/v1/orders', summary: '订单列表分页查询',
        description: '【只读查询】支持按状态过滤的分页查询。实现：JPA Pageable 按 id 倒序，status 参数非空时走 findByStatus 索引查询。默认 page=0, size=10。下游：无。异常：无业务异常。',
        parameters: [
          { name: 'page', in: 'query', type: 'integer', default: 0, description: '页码' },
          { name: 'size', in: 'query', type: 'integer', default: 10, description: '每页大小' },
          { name: 'status', in: 'query', type: 'string', description: '状态过滤', enum: ['DRAFT','PENDING_PAYMENT','CONFIRMED','PAID','RISK_REVIEW','ALLOCATING','ALLOCATED','HANDOFF','SHIPPED','PARTIAL_SHIPPED','DELIVERED','COMPLETED','CANCELLED','RETURNING','RETURNED','EXCHANGING','FULFILLED'] },
        ],
        responses: [{ code: '200', description: 'Page<Order> 分页结果' }],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/confirm', summary: '确认草稿订单（DRAFT→CONFIRMED）',
        description: '【状态机驱动】订单确认的核心入口。流程：1) 加载订单聚合根 → 2) 调用风控服务（RiskCheckClient gRPC）进行实时风险评估 → 3) 若风控 REJECT，状态机流转至 CANCELLED，发布 order.cancelled 事件，抛出 422 → 4) 若风控通过，状态机校验 DRAFT→CONFIRMED 合法性后流转 → 5) 清除 draftOrder 标记 → 6) 同步 ES → 7) 发布 order.confirmed 领域事件。下游：库存服务监听确认事件将预留转扣减；OMS 适配器发起配货；通知服务发送确认短信。异常：风控服务超时降级（默认通过，标记 riskDecision=REVIEW）；终态订单不可确认（409）。补偿：风控拒绝自动取消，无需人工介入。',
        sagaType: 'ecom-approval',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单 ID' }],
        responses: [
          { code: '200', description: '确认成功，状态变为 CONFIRMED' },
          { code: '409', description: '状态机校验失败（非 DRAFT 或终态）' },
          { code: '422', description: '风控拒绝，订单已自动取消' },
        ],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/cancel', summary: '取消订单',
        description: '【状态机驱动 + 补偿触发】订单取消入口。流程：1) 加载订单 → 2) 校验非终态（COMPLETED/RETURNED/FULFILLED 不可取消）→ 3) 状态机流转至 CANCELLED → 4) 持久化 → 5) 发布 order.cancelled 领域事件。下游：库存服务监听释放预留；支付服务监听发起退款（若已支付）；OMS 适配器监听取消配货。异常：终态订单返回 409 INVALID_STATE_TRANSITION。补偿：若取消前已支付，由支付 Saga 自动退款；若已配货，由 OMS 适配器回传取消结果。降级：通知服务失败不影响取消主事务。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单 ID' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ reason: 'Customer request' }, null, 2),
        },
        responses: [
          { code: '200', description: '取消成功' },
          { code: '409', description: '订单已是终态，不可取消' },
        ],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/pay', summary: '订单支付完成（PENDING_PAYMENT/RISK_REVIEW→PAID）',
        description: '【支付回调驱动】由支付服务或 Saga 编排器在收到 PSP 回调后调用。流程：1) 加载订单 → 2) 状态机校验当前状态允许转至 PAID（仅 PENDING_PAYMENT 或 RISK_REVIEW 可转入）→ 3) 流转至 PAID → 4) 同步 ES → 5) 发布 order.paid 领域事件。下游：库存服务将预留转为正式扣减；OMS 适配器发起配货；发票服务异步开票。异常：非预期状态返回 409（如 DRAFT 直接调用 pay）。补偿：支付回调幂等（同一 paymentId 多次回调只处理一次，由支付服务保证）。',
        sagaType: 'payment',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单 ID' }],
        responses: [
          { code: '200', description: '状态已变为 PAID' },
          { code: '409', description: '状态机不允许当前→PAID 的流转' },
        ],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/risk-decision', summary: '风控复核决策',
        description: '【人工风控决策】风控专员或系统对订单进行复核。决策类型：manualReview（进入 RISK_REVIEW 状态，暂停订单流转）、manualAccept（释放风控标记，允许继续流转）、manualReject/REJECT（直接取消订单）。流程：1) 加载订单 → 2) 记录决策人和时间 → 3) 根据决策类型执行状态流转 → 4) 发布对应领域事件（order.risk.review / order.risk.released / order.cancelled）。下游：Saga 编排器监听 risk.released 恢复暂停的 Saga 实例；订单中心更新风控看板。异常：重复决策不报错（幂等）。补偿：manualReview 后若长时间未处理，由调度任务自动释放（TTL 24h）。',
        sagaType: 'antifraud',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单 ID' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ decision: 'manualAccept', reason: '人工复核通过' }, null, 2),
        },
        responses: [
          { code: '200', description: '决策已应用' },
          { code: '404', description: '订单不存在' },
        ],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/ecom-decision', summary: 'ECOM 经理审批决策',
        description: '【审批流】ECOM Manager 对订单进行业务审批（如大额订单、特殊渠道订单）。流程：1) 加载订单 → 2) 防重复决策校验（已决策则 409）→ 3) 记录决策、备注、时间 → 4) 若 Rejected，状态机流转至 CANCELLED 并发布 order.cancelled → 5) 同步 ES。下游：Saga 编排器在 ECOM 审批通过后继续后续步骤（如支付、配货）。异常：重复决策 409 CONFLICT。补偿：Rejected 自动触发取消，释放库存和支付预授权。',
        sagaType: 'ecom-approval',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单 ID' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ decision: 'Accepted', comment: '审批通过' }, null, 2),
        },
        responses: [
          { code: '200', description: '决策已记录' },
          { code: '409', description: '该订单已做过 ECOM 决策' },
        ],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/actions', summary: '订单原子动作（非金额类）',
        description: '【批量原子操作】对订单执行非金额类原子操作列表。当前支持：setComment（设置备注，仅记录日志）、blockPicking（拦截拣货，设置 blockPicking=true）、unblockPicking（解除拦截）、setCustomField（自定义字段，仅记录日志）。金额类变更（如改价、增减行项）禁止通过此接口，必须使用 staged-edit 流程。流程：1) 加载订单 → 2) 逐条执行 action → 3) 统一持久化。下游：无直接下游调用，blockPicking 状态由 OMS 适配器轮询感知。异常：未知 actionType 仅记录 warn 日志不中断。降级：所有操作在同一个 DB 事务内，失败全回滚。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单 ID' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ actions: [{ action: 'blockPicking', payload: {} }, { action: 'setComment', payload: { comment: 'VIP 客户优先处理' } }] }, null, 2),
        },
        responses: [
          { code: '200', description: '动作已应用' },
          { code: '404', description: '订单不存在' },
          { code: '422', description: '包含金额类动作（须走 staged-edit）' },
        ],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/hold', summary: '拦截订单（Hold）',
        description: '【运营拦截】运营人员手动拦截订单，阻止其进入后续履约流程。实现：设置 blockPicking=true，记录拦截原因。被拦截订单在 OMS 配货阶段会被跳过。下游：OMS 适配器查询订单状态时识别 blockPicking 标记。异常：无。解除：调用 release-hold 接口。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单 ID' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ reason: '等待客户确认地址' }, null, 2),
        },
        responses: [{ code: '200', description: '已拦截' }, { code: '404', description: '订单不存在' }],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/release-hold', summary: '解除订单拦截',
        description: '【解除拦截】解除订单的 blockPicking 标记，使其恢复正常履约流程。下游：OMS 适配器在下一轮轮询中将该订单纳入配货范围。异常：无。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单 ID' }],
        responses: [{ code: '200', description: '已解除拦截' }, { code: '404', description: '订单不存在' }],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/returns', summary: '创建退货单',
        description: '【售后入口】对已交付/完成订单发起退货。流程：1) 加载原订单 → 2) 状态机校验并流转至 RETURNING → 3) 生成退货单号（RET + 10位随机）→ 4) 持久化。下游：OMS 适配器监听 order.returning 事件创建退货指令；库存服务在退货入库后释放库存。异常：非 DELIVERED/COMPLETED 状态订单不可退货（409）。补偿：auditReturn 审批 rejected 时流转回 COMPLETED。',
        sagaType: 'return-refund',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '原订单 ID' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ items: [{ sku: 'SKU001', quantity: 1, reason: '质量问题' }] }, null, 2),
        },
        responses: [
          { code: '200', description: '退货单已创建，状态 RETURNING' },
          { code: '409', description: '状态机不允许退货' },
        ],
      },
      {
        method: 'POST', path: '/api/v1/orders/returns/{id}/audit', summary: '退货审核',
        description: '【售后审批】对退货单进行审核。approved：流转至 RETURNED，触发退款 Saga；rejected：流转回 COMPLETED，关闭退货流程。下游：支付服务监听 RETURNED 事件发起原路退款；库存服务在退货入库确认后释放。异常：非 RETURNING 状态不可审核（409）。',
        sagaType: 'return-refund',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '退货订单 ID' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ decision: 'approved' }, null, 2),
        },
        responses: [
          { code: '200', description: '审核完成' },
          { code: '409', description: '订单非 RETURNING 状态' },
        ],
      },
      {
        method: 'POST', path: '/api/v1/orders/returns/{id}/reset', summary: '重置退货',
        description: '【售后撤销】撤销退货流程，清除退货单号，状态回退至 COMPLETED。用于退货审核前客户取消退货的场景。下游：OMS 适配器取消退货指令。异常：无。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '退货订单 ID' }],
        responses: [{ code: '200', description: '退货已重置' }, { code: '404', description: '订单不存在' }],
      },
      {
        method: 'GET', path: '/api/v1/orders/{id}/replacement/eligible', summary: '补发资格查询',
        description: '【售后查询】检查订单是否满足补发条件。规则：仅 DELIVERED 或 COMPLETED 状态订单可补发。返回 eligible 布尔值及原因。下游：无。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单 ID' }],
        responses: [{ code: '200', description: '{ eligible: true/false, reason: "..." }' }],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/replacement', summary: '创建补发单',
        description: '【售后补救】为已交付订单创建补发子订单。流程：1) 加载原订单 → 2) 创建新订单（状态 DRAFT，来源标记为 replacement，关联原订单号）→ 3) 持久化。补发单需人工审核后确认发货。下游：OMS 适配器处理补发单的配货和发货。异常：无状态校验（资格查询前置）。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '原订单 ID' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ items: [{ sku: 'SKU001', quantity: 1 }] }, null, 2),
        },
        responses: [{ code: '200', description: '补发单已创建' }, { code: '404', description: '原订单不存在' }],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/staged-edit', summary: '草稿订单分阶段编辑',
        description: '【增量编辑】仅对 DRAFT 状态订单执行增量编辑。支持：setDeliveryDate（修改期望送达日期）、setComment（修改备注）。流程：1) 校验 draftOrder=true → 2) 逐条应用编辑 → 3) 标记 draftStep=edited → 4) 持久化。金额类编辑（改价、增减行项）需通过独立审批流。下游：无。异常：非草稿订单返回 409 INVALID_STATE_TRANSITION。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '订单 ID' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ edits: [{ type: 'setDeliveryDate', value: '2026-12-25' }, { type: 'setComment', value: '圣诞节配送' }] }, null, 2),
        },
        responses: [
          { code: '200', description: '编辑已应用' },
          { code: '409', description: '仅草稿订单可分阶段编辑' },
        ],
      },
      {
        method: 'POST', path: '/api/v1/orders/{id}/reship', summary: '创建补发/重发单（漏发场景）',
        description: '【漏发补救】针对已交付/完成订单的漏发商品创建重发单。流程：1) 校验原订单状态为 DELIVERED/COMPLETED → 2) 创建重发订单（单号前缀 RSH，状态 DRAFT，来源 reship）→ 3) 记录关联原订单号 → 4) 发布 order.reship.created 事件。下游：OMS 适配器处理重发单配货。异常：非交付/完成状态返回 409。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer', description: '原订单 ID' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ items: [{ sku: 'SKU001', quantity: 1 }], reason: 'Missing item' }, null, 2),
        },
        responses: [
          { code: '200', description: '重发单已创建' },
          { code: '409', description: '仅 DELIVERED/COMPLETED 订单可重发' },
        ],
      },
    ],
  },
  {
    id: 'payment',
    name: 'Payment Service',
    description: '支付域北向契约（provider: alipay/wechat-pay/unionpay/unionpay-ums/cod/offline-pos）',
    version: 'v1',
    status: 'stable',
    serviceUrl: '',
    endpoints: [
      {
        method: 'POST', path: '/api/v1/payments', summary: '创建支付单（Saga 步 3 / checkout 调起）',
        description: '创建支付单并触发支付 Saga 编排。流程：1) 资格检查（购物车/国家/渠道）→ 2) 通过支付适配器（支付宝/微信/银联）发起支付 → 3) 生成扫码支付二维码（门店场景）→ 4) 等待异步 PSP 回调 → 5) 确认支付并更新订单状态。支持超时自动关单和补偿退款。',
        sagaType: 'payment',
        parameters: [{ name: 'Idempotency-Key', in: 'header', required: true, type: 'string', description: 'UUID 幂等键' }],
        requestBody: {
          contentType: 'application/json',
          example: JSON.stringify({ orderId: 'ord-001', method: 'alipay', amount: { currency: 'CNY', amount: '2999.00' } }, null, 2),
        },
        responses: [{ code: '201', description: 'Created' }],
      },
      {
        method: 'POST', path: '/api/v1/payments/{provider}/initiate', summary: '调起支付（适配器路由）',
        description: '【支付调起】根据支付渠道（alipay/wechat-pay/unionpay/unionpay-ums/cod/offline-pos）路由到对应适配器，生成支付参数。流程：1) 加载支付单 → 2) 校验支付单状态为 PENDING → 3) 适配器生成调起参数（APP 返回 payParams，扫码返回 qrCode，H5 返回 payLink）→ 4) 记录调起日志。下游：客户端调起 PSP SDK 或展示二维码。异常：支付单非 PENDING 状态返回 409；适配器超时降级（返回超时提示，由客户端重试）。',
        sagaType: 'payment', parameters: [{ name: 'provider', in: 'path', required: true, type: 'string', description: '支付渠道：alipay/wechat-pay/unionpay/unionpay-ums/cod/offline-pos' }], responses: [{ code: '200', description: 'payParams/qrCode/payLink' }, { code: '409', description: '支付单状态非 PENDING' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/{provider}/confirm', summary: '确认/继续支付',
        description: '【支付确认】客户端完成支付后确认，或查询支付结果。流程：1) 校验支付单 → 2) 调用适配器查询支付状态 → 3) 若已支付，更新支付单为 COMPLETED → 4) 发布 payment.completed 事件 → 5) 触发订单状态流转至 PAID。下游：订单服务监听后更新订单。异常：支付结果未明返回 202 Accepted（客户端轮询）。补偿：支付结果查询失败自动重试 3 次。',
        sagaType: 'payment', parameters: [{ name: 'provider', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '支付已完成' }, { code: '202', description: '结果未明，请轮询' }, { code: '409', description: '支付单已关闭' }]
      },
      {
        method: 'GET', path: '/api/v1/payments/{provider}/details', summary: '支付详情',
        description: '【只读查询】查询支付单详情，包括支付状态、金额、渠道信息、交易流水号等。实现：直接查库，无缓存。异常：支付单不存在返回 404。',
        parameters: [{ name: 'provider', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '支付详情' }, { code: '404', description: '支付单不存在' }]
      },
      {
        method: 'GET', path: '/api/v1/payments/{provider}/eligibility', summary: '资格检查（cartId/country）',
        description: '【资格预检】根据购物车 ID 和国家/地区检查支付渠道是否可用。规则：检查渠道白名单、币种支持、风控限制、合规要求（如 COD 不支持跨境）。返回 eligibility 结果及不适用原因。下游：购物车页面展示可用支付方式。异常：无。',
        parameters: [{ name: 'provider', in: 'path', required: true, type: 'string' }, { name: 'cartId', in: 'query', type: 'string' }, { name: 'country', in: 'query', type: 'string' }], responses: [{ code: '200', description: '{ eligible: true/false, reasons: [...] }' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/{provider}/callback', summary: '异步回调（验签+幂等+受理入队）',
        description: '【PSP 回调】接收支付宝/微信/银联等第三方异步支付结果通知。流程：1) 验签（RSA/MD5）→ 2) 幂等检查（outTradeNo + tradeNo 去重）→ 3) 受理入队（MQ）→ 4) 立即返回 success（避免 PSP 重试）。队列消费：更新支付单 → 发布 payment.completed → 触发订单流转。异常：验签失败记录告警不返回 success；重复回调幂等丢弃。降级：MQ 不可用则写入本地表异步补偿。',
        sagaType: 'payment', parameters: [{ name: 'provider', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: 'success（必须立即返回，避免 PSP 重试）' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/{provider}/refund', summary: '退款（原路）',
        description: '【退款入口】原路退回支付金额。流程：1) 校验原支付单状态为 COMPLETED → 2) 生成退款单号 → 3) 调用适配器发起退款 → 4) 记录退款流水 → 5) 发布 payment.refunded 事件。下游：订单服务监听后更新订单退款状态。异常：已全额退款返回 409；适配器退款失败记录失败状态，由补偿任务重试。补偿：退款失败自动重试 3 次，最终失败转人工处理。',
        sagaType: 'payment', parameters: [{ name: 'provider', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '退款已受理' }, { code: '409', description: '已全额退款或原支付未完成' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/qrcode/generate', summary: '生成扫码支付二维码',
        description: '【扫码支付】生成门店场景扫码支付二维码。流程：1) 创建支付单 → 2) 调用适配器生成二维码（支付宝/微信）→ 3) 返回 qrCode 字符串及过期时间。下游：门店 POS 展示二维码，顾客扫码支付。异常：渠道不可用返回 422。补偿：二维码过期后自动关单。',
        responses: [{ code: '200', description: '{ qrCode: "...", expireAt: "..." }' }, { code: '422', description: '渠道不可用' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/{id}/extend', summary: '支付有效期延长',
        description: '【有效期延长】延长待支付订单的有效期（如客户要求延迟支付）。流程：1) 校验支付单为 PENDING → 2) 更新过期时间 → 3) 同步适配器（部分渠道支持）。异常：已过期或已完成支付单不可延长（409）。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '已延长' }, { code: '409', description: '支付单状态不允许延长' }]
      },
      {
        method: 'GET', path: '/api/v1/payments/{provider}/installments', summary: '分期计划查询/校验',
        description: '【分期查询】查询信用卡分期计划（如花呗分期、信用卡分期）。流程：1) 调用适配器查询可用分期方案 → 2) 校验订单金额是否满足分期门槛 → 3) 返回分期期数及费率。下游： checkout 页面展示分期选项。异常：适配器超时返回空数组（降级为不支持分期）。',
        parameters: [{ name: 'provider', in: 'path', required: true, type: 'string' }, { name: 'amount', in: 'query', type: 'number' }], responses: [{ code: '200', description: '[{ periods: 3, feeRate: 0.023, perPeriodAmount: 1023.33 }]' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/split/create', summary: '分笔支付创建',
        description: '【分笔支付】一笔订单拆分为多笔支付（如部分礼品卡+部分信用卡）。流程：1) 校验总金额等于订单金额 → 2) 创建主支付单及子支付单列表 → 3) 每笔子支付独立调起。下游：每笔子支付独立回调。异常：金额不匹配返回 422。补偿：部分子支付成功、部分失败时，已成功的自动退款。',
        responses: [{ code: '201', description: 'Created' }, { code: '422', description: '金额不匹配' }]
      },
      {
        method: 'GET', path: '/api/v1/payments/split/{id}', summary: '分笔支付查询',
        description: '【分笔查询】查询分笔支付的每笔子支付状态及汇总。实现：查库聚合。异常：分笔支付单不存在返回 404。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '{ totalAmount, paidAmount, subPayments: [...] }' }, { code: '404', description: '不存在' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/exchange/initiate', summary: '换货支付发起',
        description: '【换货支付】换货场景下的差价支付（新商品更贵时）。流程：1) 计算差价 → 2) 创建换货支付单 → 3) 调起支付。下游：支付完成后触发换货 Saga 继续。异常：无差价返回 200 无需支付。',
        sagaType: 'exchange', responses: [{ code: '201', description: 'Created' }, { code: '200', description: '无需支付' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/exchange/confirm', summary: '换货支付确认',
        description: '【换货确认】确认换货支付完成，触发换货流程继续。流程：1) 校验支付状态 → 2) 发布 exchange.payment.confirmed → 3) Saga 继续执行换货发货。异常：支付未完成返回 409。',
        sagaType: 'exchange', responses: [{ code: '200', description: 'OK' }, { code: '409', description: '支付未完成' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/pay-by-link/generate', summary: 'PBL 生成（JWT 签名+过期）',
        description: '【PayByLink】生成带 JWT 签名的支付链接（客服代客下单场景）。流程：1) 创建支付单 → 2) 生成 JWT（含订单信息、过期时间）→ 3) 返回 payLink 及二维码。下游：客服发送链接给客户，客户点击完成支付。异常：订单已支付返回 409。安全：JWT 防止篡改，链接过期后失效。',
        responses: [{ code: '200', description: '{ payLink: "https://...", qrCode: "...", expireAt: "..." }' }, { code: '409', description: '订单已支付' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/pay-by-link/cancel', summary: 'PBL 取消',
        description: '【PBL 取消】取消已生成的 PayByLink，使链接失效。流程：1) 校验 PBL 状态 → 2) 标记为 CANCELLED → 3) 失效 JWT（加入黑名单或缩短过期）。异常：已支付 PBL 不可取消（409）。',
        responses: [{ code: '200', description: 'OK' }, { code: '409', description: '已支付不可取消' }]
      },
      {
        method: 'GET', path: '/api/v1/payment-rules', summary: '支付规则查询',
        description: '【规则查询】查询所有生效的支付规则（如渠道优先级、限额、风控规则、合规规则）。实现：查库或缓存（Redis）。下游：checkout 页面根据规则过滤支付方式。',
        responses: [{ code: '200', description: '[{ ruleType, channels, limits, conditions }]' }]
      },
      {
        method: 'GET', path: '/api/v1/payment-rules/{type}', summary: '规则实例与不适用原因',
        description: '【规则详情】查询特定类型规则的详细配置及不适用原因列表。用于排查某支付方式为何不可用。异常：规则类型不存在返回 404。',
        parameters: [{ name: 'type', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '规则详情及不适用原因' }, { code: '404', description: '规则类型不存在' }]
      },
      {
        method: 'GET', path: '/api/v1/payments', summary: '支付列表查询',
        description: '【管理查询】分页查询支付单列表。支持按状态、订单号、支付渠道筛选。实现：数据库分页查询。下游：管理后台支付看板。',
        parameters: [{ name: 'page', in: 'query', type: 'integer', default: 0 }, { name: 'size', in: 'query', type: 'integer', default: 10 }, { name: 'status', in: 'query', type: 'string' }, { name: 'orderNo', in: 'query', type: 'string' }], responses: [{ code: '200', description: 'PageResult<Payment>' }]
      },
      {
        method: 'GET', path: '/api/v1/payments/{id}', summary: '支付单详情',
        description: '【支付详情】按支付单 ID 查询详情。实现：查库。异常：支付单不存在返回 404。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: 'Payment 详情' }, { code: '404', description: '支付单不存在' }]
      },
      {
        method: 'GET', path: '/api/v1/payments/order/{orderNo}', summary: '按订单号查支付',
        description: '【订单支付查询】按订单号查询关联的支付单。实现：查库。下游：订单详情页展示支付状态。异常：无支付记录返回空数组（200）。',
        parameters: [{ name: 'orderNo', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: 'Payment[]' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/{id}/close', summary: '关闭支付单',
        description: '【支付关闭】手动关闭待支付支付单（如客户放弃支付）。流程：1) 校验支付单为 PENDING → 2) 更新状态为 CLOSED → 3) 释放库存预留。下游：库存服务释放预留。异常：非 PENDING 状态不可关闭（409）。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '已关闭' }, { code: '409', description: '非 PENDING 状态' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/{id}/refund', summary: '按支付单退款',
        description: '【单支付退款】按支付单 ID 发起退款（非原路退款，用于特殊场景）。流程：1) 校验支付单为 COMPLETED → 2) 生成退款记录 → 3) 调用适配器退款。异常：已全额退款返回 409。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '退款已受理' }, { code: '409', description: '已全额退款' }]
      },
      {
        method: 'POST', path: '/api/v1/payments/installment/create', summary: '创建分期支付',
        description: '【分期创建】创建信用卡分期支付单。流程：1) 校验分期资格 → 2) 创建分期支付单 → 3) 返回分期计划。下游：客户确认分期方案后完成支付。异常：不满足分期门槛返回 422。',
        requestBody: { contentType: 'application/json', example: JSON.stringify({ orderId: 'ord-001', periods: 3, amount: 2999 }, null, 2) }, responses: [{ code: '201', description: 'Created' }, { code: '422', description: '不满足分期门槛' }]
      },
    ],
  },
  {
    id: 'cart',
    name: 'Cart Service',
    description: '购物车域北向契约（Web/Phone 单篮 + Retail 双层篮/预留/定金/店内退货）',
    version: 'v1',
    status: 'stable',
    serviceUrl: '',
    endpoints: [
      {
        method: 'POST', path: '/api/v1/carts', summary: '创建购物车',
        description: '【幂等创建】创建线上购物车。流程：1) 幂等性检查（Idempotency-Key）→ 2) 创建购物车（类型 OnlineSales/PhoneSales，默认空行项）→ 3) 初始化版本号 version=1 → 4) 持久化。下游：商品服务查询可售 SKU 信息。异常：相同 Key 重复创建返回已有购物车（200）。',
        parameters: [{ name: 'Idempotency-Key', in: 'header', required: true, type: 'string', description: '幂等键' }], requestBody: { contentType: 'application/json', example: JSON.stringify({ type: 'OnlineSales', channel: 'Web', currency: 'CNY' }, null, 2) }, responses: [{ code: '201', description: 'Created' }, { code: '200', description: '幂等返回已有购物车' }]
      },
      {
        method: 'POST', path: '/api/v1/in-store/key/{storeKey}/carts', summary: '零售创建主篮/结账篮/预留篮/定金篮',
        description: '【零售场景】门店创建双层篮结构。类型：MainBasket（主篮，可多次分拆）、CheckoutBasket（结账篮，一次性）、ReservationBasket（预留篮，保留库存 24h）、DepositBasket（定金篮，先付定金）。流程：1) 校验 storeKey 有效 → 2) 创建对应类型篮 → 3) 预留库存（ReservationBasket）。下游：库存服务预留。异常：门店不存在返回 404；库存不足返回 422。',
        parameters: [{ name: 'storeKey', in: 'path', required: true, type: 'string', description: '门店编码' }], responses: [{ code: '201', description: 'Created' }, { code: '404', description: '门店不存在' }, { code: '422', description: '库存不足' }]
      },
      {
        method: 'GET', path: '/api/v1/carts/{id}', summary: '购物车详情',
        description: '【只读查询】查询购物车详情，包含行项列表、促销信息、总价、版本号等。实现：查库，无缓存。异常：购物车不存在返回 404。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '购物车详情' }, { code: '404', description: '购物车不存在' }]
      },
      {
        method: 'POST', path: '/api/v1/carts/{id}', summary: '更新购物车（actions[]）',
        description: '【乐观锁更新】通过 actions 数组更新购物车（addLineItem/removeLineItem/changeLineItemQuantity/setShippingAddress 等）。流程：1) 校验 version 乐观锁 → 2) 逐条执行 action → 3) 重新计算价格（促销/税费）→ 4) version+1 → 5) 持久化。下游：价格服务重新计算；库存服务校验可售数量。异常：version 冲突返回 409；行项已 CheckedOut 返回 409。补偿：失败全回滚。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }, { name: 'version', in: 'query', required: true, type: 'integer', description: '乐观锁版本号' }], responses: [{ code: '200', description: 'OK' }, { code: '409', description: '版本冲突/行已 CheckedOut' }]
      },
      {
        method: 'GET', path: '/api/v1/in-store/key/{storeKey}/carts/{cartId}', summary: '零售篮获取（确认页）',
        description: '【零售确认页】获取零售篮详情用于结账确认。包含：行项、预留信息、定金信息、适用促销。异常：门店或篮不存在返回 404。',
        parameters: [{ name: 'storeKey', in: 'path', required: true, type: 'string' }, { name: 'cartId', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '零售篮详情' }, { code: '404', description: '不存在' }]
      },
      {
        method: 'POST', path: '/api/v1/in-store/key/{storeKey}/carts/{cartId}', summary: '零售篮更新',
        description: '【零售更新】更新零售篮行项或客户信息。流程：1) 校验门店权限 → 2) 更新行项 → 3) 重新计算价格 → 4) 若 ReservationBasket 则同步库存预留。异常：并发拆分冲突返回 409。',
        parameters: [{ name: 'storeKey', in: 'path', required: true, type: 'string' }, { name: 'cartId', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: 'OK' }, { code: '409', description: '并发拆分冲突' }]
      },
      {
        method: 'POST', path: '/api/v1/carts/{id}/split-checkout', summary: '主篮分拆结账篮',
        description: '【主篮分拆】从主篮分拆出部分行项生成结账篮（用于部分商品先结账）。流程：1) 校验主篮存在 → 2) 校验行项未 CheckedOut → 3) 创建结账篮并复制指定行项 → 4) 标记原行项为 CheckedOut → 5) 发布 cart.checkout.created 事件。下游：订单服务从结账篮创建订单。异常：行项已被拆分返回 409。补偿：结账篮创建失败回滚 CheckedOut 标记。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], requestBody: { contentType: 'application/json', example: JSON.stringify({ lineIds: ['line-1'] }, null, 2) }, responses: [{ code: '201', description: 'checkoutCartId' }, { code: '409', description: '行已被拆分' }]
      },
      {
        method: 'POST', path: '/api/v1/carts/{id}/promotions/apply', summary: '应用促销码',
        description: '【促销应用】应用促销码（折扣码/优惠券）到购物车。流程：1) 校验促销码有效性 → 2) 校验使用限制（次数/用户/商品范围）→ 3) 计算折扣 → 4) 更新购物车价格 → 5) 记录促销使用。下游：价格服务计算折扣金额。异常：促销码无效/过期/不满足条件返回 422。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '已应用' }, { code: '422', description: '促销码无效或不满足条件' }]
      },
      {
        method: 'POST', path: '/api/v1/carts/{id}/promotions/remove', summary: '移除促销',
        description: '【促销移除】移除购物车已应用的促销码，恢复原价。流程：1) 校验促销已应用 → 2) 移除促销 → 3) 重新计算价格 → 4) 释放促销使用次数。异常：促销未应用返回 409。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '已移除' }, { code: '409', description: '促销未应用' }]
      },
      {
        method: 'POST', path: '/api/v1/carts/{id}/identity-check', summary: '合规身份预检（fail-closed）',
        description: '【风控预检】结账前身份合规检查（反洗钱/制裁名单/年龄限制）。Fail-closed 模式：任何异常都阻断交易。流程：1) 调用风控服务检查 → 2) 若命中制裁名单或高风险标记，返回 422 阻断及原因 → 3) 记录检查日志。下游：阻断则不允许进入结账。异常：风控服务超时默认阻断（fail-closed）。',
        sagaType: 'antifraud', parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: 'pass' }, { code: '422', description: '阻断+原因' }]
      },
      {
        method: 'GET', path: '/api/v1/carts', summary: '购物车搜索',
        description: '【管理查询】按条件搜索购物车（customerId、status、channel、dateRange）。支持分页。实现：ES 或数据库查询。下游：无。',
        parameters: [{ name: 'customerId', in: 'query', type: 'string' }, { name: 'status', in: 'query', type: 'string' }, { name: 'page', in: 'query', type: 'integer', default: 0 }, { name: 'size', in: 'query', type: 'integer', default: 10 }], responses: [{ code: '200', description: 'PageResult<Cart>' }]
      },
    ],
  },
  {
    id: 'inventory',
    name: 'Inventory Service',
    description: '库存域北向契约（stock-hold/reservation/ConvertHold/backinstock）',
    version: 'v1',
    status: 'stable',
    serviceUrl: '',
    endpoints: [
      {
        method: 'GET', path: '/api/v1/inventory/availability', summary: '可售库存查询（Redis 源）',
        description: '【高性能查询】从 Redis 查询 SKU 可售库存（非数据库，避免库存查询压垮 DB）。key 结构：inventory:{skuId}:{channelId}。支持批量查询（逗号分隔 skuIds）。返回：可售数量、预留数量、在途数量。下游：购物车、商品详情页展示库存状态。异常：SKU 不存在返回 0 库存（不报错）。降级：Redis 故障时降级查数据库（限流保护）。',
        parameters: [{ name: 'skuIds', in: 'query', required: true, type: 'string', description: '逗号分隔 SKU 列表' }, { name: 'channel', in: 'query', required: true, type: 'string', description: '渠道编码' }], responses: [{ code: '200', description: '[{ skuId, available, reserved, inTransit }]' }]
      },
      {
        method: 'POST', path: '/api/v1/inventory/reserve', summary: '预占（Lua 原子）',
        description: '【原子预占】基于 Redis Lua 脚本实现原子库存预占。key 结构：inventory:{skuId}:{channelId}，使用 DECR 扣减可售库存并写入 reservation Hash。支持 TTL 自动过期（默认 30 分钟），过期后通过 Redis Keyspace Notification 触发 inventory.released 事件，订单服务监听后自动取消关联订单。流程：1) Lua 原子扣减 → 2) 写入 reservation Hash → 3) 设置 TTL → 4) 返回 reservationId。异常：库存不足快速失败（422）；Redis 不可用降级为数据库预占（同步阻塞）。',
        parameters: [{ name: 'Idempotency-Key', in: 'header', required: true, type: 'string', description: '幂等键' }], requestBody: { contentType: 'application/json', example: JSON.stringify({ skuId: 'SKU001', quantity: 1, source: 'ORDER_RESERVE', expireMinutes: 30 }, null, 2) }, responses: [{ code: '200', description: 'reservationId+expireAt+state' }, { code: '422', description: '库存不足快速失败' }]
      },
      {
        method: 'POST', path: '/api/v1/inventory/holds/{holdId}/convert', summary: 'ConvertHold 原子承接',
        description: '【Hold 转换】将库存 Hold（如购物车预留）转换为正式 Reservation（订单预占）。流程：1) 校验 Hold 存在且未过期 → 2) 原子转换为 Reservation → 3) 删除 Hold → 4) 更新 TTL。异常：Hold 已释放或过期返回 409。补偿：转换失败保留原 Hold。',
        parameters: [{ name: 'holdId', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: 'reservationId' }, { code: '409', description: 'hold 已释放/过期' }]
      },
      {
        method: 'POST', path: '/api/v1/inventory/reservations/{id}/extend', summary: 'TTL 延展',
        description: '【预留延长】延长库存预留的过期时间（如客户要求延迟支付）。流程：1) 校验 Reservation 存在且未过期 → 2) 更新 Redis TTL → 3) 记录延展日志。异常：已过期 Reservation 不可延展（409）。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], requestBody: { contentType: 'application/json', example: JSON.stringify({ extendTo: '2024-12-01T00:00:00Z' }, null, 2) }, responses: [{ code: '200', description: 'OK' }, { code: '409', description: '已过期不可延展' }]
      },
      {
        method: 'POST', path: '/api/v1/inventory/release', summary: '释放（幂等）',
        description: '【幂等释放】释放库存预留，将可售库存加回。流程：1) 校验 Reservation 存在 → 2) Lua 原子删除 reservation Hash 并 INCR 可售库存 → 3) 发布 inventory.released 事件。幂等：同一 reservationId 多次释放仅第一次生效。下游：订单取消后自动调用。异常：Reservation 不存在返回 200（幂等）。',
        requestBody: { contentType: 'application/json', example: JSON.stringify({ reservationId: 'res-001', reason: 'order cancelled' }, null, 2) }, responses: [{ code: '200', description: 'OK' }]
      },
      {
        method: 'POST', path: '/api/v1/inventory/adjust', summary: '库存调整（管理端审批后）',
        description: '【库存调整】管理端审批后的库存数量调整（如盘点差异、报损、报溢）。流程：1) 校验审批状态为 APPROVED → 2) 更新数据库库存 → 3) 同步 Redis → 4) 记录调整流水 → 5) 发布 inventory.adjusted 事件。异常：未审批返回 403；负数库存告警（不阻断）。',
        responses: [{ code: '200', description: 'OK' }, { code: '403', description: '未审批' }]
      },
      {
        method: 'POST', path: '/api/v1/inventorys', summary: '创建库存记录',
        description: '【库存创建】为 SKU 创建初始库存记录。流程：1) 校验 SKU 不存在重复记录 → 2) 初始化库存（available=0, reserved=0, confirmed=0）→ 3) 持久化 → 4) 同步 Redis。下游：商品服务关联 SKU。异常：重复 SKU 返回 409。',
        parameters: [{ name: 'Idempotency-Key', in: 'header', required: true, type: 'string' }], requestBody: { contentType: 'application/json', example: JSON.stringify({ sku: 'SKU001', warehouseCode: 'WH01', availableQty: 100 }, null, 2) }, responses: [{ code: '200', description: 'Created' }, { code: '409', description: 'SKU 已存在' }]
      },
      {
        method: 'GET', path: '/api/v1/inventorys', summary: '库存列表查询',
        description: '【库存查询】分页查询库存记录列表。支持按 SKU、仓库筛选。实现：数据库分页查询。下游：管理后台库存看板。',
        parameters: [{ name: 'page', in: 'query', type: 'integer', default: 0 }, { name: 'size', in: 'query', type: 'integer', default: 10 }, { name: 'sku', in: 'query', type: 'string' }, { name: 'warehouseCode', in: 'query', type: 'string' }], responses: [{ code: '200', description: 'PageResult<Stock>' }]
      },
      {
        method: 'GET', path: '/api/v1/inventorys/{id}', summary: '库存详情',
        description: '【库存详情】查询单个库存记录详情。实现：查库。异常：记录不存在返回 404。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'integer' }], responses: [{ code: '200', description: 'Stock 详情' }, { code: '404', description: '记录不存在' }]
      },
      {
        method: 'POST', path: '/api/v1/inventorys/convert-hold', summary: 'ConvertHold 转换',
        description: '【Hold 转换】将库存 Hold 转换为正式 Reservation。流程：1) 校验 reservationNo 存在 → 2) 原子转换 → 3) 更新状态。异常：Hold 不存在返回 404。',
        requestBody: { contentType: 'application/json', example: JSON.stringify({ reservationNo: 'RES001' }, null, 2) }, responses: [{ code: '200', description: '转换成功' }, { code: '404', description: 'Hold 不存在' }]
      },
      {
        method: 'POST', path: '/api/v1/inventorys/reservations/{reservationNo}/extend', summary: '预留 TTL 延长',
        description: '【预留延长】按 reservationNo 延长库存预留过期时间。流程：1) 校验 Reservation 存在 → 2) 更新 TTL。异常：不存在返回 404。',
        parameters: [{ name: 'reservationNo', in: 'path', required: true, type: 'string' }], requestBody: { contentType: 'application/json', example: JSON.stringify({ extendTo: '2024-12-01T00:00:00Z' }, null, 2) }, responses: [{ code: '200', description: 'OK' }, { code: '404', description: 'Reservation 不存在' }]
      },
      {
        method: 'POST', path: '/api/v1/inventorys/backinstock/registrations', summary: '补货登记创建',
        description: '【补货登记】客户对缺货 SKU 登记补货通知。流程：1) 校验 SKU 当前无库存 → 2) 创建登记记录 → 3) 设置状态 ACTIVE。下游：库存入库时自动发送通知。异常：已存在相同登记返回 409。',
        sagaType: 'back-in-stock', responses: [{ code: '201', description: 'Created' }, { code: '409', description: '已存在相同登记' }]
      },
      {
        method: 'GET', path: '/api/v1/inventorys/backinstock/registrations', summary: '补货登记搜索',
        description: '【登记查询】按 SKU、客户、状态搜索补货登记。支持分页。实现：数据库查询。下游：运营人员查看补货需求。',
        parameters: [{ name: 'sku', in: 'query', type: 'string' }, { name: 'customerExternalId', in: 'query', type: 'string' }, { name: 'status', in: 'query', type: 'string' }], responses: [{ code: '200', description: 'PageResult<BackInStock>' }]
      },
      {
        method: 'DELETE', path: '/api/v1/inventorys/backinstock/registrations/{id}', summary: '补货登记取消',
        description: '【登记取消】客户取消补货登记。流程：1) 校验登记存在且为 ACTIVE → 2) 标记为 CANCELLED。异常：已通知或已过期登记不可取消（409）。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '204', description: 'No Content' }, { code: '409', description: '已通知/过期不可取消' }]
      },
      {
        method: 'POST', path: '/api/v1/backinstock/registrations', summary: '补货登记创建',
        description: '【补货登记】客户对缺货 SKU 登记补货通知。流程：1) 校验 SKU 当前无库存 → 2) 创建登记记录（customerExternalId + sku + channel）→ 3) 设置状态 ACTIVE。下游：库存入库时扫描登记列表，自动发送通知。异常：已存在相同登记返回 409。',
        sagaType: 'back-in-stock', responses: [{ code: '201', description: 'Created' }, { code: '409', description: '已存在相同登记' }]
      },
      {
        method: 'GET', path: '/api/v1/backinstock/registrations', summary: '补货登记搜索',
        description: '【登记查询】按 SKU、客户、状态搜索补货登记。支持分页。实现：数据库查询。下游：运营人员查看补货需求。',
        parameters: [{ name: 'sku', in: 'query', type: 'string' }, { name: 'customerExternalId', in: 'query', type: 'string' }, { name: 'status', in: 'query', type: 'string', enum: ['ACTIVE','NOTIFIED','EXPIRED'] }], responses: [{ code: '200', description: 'PageResult<BackInStock>' }]
      },
      {
        method: 'DELETE', path: '/api/v1/backinstock/registrations/{id}', summary: '补货登记取消',
        description: '【登记取消】客户取消补货登记。流程：1) 校验登记存在且为 ACTIVE → 2) 标记为 CANCELLED。异常：已通知或已过期登记不可取消（409）。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '204', description: 'No Content' }, { code: '409', description: '已通知/过期不可取消' }]
      },
    ],
  },
  {
    id: 'catalog',
    name: 'Catalog Service',
    description: '商品目录域北向契约（P1 冻结版；含 ES 全文搜索）',
    version: 'v1',
    status: 'stable',
    serviceUrl: '',
    endpoints: [
      {
        method: 'GET', path: '/api/v1/products', summary: '批量查询商品（结构化 where + 增量游标）',
        description: '【商品查询】批量查询商品信息，支持 SKU 列表、类目、状态过滤。增量游标（lastModifiedAt）用于数据同步场景（如 ERP 同步）。返回：商品基础信息、属性、图片、类目。下游：购物车、订单服务查询商品信息。异常：无。降级：ES 故障时降级查数据库。',
        parameters: [{ name: 'skus', in: 'query', type: 'string', description: '逗号分隔 SKU 列表' }, { name: 'category', in: 'query', type: 'string' }, { name: 'status', in: 'query', type: 'string', enum: ['ACTIVE','INACTIVE'] }, { name: 'lastModifiedAt', in: 'query', type: 'string', description: '增量游标（ISO8601）' }, { name: 'withTotal', in: 'query', type: 'boolean', default: false }, { name: 'page', in: 'query', type: 'integer', default: 1 }, { name: 'size', in: 'query', type: 'integer', default: 20 }], responses: [{ code: '200', description: '{ results, total, lastModifiedAt }' }]
      },
      {
        method: 'GET', path: '/api/v1/products/{id}', summary: '商品详情（带价格上下文）',
        description: '【商品详情】查询单个商品详情，支持价格上下文（渠道/国家/币种）动态计算价格。流程：1) 查库获取商品信息 → 2) 调用价格服务计算当前上下文价格 → 3) 返回聚合结果。下游：商品详情页展示。异常：商品不存在返回 404。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }, { name: 'priceChannel', in: 'query', type: 'string' }, { name: 'priceCountry', in: 'query', type: 'string' }, { name: 'priceCurrency', in: 'query', type: 'string' }], responses: [{ code: '200', description: '商品详情（含动态价格）' }, { code: '404', description: '商品不存在' }]
      },
      {
        method: 'GET', path: '/api/v1/standalone-prices', summary: 'SKU 独立价格',
        description: '【独立价格】查询 SKU 的独立价格（非商品级价格，用于特殊定价场景）。支持国家/币种过滤。下游：价格计算、促销规则引擎。异常：SKU 不存在返回 404。',
        parameters: [{ name: 'sku', in: 'query', required: true, type: 'string' }, { name: 'priceCountry', in: 'query', type: 'string' }, { name: 'priceCurrency', in: 'query', type: 'string' }], responses: [{ code: '200', description: '价格列表' }, { code: '404', description: 'SKU 不存在' }]
      },
      {
        method: 'GET', path: '/api/v1/product-projections/search', summary: '全文搜索（filter/facet/sort/cursor）',
        description: '【全文搜索】基于 Elasticsearch 的商品全文搜索。支持：关键词搜索（q）、结构化过滤（filter）、分面导航（facet）、排序（sort）、游标分页（cursor）。实现：ES query DSL。下游：商品列表页、搜索结果页。异常：ES 不可用降级为数据库 like 查询（性能下降但可用）。',
        parameters: [{ name: 'q', in: 'query', type: 'string', description: '搜索关键词' }, { name: 'filter', in: 'query', type: 'string', description: '结构化过滤（如 category:shoes）' }, { name: 'facet', in: 'query', type: 'string', description: '分面字段' }, { name: 'sort', in: 'query', type: 'string', description: '排序（如 price asc）' }, { name: 'cursor', in: 'query', type: 'string', description: '游标（替代 offset）' }, { name: 'size', in: 'query', type: 'integer', default: 20 }], responses: [{ code: '200', description: 'SearchResponse（hits/facets/cursor）' }]
      },
    ],
  },
  {
    id: 'customer',
    name: 'Customer Service',
    description: '客户域北向契约（P1 冻结版；PII 脱敏按 SE-01）',
    version: 'v1',
    status: 'stable',
    serviceUrl: '',
    endpoints: [
      {
        method: 'POST', path: '/api/v1/customers', summary: '从匿名订单创建完整客户',
        description: '【客户注册】将匿名订单客户转化为完整注册客户。流程：1) 幂等性检查 → 2) 校验邮箱/手机唯一性 → 3) 创建客户主数据 → 4) 关联历史匿名订单 → 5) 发布 customer.registered 事件。下游：CRM 服务同步客户数据；积分服务初始化积分账户。异常：邮箱/手机已存在返回 409。安全：PII 数据 AES 加密存储。',
        parameters: [{ name: 'Idempotency-Key', in: 'header', required: true, type: 'string', description: '幂等键' }], requestBody: { contentType: 'application/json', example: JSON.stringify({ email: 'user@example.com', mobile: '13800138000', name: '张三' }, null, 2) }, responses: [{ code: '201', description: 'Created' }, { code: '409', description: '邮箱或手机已存在' }]
      },
      {
        method: 'POST', path: '/api/v1/customers/light', summary: '创建轻账户（访客+consents）',
        description: '【轻账户】创建无需密码的访客账户（checkout 场景快速下单）。流程：1) 校验邮箱/手机格式 → 2) 创建轻账户（标记 light=true）→ 3) 记录 consent 授权。下游：订单服务关联轻账户下单。异常：格式校验失败返回 422。',
        requestBody: { contentType: 'application/json', example: JSON.stringify({ email: 'guest@example.com', mobile: '13800138000', consents: [{ type: 'newsletter', granted: true }] }, null, 2) }, responses: [{ code: '201', description: 'Created' }, { code: '422', description: '格式校验失败' }]
      },
      {
        method: 'POST', path: '/api/v1/customers/{id}', summary: '更新客户（consents/档案字段）',
        description: '【客户更新】更新客户档案字段或 consent 授权。乐观锁（version）防止并发覆盖。流程：1) 校验 version → 2) 更新字段 → 3) version+1 → 4) 发布 customer.updated 事件。下游：CRM 同步更新。异常：version 冲突返回 409。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }, { name: 'version', in: 'query', required: true, type: 'integer', description: '乐观锁版本号' }], responses: [{ code: '200', description: 'OK' }, { code: '409', description: '版本冲突' }]
      },
      {
        method: 'GET', path: '/api/v1/customers/{id}/profile', summary: '客户档案（脱敏 DTO）',
        description: '【客户档案】查询客户档案，返回脱敏 DTO（手机号中间 4 位星号、邮箱前缀隐藏）。符合 SE-01 PII 脱敏规范。实现：查库后脱敏处理。异常：客户不存在返回 404。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '脱敏客户档案' }, { code: '404', description: '客户不存在' }]
      },
      {
        method: 'GET', path: '/api/v1/customers/{id}/addresses', summary: '地址簿',
        description: '【地址查询】查询客户地址簿列表。包含：收件人、电话（脱敏）、省市区、详细地址。实现：查库。异常：客户不存在返回 404。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '200', description: '地址列表' }, { code: '404', description: '客户不存在' }]
      },
      {
        method: 'GET', path: '/api/v1/customers/search', summary: '拼音/手机号模糊搜索（VIP 优先）',
        description: '【客户搜索】按拼音、手机号、姓名模糊搜索客户。VIP 客户结果优先排序。实现：ES 全文搜索或数据库 like（降级）。异常：无。',
        parameters: [{ name: 'q', in: 'query', required: true, type: 'string', description: '搜索关键词' }, { name: 'limit', in: 'query', type: 'integer', default: 10 }], responses: [{ code: '200', description: '客户列表（VIP 优先）' }]
      },
      {
        method: 'POST', path: '/api/v1/bindings', summary: '渠道身份绑定（openid/unionid/tmall_oid）',
        description: '【身份绑定】将第三方渠道身份（微信 openid、天猫 tmall_oid 等）绑定到客户主数据。流程：1) 校验客户存在 → 2) 校验绑定标识未绑定到其他客户 → 3) 创建绑定关系。下游：多渠道统一客户识别。异常：已绑定到其他客户返回 409。',
        responses: [{ code: '201', description: 'Created' }, { code: '409', description: '已绑定到其他客户' }]
      },
      {
        method: 'DELETE', path: '/api/v1/bindings/{id}', summary: '解绑',
        description: '【解绑】解除第三方渠道身份绑定。流程：1) 校验绑定存在 → 2) 删除绑定关系 → 3) 记录解绑日志。异常：绑定不存在返回 404。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'string' }], responses: [{ code: '204', description: 'No Content' }, { code: '404', description: '绑定不存在' }]
      },
    ],
  },
  {
    id: 'admin-bff',
    name: 'Admin BFF',
    description: '管理后台 BFF 聚合服务',
    version: 'v1',
    status: 'stable',
    serviceUrl: '',
    endpoints: [
      {
        method: 'GET', path: '/admin/api/v1/health', summary: '健康检查',
        description: '【健康检查】BFF 服务健康状态探测，包含各下游服务连通性检查。返回：status、下游服务状态列表。用于 K8s readiness/liveness probe。',
        responses: [{ code: '200', description: '{ status: "UP", services: [...] }' }, { code: '503', description: '部分下游不可用' }]
      },
      {
        method: 'GET', path: '/admin/api/v1/orders', summary: '订单列表（聚合查询）',
        description: '【管理聚合查询】聚合订单服务查询订单列表，支持状态过滤和关键词搜索。流程：1) 校验用户权限 → 2) 调用 order-service REST API → 3) 聚合客户名称（customer-service）、支付状态（payment-service）→ 4) 返回聚合结果。下游：order-service、customer-service、payment-service。异常：下游超时返回部分数据（降级）。',
        parameters: [{ name: 'page', in: 'query', type: 'integer', default: 0 }, { name: 'size', in: 'query', type: 'integer', default: 10 }, { name: 'status', in: 'query', type: 'string', description: '订单状态过滤' }, { name: 'search', in: 'query', type: 'string', description: '订单号/客户名关键词' }], responses: [{ code: '200', description: 'PageResult<Order>' }]
      },
      {
        method: 'POST', path: '/admin/api/v1/orders/{id}/confirm', summary: '确认订单',
        description: '【管理确认】运营人员确认草稿订单。流程：1) 权限校验（ops/ops_lead/sys_admin）→ 2) 调用 order-service confirmOrder → 3) 记录操作日志。下游：order-service。异常：权限不足 403；状态机校验失败 409。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'number', description: '订单 ID' }], responses: [{ code: '200', description: 'OK' }, { code: '403', description: '权限不足' }, { code: '409', description: '状态机校验失败' }]
      },
      {
        method: 'POST', path: '/admin/api/v1/orders/{id}/cancel', summary: '取消订单',
        description: '【管理取消】运营人员取消订单。流程：1) 权限校验 → 2) 调用 order-service cancelOrder → 3) 记录操作日志（含取消原因）。下游：order-service。异常：权限不足 403；终态不可取消 409。',
        parameters: [{ name: 'id', in: 'path', required: true, type: 'number' }], requestBody: { contentType: 'application/json', example: JSON.stringify({ reason: '用户取消' }, null, 2) }, responses: [{ code: '200', description: 'OK' }, { code: '403', description: '权限不足' }, { code: '409', description: '终态不可取消' }]
      },
      {
        method: 'GET', path: '/admin/api/v1/payments', summary: '支付列表',
        description: '【管理查询】聚合支付服务查询支付列表。流程：1) 权限校验 → 2) 调用 payment-service → 3) 聚合订单号、客户信息。下游：payment-service。异常：下游超时返回部分数据。',
        parameters: [{ name: 'page', in: 'query', type: 'integer', default: 0 }, { name: 'size', in: 'query', type: 'integer', default: 10 }, { name: 'status', in: 'query', type: 'string', description: '支付状态过滤' }], responses: [{ code: '200', description: 'PageResult<Payment>' }]
      },
      {
        method: 'GET', path: '/admin/api/v1/inventory', summary: '库存列表',
        description: '【管理查询】聚合库存服务查询库存列表。流程：1) 权限校验 → 2) 调用 inventory-service listStocks → 3) 聚合商品名称（catalog-service）。下游：inventory-service、catalog-service。异常：下游超时返回部分数据。',
        parameters: [{ name: 'page', in: 'query', type: 'integer', default: 0 }, { name: 'size', in: 'query', type: 'integer', default: 10 }], responses: [{ code: '200', description: 'PageResult<Inventory>' }]
      },
    ],
  },
]

// ───────────────────────────────────────────────
// gRPC Services
// ───────────────────────────────────────────────

export const grpcServices: ProtoService[] = [
  {
    name: 'OrderService',
    package: 'com.deepcommerce.proto.order',
    methods: [
      { name: 'Confirm', request: 'ConfirmRequest', response: 'OrderResponse', description: '确认草稿订单' },
      { name: 'CancelDraft', request: 'CancelDraftRequest', response: 'OrderResponse', description: '取消草稿订单' },
      { name: 'SetRiskState', request: 'SetRiskStateRequest', response: 'OrderResponse', description: '设置风控状态' },
    ],
    messages: [
      { name: 'ConfirmRequest', fields: [{ name: 'order_id', type: 'string', number: 1 }] },
      { name: 'CancelDraftRequest', fields: [{ name: 'order_id', type: 'string', number: 1 }] },
      { name: 'SetRiskStateRequest', fields: [{ name: 'order_id', type: 'string', number: 1 }, { name: 'decision', type: 'string', number: 2 }] },
      { name: 'OrderResponse', fields: [{ name: 'order_id', type: 'string', number: 1 }, { name: 'status', type: 'string', number: 2 }] },
    ],
  },
  {
    name: 'PaymentService',
    package: 'com.deepcommerce.proto.payment',
    methods: [
      { name: 'Create', request: 'CreateRequest', response: 'PaymentResponse', description: '创建支付' },
      { name: 'Close', request: 'CloseRequest', response: 'PaymentResponse', description: '关闭支付' },
      { name: 'Refund', request: 'RefundRequest', response: 'PaymentResponse', description: '退款' },
    ],
    messages: [
      { name: 'CreateRequest', fields: [{ name: 'order_id', type: 'string', number: 1 }, { name: 'amount', type: 'string', number: 2 }, { name: 'currency', type: 'string', number: 3 }] },
      { name: 'CloseRequest', fields: [{ name: 'payment_id', type: 'string', number: 1 }] },
      { name: 'RefundRequest', fields: [{ name: 'payment_id', type: 'string', number: 1 }, { name: 'amount', type: 'string', number: 2 }] },
      { name: 'PaymentResponse', fields: [{ name: 'payment_id', type: 'string', number: 1 }, { name: 'status', type: 'string', number: 2 }] },
    ],
  },
  {
    name: 'InventoryService',
    package: 'com.deepcommerce.proto.inventory',
    methods: [
      { name: 'Reserve', request: 'ReserveRequest', response: 'InventoryResponse', description: '库存预占' },
      { name: 'Release', request: 'ReleaseRequest', response: 'InventoryResponse', description: '库存释放' },
      { name: 'ConvertHold', request: 'ConvertHoldRequest', response: 'InventoryResponse', description: 'Hold 转 Reservation' },
      { name: 'ExtendReservation', request: 'ExtendRequest', response: 'InventoryResponse', description: '延长预留 TTL' },
    ],
    messages: [
      { name: 'ReserveRequest', fields: [{ name: 'sku_id', type: 'string', number: 1 }, { name: 'channel_id', type: 'string', number: 2 }, { name: 'quantity', type: 'int32', number: 3 }, { name: 'source', type: 'string', number: 4 }] },
      { name: 'ReleaseRequest', fields: [{ name: 'reservation_id', type: 'string', number: 1 }] },
      { name: 'ConvertHoldRequest', fields: [{ name: 'hold_id', type: 'string', number: 1 }] },
      { name: 'ExtendRequest', fields: [{ name: 'reservation_id', type: 'string', number: 1 }, { name: 'hours', type: 'int32', number: 2 }] },
      { name: 'InventoryResponse', fields: [{ name: 'reservation_id', type: 'string', number: 1 }, { name: 'status', type: 'string', number: 2 }] },
    ],
  },
]

// ───────────────────────────────────────────────
// Domain Events
// ───────────────────────────────────────────────

export const eventSchemas: EventSchema[] = [
  {
    name: 'order.created',
    ceType: 'com.deepcommerce.order.created',
    status: 'frozen-v0.1',
    description: '订单创建事件（draft / confirmed）',
    example: JSON.stringify({
      specversion: '1.0', type: 'com.deepcommerce.order.created', source: 'order-service',
      id: 'uuid-v7', time: '2024-11-20T10:00:00Z', subject: 'ord-001',
      channel: 'WEB', storecode: 'SH001', traceid: 'trace-xxx', bizkey: 'ord-001',
      data: { orderId: 'ord-001', orderNumber: 'ORD20241120001', channel: 'WEB', storeCode: 'SH001', customerId: 'cust-001', guest: false, draft: false, total: { currency: 'CNY', amount: '2999.00' }, items: [{ skuId: 'SKU001', qty: 1 }], sourceCartId: 'cart-001' }
    }, null, 2),
  },
  {
    name: 'order.confirmed',
    ceType: 'com.deepcommerce.order.confirmed',
    status: 'frozen-v0.1',
    description: '订单 ECOM 确认通过',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.order.confirmed', source: 'order-service', id: 'uuid', time: '2024-11-20T10:05:00Z', subject: 'ord-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'ord-001', data: { orderId: 'ord-001', status: 'CONFIRMED' } }, null, 2),
  },
  {
    name: 'order.paid',
    ceType: 'com.deepcommerce.order.paid',
    status: 'frozen-v0.1',
    description: '订单支付完成',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.order.paid', source: 'order-service', id: 'uuid', time: '2024-11-20T10:10:00Z', subject: 'ord-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'ord-001', data: { orderId: 'ord-001', paymentId: 'pay-001' } }, null, 2),
  },
  {
    name: 'order.cancelled',
    ceType: 'com.deepcommerce.order.cancelled',
    status: 'frozen-v0.1',
    description: '订单取消',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.order.cancelled', source: 'order-service', id: 'uuid', time: '2024-11-20T10:15:00Z', subject: 'ord-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'ord-001', data: { orderId: 'ord-001', reason: '用户取消' } }, null, 2),
  },
  {
    name: 'payment.created',
    ceType: 'com.deepcommerce.payment.created',
    status: 'frozen-v0.1',
    description: '支付单创建',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.payment.created', source: 'payment-service', id: 'uuid', time: '2024-11-20T10:00:01Z', subject: 'pay-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'pay-001', data: { paymentId: 'pay-001', orderId: 'ord-001', method: 'alipay', amount: { currency: 'CNY', amount: '2999.00' } } }, null, 2),
  },
  {
    name: 'payment.completed',
    ceType: 'com.deepcommerce.payment.completed',
    status: 'frozen-v0.1',
    description: '支付完成（第三方回调确认）',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.payment.completed', source: 'payment-service', id: 'uuid', time: '2024-11-20T10:05:00Z', subject: 'pay-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'pay-001', data: { paymentId: 'pay-001', orderId: 'ord-001', thirdPartyTradeNo: '20241120001', method: 'alipay', paidAt: '2024-11-20T10:05:00Z', amount: { currency: 'CNY', amount: '2999.00' } } }, null, 2),
  },
  {
    name: 'payment.refunded',
    ceType: 'com.deepcommerce.payment.refunded',
    status: 'frozen-v0.1',
    description: '退款完成',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.payment.refunded', source: 'payment-service', id: 'uuid', time: '2024-11-20T10:20:00Z', subject: 'pay-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'pay-001', data: { paymentId: 'pay-001', orderId: 'ord-001', refundAmount: { currency: 'CNY', amount: '2999.00' } } }, null, 2),
  },
  {
    name: 'inventory.reserved',
    ceType: 'com.deepcommerce.inventory.reserved',
    status: 'frozen-v0.1',
    description: '库存预占成功',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.inventory.reserved', source: 'inventory-service', id: 'uuid', time: '2024-11-20T10:05:01Z', subject: 'res-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'res-001', data: { reservationId: 'res-001', orderId: 'ord-001', skuId: 'SKU001', channelId: 'WEB', qty: 1, state: 'FULL', source: 'ORDER_RESERVE', expireAt: '2024-11-20T10:35:01Z' } }, null, 2),
  },
  {
    name: 'inventory.released',
    ceType: 'com.deepcommerce.inventory.released',
    status: 'frozen-v0.1',
    description: '库存释放',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.inventory.released', source: 'inventory-service', id: 'uuid', time: '2024-11-20T10:15:01Z', subject: 'res-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'res-001', data: { reservationId: 'res-001', orderId: 'ord-001', skuId: 'SKU001', reason: 'order cancelled' } }, null, 2),
  },
  {
    name: 'cart.checkout.created',
    ceType: 'com.deepcommerce.cart.checkout.created',
    status: 'frozen-v0.1',
    description: '结账篮创建（主篮分拆）',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.cart.checkout.created', source: 'cart-service', id: 'uuid', time: '2024-11-20T10:00:00Z', subject: 'cart-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'cart-001', data: { cartId: 'cart-001', checkoutCartId: 'ckt-001', lineIds: ['line-1'] } }, null, 2),
  },
  {
    name: 'catalog.synced',
    ceType: 'com.deepcommerce.catalog.synced',
    status: 'frozen-v0.1',
    description: '商品目录同步完成（ES 索引）',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.catalog.synced', source: 'catalog-service', id: 'uuid', time: '2024-11-20T07:05:00Z', subject: 'catalog', channel: 'SYSTEM', traceid: 'trace-xxx', bizkey: 'catalog', data: { syncId: 'sync-001', productCount: 12500, durationMs: 300000 } }, null, 2),
  },
  {
    name: 'customer.registered',
    ceType: 'com.deepcommerce.customer.registered',
    status: 'frozen-v0.1',
    description: '客户注册完成',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.customer.registered', source: 'customer-service', id: 'uuid', time: '2024-11-20T10:00:00Z', subject: 'cust-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'cust-001', data: { customerId: 'cust-001', email: 'user@example.com', mobile: '13800138000' } }, null, 2),
  },
  {
    name: 'notification.sent',
    ceType: 'com.deepcommerce.notification.sent',
    status: 'frozen-v0.1',
    description: '通知发送成功',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.notification.sent', source: 'notification-service', id: 'uuid', time: '2024-11-20T10:05:02Z', subject: 'notif-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'notif-001', data: { notificationId: 'notif-001', type: 'SMS', recipient: '13800138000', status: 'DELIVERED' } }, null, 2),
  },
  {
    name: 'oms.allocated',
    ceType: 'com.deepcommerce.oms.allocated',
    status: 'frozen-v0.1',
    description: 'OMS 配货完成',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.oms.allocated', source: 'oms-adapter', id: 'uuid', time: '2024-11-20T10:30:00Z', subject: 'ord-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'ord-001', data: { orderId: 'ord-001', omsId: 'oms-001', warehouseCode: 'WH01' } }, null, 2),
  },
  {
    name: 'oms.handoff.accepted',
    ceType: 'com.deepcommerce.oms.handoff.accepted',
    status: 'frozen-v0.1',
    description: 'OMS 接单确认（Saga 交接等待事件）',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.oms.handoff.accepted', source: 'order-service', id: 'uuid', time: '2024-11-20T10:32:00Z', subject: 'ord-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'ord-001', data: { handoffId: 'handoff-001', orderId: 'ord-001', vendor: 'baison', adapterVersion: '2.1.0', acceptedAt: '2024-11-20T10:32:00Z' } }, null, 2),
  },
  {
    name: 'oms.shipped',
    ceType: 'com.deepcommerce.oms.shipped',
    status: 'skeleton',
    description: 'OMS 发货事件（运单号/OMS 单据）',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.oms.shipped', source: 'order-service', id: 'uuid', time: '2024-11-20T13:30:00Z', subject: 'ord-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'ord-001', data: { omsId: 'OMS-001', orderId: 'ord-001', shipmentId: 'SF1234567890' } }, null, 2),
  },
  {
    name: 'store.updated',
    ceType: 'com.deepcommerce.store.updated',
    status: 'skeleton',
    description: '门店主数据更新事件',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.store.updated', source: 'store-service', id: 'uuid', time: '2024-11-20T08:00:00Z', subject: 'store-001', channel: 'SYSTEM', traceid: 'trace-xxx', bizkey: 'store-001', data: { storeId: 'store-001', status: 'ACTIVE', updatedAt: '2024-11-20T08:00:00Z' } }, null, 2),
  },
  {
    name: 'logistics.delivered',
    ceType: 'com.deepcommerce.logistics.delivered',
    status: 'frozen-v0.1',
    description: '物流妥投',
    example: JSON.stringify({ specversion: '1.0', type: 'com.deepcommerce.logistics.delivered', source: 'delivery-service', id: 'uuid', time: '2024-11-20T14:00:00Z', subject: 'ord-001', channel: 'WEB', traceid: 'trace-xxx', bizkey: 'ord-001', data: { orderId: 'ord-001', trackingNumber: 'SF123456', deliveredAt: '2024-11-20T14:00:00Z' } }, null, 2),
  },
]
