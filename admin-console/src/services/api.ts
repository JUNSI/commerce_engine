import axios, { type AxiosRequestConfig } from 'axios'
import { getToken, parseToken, shouldRenewToken, clearAuth } from './auth'

// All API traffic goes through the same-origin gateway/Vite proxy. No direct care/store ports.
const API_BASE = (import.meta as any).env?.VITE_API_BASE || ''

const api = axios.create({
  baseURL: API_BASE,
  timeout: 10000,
  headers: {
    'Content-Type': 'application/json',
  },
})

/**
 * Optional per-request workspace scope. Used by pages that need a page-local data source
 * (for example the Integration Landscape Maison view) without switching the platform workspace.
 * The session token is still issued by the workspace session exchange, so backend JWT and
 * header ownership checks remain fully enforced.
 */
export interface ApiWorkspaceScope {
  workspaceId: string
  tenantId?: string | null
  maisonId?: string | null
  token?: string | null
}

type ScopedRequestConfig = AxiosRequestConfig & { _ceWorkspaceScope?: ApiWorkspaceScope }

function withWorkspaceScope(scope?: ApiWorkspaceScope): AxiosRequestConfig {
  return scope ? ({ _ceWorkspaceScope: scope } as ScopedRequestConfig) : {}
}

function applyScopeHeader(config: ScopedRequestConfig, name: string, value?: string | null) {
  const headers = config.headers as any
  if (!headers) return
  if (value) {
    headers[name] = value
  } else if (typeof headers.delete === 'function') {
    headers.delete(name)
  } else {
    delete headers[name]
  }
}

let apiGeneration = 0
let activeAbortController = new AbortController()

export function getApiGeneration(): number {
  return apiGeneration
}

export function resetApiGeneration(): number {
  apiGeneration += 1
  activeAbortController.abort()
  activeAbortController = new AbortController()
  return apiGeneration
}

export function isStaleError(error: any): boolean {
  return error?.code === 'ERR_CANCELED' || error?.code === 'STALE_WORKSPACE_RESPONSE'
}

function staleWorkspaceError() {
  const error: any = new Error('Stale workspace response ignored')
  error.code = 'STALE_WORKSPACE_RESPONSE'
  return error
}

api.interceptors.request.use((config) => {
  if (shouldRenewToken(getToken())) {
    // Signed JWTs are renewed only through the IdP / workspace session exchange.
  }
  const scopedConfig = config as ScopedRequestConfig
  const scope = scopedConfig._ceWorkspaceScope
  if (scope) {
    if (scope.token) {
      config.headers.Authorization = `Bearer ${scope.token}`
    } else {
      applyScopeHeader(scopedConfig, 'Authorization', null)
    }
    applyScopeHeader(scopedConfig, 'X-CE-Tenant-Id', scope.tenantId)
    applyScopeHeader(scopedConfig, 'X-CE-Maison-Id', scope.maisonId)
    applyScopeHeader(scopedConfig, 'X-CE-Workspace-Id', scope.workspaceId)
  } else {
    const token = getToken()
    if (token) {
      config.headers.Authorization = `Bearer ${token}`
      const payload = parseToken(token)
      const tenant = payload?.tenant
      if (tenant) {
        config.headers['X-CE-Tenant-Id'] = tenant
        if (payload?.maison) {
          config.headers['X-CE-Maison-Id'] = payload.maison
        }
      }
      const workspaceId = payload?.workspaceId || localStorage.getItem('current_workspace_id')
      if (workspaceId) {
        config.headers['X-CE-Workspace-Id'] = workspaceId
      }
    }
  }
  ;(config as any)._ceGeneration = apiGeneration
  if (!config.signal) {
    ;(config as AxiosRequestConfig).signal = activeAbortController.signal
  }
  return config
})

api.interceptors.response.use(
  (response) => {
    const config = response.config as any
    if (config._ceGeneration !== undefined && config._ceGeneration !== apiGeneration) {
      return Promise.reject(staleWorkspaceError())
    }
    const data = response.data as any
    if (data && data.code === '200' && data.data !== undefined) {
      return data.data as any
    }
    if (data && data.data !== undefined && data.traceId !== undefined) {
      return data.data as any
    }
    return data as any
  },
  (error) => {
    // A 403 is an authorization/permission outcome, not an expired login.
    if (error.response?.status === 401) {
      clearAuth()
      if (!window.location.pathname.startsWith('/login')) {
        window.location.href = '/login?reason=session'
      }
    }
    return Promise.reject(error)
  }
)

export interface Order {
  id: number
  orderNo: string
  status: string
  customerId: number
  totalAmount: number
  currency: string
  channel?: string
  createdAt: string
  riskDecision?: string
  boutiqueCode?: string
  storeCode?: string
  customerExternalId?: string
  salesRepLegacyId?: string
  sourceSystem?: string
  itemCount?: number
  paymentStatus?: string
  readOnly?: boolean
  channelGroup?: 'DTC' | 'MARKETPLACE' | string
  cancelReason?: string
  riskReason?: string
  riskReviewer?: string
  riskReviewAt?: string
  ecomManagerDecision?: string
  ecomManagerComment?: string
  estimatedDeliveryDate?: string
  requestedDeliveryDate?: string
  previousOrderNumber?: string
  omsId?: string
  legacyNumber?: string
  blockPicking?: boolean
  payExpireAt?: string
  externalOrderNumber?: string
  items?: OrderItem[]
  history?: OrderStatusHistory[]
  orderType?: string
  depositAmount?: number
  depositPaid?: boolean
  finalAmount?: number
  finalPaid?: boolean
  depositDueAt?: string
  finalDueAt?: string
  appliedCampaignNo?: string
  payments?: Payment[]
  riskReviews?: RiskReview[]
}

export interface Payment {
  id: number
  paymentNo: string
  orderNo: string
  amount: number
  currency: string
  status: string
  paymentMethod?: string
  paidAt?: string
}

export interface RiskReview {
  id?: number
  orderNo: string
  status: string
  totalAmount: number
  currency: string
  riskDecision: string
  createdAt?: string
}

export interface OrderItem {
  id: number
  sku: string
  name: string
  quantity: number
  unitPrice: number
  lineTotal: number
  currency: string
}

export interface OrderStatusHistory {
  id: number
  fromStatus?: string
  toStatus: string
  changedBy?: string
  reason?: string
  createdAt?: string
}

export interface PageResult<T> {
  data: T[]
  total: number
  page: number
  size: number
}

function cleanParams(params?: Record<string, any>) {
  if (!params) return undefined
  const result: Record<string, any> = {}
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      result[key] = value
    }
  })
  return result
}

export const orderApi = {
  list: (params?: { page?: number; size?: number; status?: string; search?: string }): Promise<PageResult<Order>> =>
    api.get('/admin/api/v1/orders', { params: cleanParams(params) }),
  get: (id: number): Promise<Order> =>
    api.get(`/admin/api/v1/orders/${id}`),
  confirm: (id: number): Promise<any> =>
    api.post(`/admin/api/v1/orders/${id}/confirm`),
  cancel: (id: number, reason: string): Promise<any> =>
    api.post(`/admin/api/v1/orders/${id}/cancel`, { reason }),
  batchConfirm: (ids: number[]): Promise<any> =>
    api.post('/admin/api/v1/orders/batch-confirm', ids),
  batchCancel: (ids: number[], reason: string): Promise<any> =>
    api.post('/admin/api/v1/orders/batch-cancel', { ids, reason }),
}

export const paymentApi = {
  list: (params?: { page?: number; size?: number; status?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/payments', { params: cleanParams(params) }),
  create: (body: { orderNo: string; amount: number; currency: string; paymentMethod: string }): Promise<any> =>
    api.post('/admin/api/v1/payments', body),
  initiate: (id: number, provider: string): Promise<any> =>
    api.post(`/admin/api/v1/payments/${id}/initiate`, { provider }),
  refund: (id: number, amount: number, reason: string): Promise<any> =>
    api.post(`/admin/api/v1/payments/${id}/refund`, { amount: String(amount), reason }),
  markPaid: (id: number): Promise<any> =>
    api.post(`/admin/api/v1/payments/${id}/callback`, { thirdPartyTxId: `mock-tx-${id}`, result: 'SUCCESS' }),
}

export const fapiaoApi = {
  /** Read-only platform invoice query over local fapiao records (no OMS call). */
  query: (params: { orderNo?: string; fapiaoNo?: string }): Promise<any[]> =>
    api.get('/admin/api/v1/fapiao', { params: cleanParams(params) }),
  requests: (params?: { orderNo?: string }): Promise<any[]> =>
    api.get('/api/v1/integrations/fapiao/requests', { params: cleanParams(params) }),
  request: (requestNo: string): Promise<any> =>
    api.get(`/api/v1/integrations/fapiao/requests/${encodeURIComponent(requestNo)}`),
  apply: (body: { orderNo: string; title: string; amount: number; currency?: string; taxNo?: string; email?: string }, idempotencyKey?: string): Promise<any> =>
    api.post('/api/v1/integrations/fapiao/requests', body, idempotencyKey ? { headers: { 'Idempotency-Key': idempotencyKey } } : undefined),
  retry: (requestNo: string): Promise<any> =>
    api.post(`/api/v1/integrations/fapiao/requests/${encodeURIComponent(requestNo)}/retry`, {}),
  redFlush: (requestNo: string, body?: { reason?: string }): Promise<any> =>
    api.post(`/api/v1/integrations/fapiao/requests/${encodeURIComponent(requestNo)}/red-flush`, body || {}),
  reissue: (requestNo: string): Promise<any> =>
    api.post(`/api/v1/integrations/fapiao/requests/${encodeURIComponent(requestNo)}/reissue`, {}),
  download: (requestNo: string): Promise<any> =>
    api.get(`/api/v1/integrations/fapiao/requests/${encodeURIComponent(requestNo)}/download`),
}

export const inventoryApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/inventory', { params: cleanParams(params) }),
}

export const documentApi = {
  list: (params?: { orderNo?: string; customerId?: string; documentType?: string }): Promise<any[]> =>
    api.get('/api/v1/integrations/documents', { params: cleanParams(params) }),
  issue: (body: { orderNo: string; documentType: string; customerId?: string; storeCode?: string; title?: string; content?: any }): Promise<any> =>
    api.post('/api/v1/integrations/documents', body),
  get: (documentNo: string): Promise<any> =>
    api.get(`/api/v1/integrations/documents/${encodeURIComponent(documentNo)}`),
  verify: (documentNo: string): Promise<any> =>
    api.get(`/api/v1/integrations/documents/${encodeURIComponent(documentNo)}/verify`),
  void: (documentNo: string, reason?: string): Promise<any> =>
    api.post(`/api/v1/integrations/documents/${encodeURIComponent(documentNo)}/void`, { reason }),
  download: (documentNo: string): Promise<any> =>
    api.post(`/api/v1/integrations/documents/${encodeURIComponent(documentNo)}/download`, {}),
}

export const customerApi = {
  list: (params?: { page?: number; size?: number; status?: string; search?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/customers', { params: cleanParams(params) }),
  get: (id: number): Promise<any> => api.get(`/admin/api/v1/customers/${id}`),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/customers', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/customers/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/customers/${id}`),
}

export const productApi = {
  list: (params?: { page?: number; size?: number; status?: string; search?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/products', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/products', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/products/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/products/${id}`),
}

export const campaignApi = {
  list: (params?: { page?: number; size?: number; status?: string; search?: string; campaignType?: string; accessType?: string; approvalStage?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/campaigns', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/campaigns', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/campaigns/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/campaigns/${id}`),
  publish: (id: number): Promise<any> => api.post(`/admin/api/v1/campaigns/${id}/publish`),
  applicable: (params?: { channel?: string; boutiqueCode?: string; customerSegment?: string; skus?: string[] }): Promise<any> =>
    api.get('/admin/api/v1/campaigns/applicable', { params: cleanParams(params) }),
}

export const afterSalesApi = {
  list: (params?: { page?: number; size?: number; status?: string; search?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/after-sales', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/after-sales', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/after-sales/${id}`, body),
  batchUpdateStatus: (ids: number[], status: string): Promise<any> =>
    api.post('/admin/api/v1/after-sales/batch-update-status', { ids, status }),
  listComments: (id: number): Promise<any[]> =>
    api.get(`/admin/api/v1/after-sales/${id}/comments`),
  addComment: (id: number, body: { author?: string; content: string }): Promise<any> =>
    api.post(`/admin/api/v1/after-sales/${id}/comments`, body),
  getCustomer360: (id: number): Promise<any> =>
    api.get(`/admin/api/v1/after-sales/${id}/customer-360`),
}

export const returnApi = {
  list: (params?: { page?: number; size?: number; status?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/returns', { params: cleanParams(params) }),
  get: (returnNo: string): Promise<any> => api.get(`/admin/api/v1/returns/${returnNo}`),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/returns', body),
  approve: (id: number): Promise<any> => api.post(`/admin/api/v1/returns/${id}/approve`),
  schedulePickup: (id: number, body: { trackingNo: string }): Promise<any> => api.post(`/admin/api/v1/returns/${id}/schedule-pickup`, body),
  receive: (id: number): Promise<any> => api.post(`/admin/api/v1/returns/${id}/receive`),
  inspect: (id: number, body: { result: string }): Promise<any> => api.post(`/admin/api/v1/returns/${id}/inspect`, body),
  refund: (id: number): Promise<any> => api.post(`/admin/api/v1/returns/${id}/refund`),
  refundAction: (id: number, simulateResult?: string): Promise<any> =>
    api.post(`/admin/api/v1/returns/${id}/refund-action`, simulateResult ? { simulateResult } : {}),
  queryRefund: (id: number, queryResult?: string): Promise<any> =>
    api.post(`/admin/api/v1/returns/${id}/query-refund`, queryResult ? { queryResult } : {}),
  reject: (id: number, reason?: string): Promise<any> =>
    api.post(`/admin/api/v1/returns/${id}/reject`, reason ? { reason } : {}),
  close: (id: number): Promise<any> => api.post(`/admin/api/v1/returns/${id}/close`),
  summary: (): Promise<any> => api.get('/admin/api/v1/returns/summary'),
}

export const pendingEventApi = {
  list: (params?: { page?: number; size?: number; status?: string; eventType?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/pending-events', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/pending-events', body),
  retry: (id: number): Promise<any> => api.post(`/admin/api/v1/pending-events/${id}/retry`),
  cancel: (id: number): Promise<any> => api.post(`/admin/api/v1/pending-events/${id}/cancel`),
  summary: (): Promise<any> => api.get('/admin/api/v1/pending-events/summary'),
}

export const adapterApi = {
  list: (type?: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/adapters', { params: cleanParams({ ...(type ? { type } : {}), ...params }) }),
  get: (vendor: string): Promise<any> => api.get(`/admin/api/v1/adapters/${vendor}`),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/adapters', body),
  update: (vendor: string, body: { weight?: number; active?: boolean; healthStatus?: string; endpointUrl?: string; timeoutMs?: number; retryPolicy?: string; rateLimitQps?: number; slaMs?: number; circuitBreakerEnabled?: boolean }): Promise<any> =>
    api.put(`/admin/api/v1/adapters/${vendor}`, body),
  delete: (vendor: string): Promise<any> => api.delete(`/admin/api/v1/adapters/${vendor}`),
  heartbeat: (vendor: string): Promise<any> => api.post(`/admin/api/v1/adapters/${vendor}/heartbeat`),
  listInterfaces: (vendor: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get(`/admin/api/v1/adapters/${vendor}/interfaces`, { params: cleanParams(params) }),
  createInterface: (vendor: string, body: any): Promise<any> => api.post(`/admin/api/v1/adapters/${vendor}/interfaces`, body),
  updateInterface: (vendor: string, id: number, body: any): Promise<any> => api.put(`/admin/api/v1/adapters/${vendor}/interfaces/${id}`, body),
  deleteInterface: (vendor: string, id: number): Promise<any> => api.delete(`/admin/api/v1/adapters/${vendor}/interfaces/${id}`),
  testInterface: (vendor: string, body: any): Promise<any> => api.post(`/admin/api/v1/adapters/${vendor}/test-interface`, body),
  listMetrics: (vendor: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get(`/admin/api/v1/adapters/${vendor}/metrics`, { params: cleanParams(params) }),
  listHealthHistory: (vendor: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get(`/admin/api/v1/adapters/${vendor}/health-history`, { params: cleanParams(params) }),
  listConfigHistory: (vendor: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get(`/admin/api/v1/adapters/${vendor}/config-history`, { params: cleanParams(params) }),
  aggregateMetrics: (): Promise<any> => api.get('/admin/api/v1/adapters/aggregate/metrics'),
  listSyncRecords: (vendor: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get(`/admin/api/v1/adapters/${vendor}/sync-records`, { params: cleanParams(params) }),
  syncSummary: (vendor: string): Promise<any> => api.get(`/admin/api/v1/adapters/sync-summary/${vendor}`),
  retrySync: (vendor: string, id: number): Promise<any> => api.post(`/admin/api/v1/adapters/${vendor}/sync-retry/${id}`),
  triggerSync: (vendor: string, body: { orderNo?: string; syncType?: string }): Promise<any> => api.post(`/admin/api/v1/adapters/${vendor}/sync-trigger`, body),
  listSwitchHistory: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/adapters/switch-history', { params: cleanParams(params) }),
  recordSwitch: (body: { fromVendor?: string; toVendor: string; reason: string; operatedBy?: string }): Promise<any> =>
    api.post('/admin/api/v1/adapters/switch-history', body),
  atomicSwitch: (body: { fromVendor?: string; toVendor: string; reason: string }): Promise<any> =>
    api.post('/admin/api/v1/adapters/switch', body),
  reconcile: (vendor: string, params?: { page?: number; size?: number }): Promise<any> =>
    api.get(`/admin/api/v1/adapters/${vendor}/reconcile`, { params: cleanParams(params) }),
}

export const fieldMappingApi = {
  list: (params?: { adapterType?: string; vendor?: string; page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/field-mappings', { params: cleanParams(params) }),
  save: (body: any): Promise<any> => api.post('/admin/api/v1/field-mappings', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/field-mappings/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/field-mappings/${id}`),
}

export const callLogApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/call-logs', { params: cleanParams(params) }),
  listByVendor: (vendor: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get(`/admin/api/v1/call-logs/${vendor}`, { params: cleanParams(params) }),
}

export const crmApi = {
  testInterface: (vendor: string, body: any): Promise<any> =>
    api.post(`/admin/api/v1/crm/${vendor}/test-interface`, body),
  syncContact: (vendor: string, body: { customerId: string; profile?: any }): Promise<any> =>
    api.post(`/admin/api/v1/crm/${vendor}/sync-contact`, body),
  addTags: (vendor: string, customerId: string, body: { tags: string[] }): Promise<any> =>
    api.post(`/admin/api/v1/crm/${vendor}/contacts/${customerId}/tags`, body),
  removeTags: (vendor: string, customerId: string, body: { tags: string[] }): Promise<any> =>
    api.post(`/admin/api/v1/crm/${vendor}/contacts/${customerId}/tags/remove`, body),
  queryTags: (vendor: string, customerId: string): Promise<any> =>
    api.get(`/admin/api/v1/crm/${vendor}/contacts/${customerId}/tags`),
  sendCampaign: (vendor: string, campaignId: string, body: { customerIds: string[]; content?: any }): Promise<any> =>
    api.post(`/admin/api/v1/crm/${vendor}/campaigns/${campaignId}/send`, body),
  trackEvent: (vendor: string, body: { customerId: string; eventType: string; properties?: any }): Promise<any> =>
    api.post(`/admin/api/v1/crm/${vendor}/track-event`, body),
  listSyncRecords: (vendor: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get(`/admin/api/v1/crm/${vendor}/sync-records`, { params: cleanParams(params) }),
  syncSummary: (vendor: string): Promise<any> =>
    api.get(`/admin/api/v1/crm/sync-summary/${vendor}`),
  retrySync: (vendor: string, id: number): Promise<any> =>
    api.post(`/admin/api/v1/crm/${vendor}/sync-retry/${id}`, {}),
  syncProduct: (vendor: string, body: { sku: string; name?: string; price?: number; category?: string; status?: string }): Promise<any> =>
    api.post(`/admin/api/v1/crm/${vendor}/sync-product`, body),
  listProductSyncRecords: (vendor: string, sku: string): Promise<any> =>
    api.get(`/admin/api/v1/crm/${vendor}/sync-records/product/${sku}`),
  listSegments: (vendor: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get(`/admin/api/v1/crm/${vendor}/segments`, { params: cleanParams(params) }),
  createSegment: (vendor: string, body: any): Promise<any> =>
    api.post(`/admin/api/v1/crm/${vendor}/segments`, body),
  updateSegment: (vendor: string, id: number, body: any): Promise<any> =>
    api.put(`/admin/api/v1/crm/${vendor}/segments/${id}`, body),
  deleteSegment: (vendor: string, id: number): Promise<any> =>
    api.delete(`/admin/api/v1/crm/${vendor}/segments/${id}`),
}

export const reconciliationApi = {
  list: (params?: { page?: number; size?: number; status?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/reconciliation-records', { params: cleanParams(params) }),
  confirm: (id: number, remark?: string): Promise<any> =>
    api.post(`/admin/api/v1/reconciliation-records/${id}/confirm`, { remark }),
  adjust: (id: number, remark?: string): Promise<any> =>
    api.post(`/admin/api/v1/reconciliation-records/${id}/adjust`, { remark }),
  close: (id: number, remark?: string): Promise<any> =>
    api.post(`/admin/api/v1/reconciliation-records/${id}/close`, { remark }),
}

export const storeApi = {
  list: (params?: { page?: number; size?: number; country?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/stores', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/stores', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/stores/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/stores/${id}`),
}

export const notificationTemplateApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/notification-templates', { params: cleanParams(params) }),
  save: (body: any): Promise<any> => api.post('/admin/api/v1/notification-templates', body),
}

export const featureFlagApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/feature-flags', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/feature-flags', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/feature-flags/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/feature-flags/${id}`),
}

export const configEntryApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/config-entries', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/config-entries', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/config-entries/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/config-entries/${id}`),
}

export const complianceRuleApi = {
  list: (params?: { page?: number; size?: number; search?: string; ruleType?: string; active?: boolean }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/compliance-rules', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/compliance-rules', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/compliance-rules/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/compliance-rules/${id}`),
}

export const referentialApi = {
  list: (params?: { page?: number; size?: number; category?: string; search?: string; active?: boolean }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/referentials', { params: cleanParams(params) }),
  categories: (): Promise<string[]> => api.get('/admin/api/v1/referentials/categories'),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/referentials', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/referentials/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/referentials/${id}`),
}

export const workApi = {
  list: (params?: { status?: string; priority?: string; resourceType?: string; page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/works', { params: cleanParams(params) }),
  claim: (id: number): Promise<any> => api.post(`/admin/api/v1/works/${id}/claim`),
  release: (id: number): Promise<any> => api.post(`/admin/api/v1/works/${id}/release`),
  delegate: (id: number, delegateTo: string): Promise<any> =>
    api.post(`/admin/api/v1/works/${id}/delegate`, { delegateTo }),
  allowedActions: (id: number, params?: { page?: number; size?: number }): Promise<PageResult<string>> =>
    api.get(`/admin/api/v1/works/${id}/allowed-actions`, { params: cleanParams(params) }),
}

export const approvalApi = {
  list: (params?: { page?: number; size?: number; status?: string; type?: string; search?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/approvals', { params: cleanParams(params) }),
  summary: (): Promise<Record<string, number>> => api.get('/admin/api/v1/approvals/summary'),
  export: (params?: { status?: string; type?: string; search?: string }): Promise<{ filename: string; csv: string; total: number }> =>
    api.get('/admin/api/v1/approvals/export', { params: cleanParams(params) }),
  submit: (id: number, comment?: string): Promise<any> =>
    api.post(`/admin/api/v1/approvals/${id}/submit`, { comment }),
  review: (id: number, action: 'pass' | 'reject', comment?: string): Promise<any> =>
    api.post(`/admin/api/v1/approvals/${id}/review`, { action, comment }),
  history: (id: number, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get(`/admin/api/v1/approvals/${id}/history`, { params: cleanParams(params) }),
  approve: (id: number, comment: string): Promise<any> =>
    api.post(`/admin/api/v1/approvals/${id}/approve`, { comment }),
  reject: (id: number, reason: string): Promise<any> =>
    api.post(`/admin/api/v1/approvals/${id}/reject`, { reason }),
}

export const careTicketApi = {
  list: (params?: { page?: number; size?: number; status?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/care-tickets', { params: cleanParams(params) }),
  get: (id: number): Promise<any> => api.get(`/admin/api/v1/care-tickets/${id}`),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/care-tickets', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/care-tickets/${id}`, body),
  batchUpdateStatus: (ids: number[], status: string): Promise<any> =>
    api.post('/admin/api/v1/care-tickets/batch-update-status', { ids, status }),
}

export const avApi = {
  traces: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/av/traces', { params: cleanParams(params) }),
  metrics: (): Promise<any> => api.get('/admin/api/v1/av/metrics'),
  logs: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/av/logs', { params: cleanParams(params) }),
  topology: (): Promise<any> => api.get('/admin/api/v1/av/topology'),
  adapters: (): Promise<any> => api.get('/admin/api/v1/av/adapters'),
  reconciliation: (params?: { page?: number; size?: number; status?: string; search?: string }): Promise<any> =>
    api.get('/admin/api/v1/av/reconciliation', { params: cleanParams(params) }),
  reconciliationSummary: (): Promise<any> =>
    api.get('/admin/api/v1/av/reconciliation/summary'),
}

export const searchApi = {
  global: (q: string, signal?: AbortSignal): Promise<{ orders: any[]; customers: any[]; products: any[] }> =>
    api.get('/admin/api/v1/search/global', { params: { q }, signal }),
}

export const dashboardApi = {
  kpi: (): Promise<any> => api.get('/admin/api/v1/dashboard/kpi'),
}

export const reservationApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/reservations', { params: cleanParams(params) }),
}

export const sagaApi = {
  list: (params?: { page?: number; size?: number; status?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/sagas', { params: cleanParams(params) }),
  get: (id: number): Promise<any> => api.get(`/admin/api/v1/sagas/${id}`),
  getByOrder: (orderNo: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get(`/admin/api/v1/sagas/order/${orderNo}`, { params: cleanParams(params) }),
  start: (orderId: number): Promise<any> =>
    api.post(`/admin/api/v1/sagas/start/${orderId}`),
  cancel: (orderId: number, reason?: string): Promise<any> =>
    api.post(`/admin/api/v1/sagas/cancel/${orderId}`, { reason }),
  return: (orderId: number, reason?: string): Promise<any> =>
    api.post(`/admin/api/v1/sagas/return/${orderId}`, { reason }),
  exchange: (orderId: number, reason?: string): Promise<any> =>
    api.post(`/admin/api/v1/sagas/exchange/${orderId}`, { reason }),
  resume: (id: number, approved: boolean, reviewer?: string): Promise<any> =>
    api.post(`/admin/api/v1/sagas/${id}/resume`, { approved, reviewer }),
  paymentCallback: (orderNo: string, result: string): Promise<any> =>
    api.post(`/admin/api/v1/sagas/payment-callback/${orderNo}`, { result }),
  definition: (type?: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/sagas/definition', { params: cleanParams({ type, ...params }) }),
  definitions: (params?: { page?: number; size?: number; search?: string; status?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/sagas/definitions', { params: cleanParams(params) }),
  definitionDetail: (type: string): Promise<any> =>
    api.get(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}`),
  definitionVersions: (type: string): Promise<any[]> =>
    api.get(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}/versions`),
  definitionImpact: (type: string): Promise<any> =>
    api.get(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}/impact`),
  saveDefinition: (type: string, yamlOrPayload: string | Record<string, any>): Promise<any> =>
    api.post(
      `/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}`,
      typeof yamlOrPayload === 'string' ? { yaml: yamlOrPayload } : yamlOrPayload,
    ),
  validateDefinition: (type: string, payload?: Record<string, any>): Promise<any> =>
    api.post(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}/validate`, payload || {}),
  dryRunDefinition: (type: string, payload?: Record<string, any>): Promise<any> =>
    api.post(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}/dry-run`, payload || {}),
  approveDefinition: (type: string, payload?: { version?: number; comment?: string }): Promise<any> =>
    api.post(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}/approve`, payload || {}),
  prepareDefinition: (type: string, payload?: { version?: number; payload?: Record<string, any> }): Promise<any> =>
    api.post(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}/prepare`, payload || {}),
  activateDefinition: (type: string, payload?: { version?: number }): Promise<any> =>
    api.post(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}/activate`, payload || {}),
  rollbackDefinition: (type: string, payload?: { targetVersion?: number }): Promise<any> =>
    api.post(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}/rollback`, payload || {}),
  discardDefinition: (type: string, payload?: { version?: number; reason?: string }): Promise<any> =>
    api.post(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}/discard`, payload || {}),
  deleteDefinition: (type: string): Promise<any> =>
    api.delete(`/admin/api/v1/sagas/definitions/${encodeURIComponent(type)}`),
  timeline: (id: number): Promise<any> =>
    api.get(`/admin/api/v1/sagas/${id}/timeline`),
}

export const riskReviewApi = {
  list: (params?: { page?: number; size?: number; status?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/orders/risk-review', { params: cleanParams(params) }),
  sla: (): Promise<any> => api.get('/admin/api/v1/orders/risk-review/sla'),
  decision: (id: number, decision: 'PASS' | 'REVIEW' | 'REJECT' | 'MANUALACCEPT' | 'MANUALREJECT', reason?: string): Promise<any> =>
    api.post(`/admin/api/v1/orders/${id}/risk-decision`, { decision, reason }),
}

export const auditApi = {
  list: (params?: { entityType?: string; entityId?: string; operator?: string; action?: string; result?: string; startDate?: string; endDate?: string; page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/audit-logs', { params: cleanParams(params) }),
  export: (params?: { entityType?: string; entityId?: string; operator?: string; action?: string; result?: string; startDate?: string; endDate?: string }): Promise<{ filename: string; csv: string; total: number }> =>
    api.get('/admin/api/v1/audit-logs/export', { params: cleanParams(params) }),
  verifyIntegrity: (): Promise<any> => api.get('/admin/api/v1/audit-logs/integrity/verify'),
}

export const dcApi = {
  infrastructure: (): Promise<Record<string, { status: string; detail: string; responseTimeMs: number }>> =>
    api.get('/admin/api/v1/health/infrastructure'),
}

export interface RuntimeMetricResources {
  cpuUsage?: number | null
  systemCpuUsage?: number | null
  heapUsedBytes?: number | null
  heapMaxBytes?: number | null
  heapUsageRatio?: number | null
  threadsLive?: number | null
  uptimeSeconds?: number | null
  diskFreeBytes?: number | null
  diskTotalBytes?: number | null
}

export interface RuntimeMetricTraffic {
  totalRequests?: number | null
  successCount?: number | null
  clientErrorCount?: number | null
  serverErrorCount?: number | null
  activeRequests?: number | null
  avgLatencyMs?: number | null
  maxLatencyMs?: number | null
  serverErrorRate?: number | null
}

export interface RuntimeMetricDatabase {
  active?: number | null
  idle?: number | null
  pending?: number | null
  max?: number | null
  timeoutCount?: number | null
}

export interface RuntimeMetricMessaging {
  inboxPending?: number | null
  inboxOldestAgeSeconds?: number | null
  outboxPending?: number | null
  outboxOldestAgeSeconds?: number | null
  dlqUnresolved?: number | null
}

export interface RuntimeMetricLogs {
  errorCount?: number | null
  warnCount?: number | null
}

export interface RuntimeMetricsTarget {
  service: string
  available: boolean
  error?: string | null
  partial?: boolean
  failedMetrics?: string[] | null
  fetchedAt?: string
  resources?: RuntimeMetricResources | null
  traffic?: RuntimeMetricTraffic | null
  database?: RuntimeMetricDatabase | null
  messaging?: RuntimeMetricMessaging | null
  logs?: RuntimeMetricLogs | null
}

export interface MonitoringDomainSection<T = Record<string, any>> {
  available: boolean
  error?: string
  data?: T
}

export interface MonitoringDomainSummary {
  generatedAt?: string
  orders?: MonitoringDomainSection
  payments?: MonitoringDomainSection
  reconciliation?: MonitoringDomainSection
  returns?: MonitoringDomainSection
  pendingEvents?: MonitoringDomainSection
}

export const monitoringApi = {
  runtimeMetrics: (): Promise<{ generatedAt: string; targets: RuntimeMetricsTarget[] }> =>
    api.get('/admin/api/v1/monitoring/runtime-metrics'),
  domainSummary: (): Promise<MonitoringDomainSummary> =>
    api.get('/admin/api/v1/monitoring/domain-summary'),
}

export interface ServiceRegistrySummary {
  total: number
  up: number
  down: number
  degraded?: number
  unknown: number
  deployed?: number
  notDeployed?: number
  notMonitored?: number
  embedded?: number
  retired?: number
  unregisteredWorkloads?: number
  registryTotal?: number
  archived?: number
  readyReplicas?: number
  desiredReplicas?: number
  healthSnapshotAvailable: boolean
  discoverySource?: string
  discoveryAvailable?: boolean
  discoveryReason?: string | null
  namespace?: string | null
  discoveryCheckedAt?: string | null
  lifecycleCounts?: Record<string, number>
  generatedAt: string
}

export interface ServiceRegistryDrift {
  discoverySource?: string
  discoveryAvailable?: boolean
  discoveryReason?: string | null
  namespace?: string | null
  checkedAt?: string | null
  source?: string
  driftApplicable?: boolean
  matched: string[]
  missingInKubernetes?: string[]
  unregisteredWorkloads?: string[]
  embeddedCount?: number
  retiredCount?: number
  driftDetected: boolean
}

export const serviceRegistryApi = {
  listServices: (params?: { page?: number; size?: number; search?: string; category?: string; health?: string; includeLegacy?: boolean }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/services', { params: cleanParams(params) }),
  summary: (): Promise<ServiceRegistrySummary> =>
    api.get('/admin/api/v1/services/summary'),
  drift: (): Promise<ServiceRegistryDrift> =>
    api.get('/admin/api/v1/services/drift'),
  getServiceDetail: (name: string): Promise<any> =>
    api.get(`/admin/api/v1/services/${encodeURIComponent(name)}`),
  getServicesMeta: (): Promise<any[]> =>
    api.get('/admin/api/v1/services/meta/list'),
}

export const mqApi = {
  queues: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/mq/queues', { params: cleanParams(params) }),
  dlqs: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/mq/dlqs', { params: cleanParams(params) }),
}

export const roleApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/roles', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/roles', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/roles/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/roles/${id}`),
  getPermissions: (roleId: number, params?: { page?: number; size?: number }): Promise<PageResult<number>> =>
    api.get(`/admin/api/v1/roles/${roleId}/permissions`, { params: cleanParams(params) }),
  assignPermission: (roleId: number, permissionId: number): Promise<any> => api.post(`/admin/api/v1/roles/${roleId}/permissions`, { permissionId }),
  revokePermission: (roleId: number, permissionId: number): Promise<any> => api.delete(`/admin/api/v1/roles/${roleId}/permissions/${permissionId}`),
}

export const permissionApi = {
  list: (module?: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/permissions', { params: cleanParams({ ...(module ? { module } : {}), ...params }) }),
  effective: (): Promise<any> => api.get('/admin/api/v1/permissions/effective'),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/permissions', body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/permissions/${id}`),
}

export const readinessApi = {
  get: (): Promise<any> => api.get('/admin/api/v1/platform/transformation-readiness'),
}

export const exceptionApi = {
  list: (params?: { type?: string; status?: string; page?: number; size?: number; includeResolved?: boolean }): Promise<any> =>
    api.get('/admin/api/v1/exceptions', { params: cleanParams(params) }),
  summary: (): Promise<any> => api.get('/admin/api/v1/exceptions/summary'),
  act: (body: { type: string; id: string; action: string; reason?: string }): Promise<any> =>
    api.post('/admin/api/v1/exceptions/actions', body),
}

export const reconciliationCenterApi = {
  list: (params?: { status?: string; domain?: string; page?: number; size?: number }): Promise<any> =>
    api.get('/admin/api/v1/reconciliation/work-items', { params: cleanParams(params) }),
  summary: (): Promise<any> => api.get('/admin/api/v1/reconciliation/summary'),
  run: (domain: string, body?: Record<string, any>): Promise<any> =>
    api.post(`/admin/api/v1/reconciliation/run/${encodeURIComponent(domain)}`, body || {}),
  retry: (id: number): Promise<any> => api.post(`/admin/api/v1/reconciliation/work-items/${id}/retry`),
  ignore: (id: number, reason: string): Promise<any> => api.post(`/admin/api/v1/reconciliation/work-items/${id}/ignore`, { reason }),
  close: (id: number, reason?: string): Promise<any> => api.post(`/admin/api/v1/reconciliation/work-items/${id}/close`, { reason }),
  exportCsv: (params?: { status?: string; domain?: string }): Promise<any> =>
    api.get('/admin/api/v1/reconciliation/work-items/export', { params: cleanParams(params) }),
}

export const notificationOpsApi = {
  summary: (): Promise<any> => api.get('/api/v1/notifications/ops/summary'),
  failed: (): Promise<any> => api.get('/api/v1/notifications/ops/failed'),
  retry: (notificationNo: string): Promise<any> => api.post(`/api/v1/notifications/ops/retry/${encodeURIComponent(notificationNo)}`),
}

export const importExportApi = {
  list: (jobType?: string, params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/import-export-jobs', { params: cleanParams({ ...(jobType ? { jobType } : {}), ...params }) }),
  createImport: (body: { entityType: string; name: string }): Promise<any> => api.post('/admin/api/v1/import-jobs', body),
  uploadFile: (id: number, file: File): Promise<any> => {
    const formData = new FormData()
    formData.append('file', file)
    return api.post(`/admin/api/v1/import-jobs/${id}/upload`, formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
    })
  },
  createExport: (body: { entityType: string; name: string; recordCount?: number }): Promise<any> => api.post('/admin/api/v1/export-jobs', body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/import-export-jobs/${id}`),
  getTemplate: (entityType: string): Promise<string> => api.get(`/admin/api/v1/import-templates/${entityType}`),
}

export const initApi = {
  status: (): Promise<{ items: any[]; completed: number; total: number }> => api.get('/admin/api/v1/init-status'),
}

export const discoveryApi = {
  listServices: (): Promise<any[]> => api.get('/admin/api/v1/discovery/services'),
  getOpenApi: (serviceId: string): Promise<any> => api.get(`/admin/api/v1/discovery/openapi/${serviceId}`),
}

export const proxyApi = {
  call: (service: string, method: string, path: string, headers?: Record<string, string>, body?: any): Promise<{ status: number; body: string }> =>
    api.post('/admin/api/v1/proxy', { service, method, path, headers, body }),
}

export const eventSchemaApi = {
  list: (): Promise<any[]> => api.get('/admin/api/v1/event-schemas'),
}

export const grpcServiceApi = {
  list: (): Promise<any[]> => api.get('/admin/api/v1/grpc-services'),
}

// ---------------------------------------------------------------------------
// Platform optimization APIs (workspace/config/policy/quote/order/payment/
// integration/continuity/trace). All routed through the gateway/Vite proxy.
// ---------------------------------------------------------------------------

export const workspaceApi = {
  list: (): Promise<any[]> => api.get('/api/v1/workspaces'),
  session: (workspaceId: string): Promise<any> =>
    api.post(`/api/v1/workspaces/${encodeURIComponent(workspaceId)}/session`, {}),
  capabilities: (workspaceId: string, brandId?: string): Promise<any[]> =>
    api.get(`/api/v1/workspaces/${encodeURIComponent(workspaceId)}/capabilities`, {
      params: cleanParams({ brandId }),
    }),
  brands: (workspaceId: string): Promise<any[]> =>
    api.get(`/api/v1/workspaces/${encodeURIComponent(workspaceId)}/brands`),
  logout: (): Promise<any> => api.post('/api/v1/workspaces/logout', {}),
}

export const configApi = {
  effective: (params?: { tenantId?: string; maisonId?: string; channelType?: string; channelInstance?: string; boutiqueCode?: string }): Promise<any[]> =>
    api.get('/api/v1/config/effective', { params: cleanParams(params) }),
  detailed: (params?: { tenantId?: string; maisonId?: string; channelType?: string; channelInstance?: string; boutiqueCode?: string }): Promise<any[]> =>
    api.get('/api/v1/config/effective-detailed', { params: cleanParams(params) }),
  definitions: (): Promise<any[]> => api.get('/api/v1/config/definitions'),
  saveItem: (body: any): Promise<any> => api.put('/api/v1/config/items', body),
}

export const policyDecisionApi = {
  evaluate: (body: any): Promise<any> => api.post('/api/v1/policy-decisions/evaluate', body),
  compare: (body: any): Promise<any> => api.post('/api/v1/policy-decisions/compare', body),
}

export const policyReleaseApi = {
  list: (tenantId: string, maisonId: string): Promise<any[]> =>
    api.get('/api/v1/policy-releases', { params: { tenantId, maisonId } }),
  active: (tenantId: string, maisonId: string, params?: { marketId?: string; sellingEntityId?: string }): Promise<any> =>
    api.get('/api/v1/policy-releases/active', { params: cleanParams({ tenantId, maisonId, ...params }) }),
  get: (releaseNo: string, params?: { tenantId?: string; maisonId?: string }): Promise<any> =>
    api.get(`/api/v1/policy-releases/${encodeURIComponent(releaseNo)}`, { params: cleanParams(params) }),
  createDraft: (body: { tenantId: string; maisonId: string; contentJson: string; marketId?: string; sellingEntityId?: string; channel?: string; storeCode?: string }): Promise<any> =>
    api.post('/api/v1/policy-releases', body),
  validate: (releaseNo: string): Promise<any> =>
    api.post(`/api/v1/policy-releases/${encodeURIComponent(releaseNo)}/validate`, {}),
  approve: (releaseNo: string, comment?: string): Promise<any> =>
    api.post(`/api/v1/policy-releases/${encodeURIComponent(releaseNo)}/approve`, { comment }),
  reject: (releaseNo: string, reason: string): Promise<any> =>
    api.post(`/api/v1/policy-releases/${encodeURIComponent(releaseNo)}/reject`, { reason }),
  discard: (releaseNo: string): Promise<any> =>
    api.post(`/api/v1/policy-releases/${encodeURIComponent(releaseNo)}/discard`, {}),
  prepare: (releaseNo: string): Promise<any> =>
    api.post(`/api/v1/policy-releases/${encodeURIComponent(releaseNo)}/prepare`, {}),
  activate: (releaseNo: string, expiresAt?: string): Promise<any> =>
    api.post(`/api/v1/policy-releases/${encodeURIComponent(releaseNo)}/activate`, expiresAt ? { expiresAt } : {}),
  revoke: (releaseNo: string): Promise<any> =>
    api.post(`/api/v1/policy-releases/${encodeURIComponent(releaseNo)}/revoke`, {}),
  rollback: (body: { tenantId: string; maisonId: string; targetReleaseNo: string }): Promise<any> =>
    api.post('/api/v1/policy-releases/rollback', body),
  verify: (releaseNo: string, params?: { tenantId?: string; maisonId?: string }): Promise<any> =>
    api.get(`/api/v1/policy-releases/${encodeURIComponent(releaseNo)}/verify`, { params: cleanParams(params) }),
  audit: (releaseNo: string): Promise<any[]> =>
    api.get(`/api/v1/policy-releases/${encodeURIComponent(releaseNo)}/audit`),
}

export const referenceApi = {
  salesContext: (): Promise<any> => api.get('/api/v1/reference/sales-context'),
  options: (
    domain: 'customers' | 'products' | 'stores',
    params?: { q?: string; channel?: string; page?: number; size?: number },
  ): Promise<{ items: any[]; total: number; page: number; size: number; hasNext: boolean; source?: string }> =>
    api.get(`/api/v1/reference/options/${domain}`, { params: cleanParams(params) }),
}

export const cartApi = {
  create: (body: any, headers: Record<string, string>, idempotencyKey?: string): Promise<any> =>
    api.post('/api/v1/carts', body, {
      headers: { ...headers, ...(idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {}) },
    }),
  get: (id: number | string, headers: Record<string, string>): Promise<any> =>
    api.get(`/api/v1/carts/${id}`, { headers }),
  getByNo: (cartNo: string, headers: Record<string, string>): Promise<any> =>
    api.get(`/api/v1/carts/by-no/${encodeURIComponent(cartNo)}`, { headers }),
  items: (id: number | string, headers: Record<string, string>): Promise<any[]> =>
    api.get(`/api/v1/carts/${id}/items`, { headers }),
  lineLinks: (id: number | string, headers: Record<string, string>): Promise<any[]> =>
    api.get(`/api/v1/carts/${id}/line-links`, { headers }),
  update: (id: number | string, version: number, actions: any[], headers: Record<string, string>): Promise<any> =>
    api.post(`/api/v1/carts/${id}`, { actions }, { params: { version }, headers }),
  addItem: (cartNo: string, body: any, headers: Record<string, string>): Promise<any> =>
    api.post(`/api/v1/carts/${encodeURIComponent(cartNo)}/items`, body, { headers }),
  updateItem: (cartNo: string, lineId: string, qty: number, headers: Record<string, string>): Promise<any> =>
    api.put(`/api/v1/carts/${encodeURIComponent(cartNo)}/items/${encodeURIComponent(lineId)}`, { qty }, { headers }),
  removeItem: (cartNo: string, lineId: string, headers: Record<string, string>): Promise<any> =>
    api.delete(`/api/v1/carts/${encodeURIComponent(cartNo)}/items/${encodeURIComponent(lineId)}`, { headers }),
  splitCheckout: (id: number | string, lines: any[], headers: Record<string, string>, idempotencyKey: string): Promise<any> =>
    api.post(`/api/v1/carts/${id}/split-checkout`, { lines }, {
      headers: { ...headers, 'Idempotency-Key': idempotencyKey },
    }),
}

export const quoteApi = {
  priceBook: (): Promise<any[]> => api.get('/api/v1/quotes/price-book'),
  create: (body: any, config?: AxiosRequestConfig): Promise<any> =>
    api.post('/api/v1/quotes', body, config),
  get: (quoteNo: string, config?: AxiosRequestConfig): Promise<any> =>
    api.get(`/api/v1/quotes/${encodeURIComponent(quoteNo)}`, config),
}

export const commerceOrderApi = {
  create: (body: any, idempotencyKey: string, config?: AxiosRequestConfig): Promise<any> =>
    api.post('/api/v1/orders', body, {
      ...(config || {}),
      headers: { ...(config?.headers || {}), 'Idempotency-Key': idempotencyKey },
    }),
  get: async (orderNo: string, config?: AxiosRequestConfig): Promise<any> => {
    try {
      return await api.get(`/api/v1/orders/by-order-no/${encodeURIComponent(orderNo)}`, config)
    } catch (err: any) {
      const status = err?.response?.status
      if (status === 404 || status === 405 || status === 500) {
        return api.get(`/api/v1/orders/${encodeURIComponent(orderNo)}`, config)
      }
      throw err
    }
  },
}

export const continuityApi = {
  evaluate: (body: { failureType: string; quoteNo?: string; orderNo?: string; message?: string }): Promise<any> =>
    api.post('/api/v1/continuity/evaluate', body),
  list: (): Promise<any[]> => api.get('/api/v1/continuity/pending-requests'),
  create: (body: any, idempotencyKey?: string): Promise<any> =>
    api.post('/api/v1/continuity/pending-requests', body,
      idempotencyKey ? { headers: { 'Idempotency-Key': idempotencyKey } } : undefined),
  get: (requestNo: string): Promise<any> =>
    api.get(`/api/v1/continuity/pending-requests/${encodeURIComponent(requestNo)}`),
  resolve: (requestNo: string, status: string): Promise<any> =>
    api.post(`/api/v1/continuity/pending-requests/${encodeURIComponent(requestNo)}/resolve`, { status }),
}

export const traceApi = {
  query: (reference: string): Promise<any> =>
    api.get('/api/v1/traces', { params: { reference } }),
  recent: (params?: { limit?: number }): Promise<{ events: any[] }> =>
    api.get('/api/v1/traces/recent', { params: cleanParams(params) }),
  record: (body: any): Promise<any> => api.post('/api/v1/traces/events', body),
}

/**
 * Readiness of an external integration spoke as reported by Integration Service.
 * Values are authoritative backend facts; the console never infers or synthesizes them.
 */
export interface SpokeReadiness {
  key: string
  mode: 'disabled' | 'simulated' | 'live'
  enabled: boolean
  endpointConfigured: boolean
  credentialConfigured: boolean
  failClosed: boolean
}

export const integrationApi = {
  capabilities: (scope?: ApiWorkspaceScope): Promise<Record<string, any>> =>
    api.get('/api/v1/integrations/capabilities', withWorkspaceScope(scope)),
  spokes: (): Promise<{ spokes: SpokeReadiness[] }> =>
    api.get('/api/v1/integrations/spokes'),
  landscape: (params?: Record<string, any>, scope?: ApiWorkspaceScope): Promise<any[]> =>
    api.get('/api/v1/integrations/landscape', { params: cleanParams(params), ...withWorkspaceScope(scope) }),
  switchOms: (payload: {
    connectorId: string
    reason: string
    acknowledgeUnprobed?: boolean
    instanceId?: string
    environment?: string
  }, scope?: ApiWorkspaceScope): Promise<any> =>
    api.post('/api/v1/integrations/oms/switch', payload, withWorkspaceScope(scope)),
  omsEffective: (scope?: ApiWorkspaceScope): Promise<any> =>
    api.get('/api/v1/integrations/oms/effective', withWorkspaceScope(scope)),
  adapterEffective: (type: string, scope?: ApiWorkspaceScope): Promise<any> =>
    api.get(`/api/v1/integrations/adapters/${encodeURIComponent(type)}/effective`, withWorkspaceScope(scope)),
  adapterInterfaceCatalog: (): Promise<any[]> =>
    api.get('/api/v1/integrations/adapter-interfaces/catalog'),
  omsHistory: (scope?: ApiWorkspaceScope): Promise<any[]> =>
    api.get('/api/v1/integrations/oms/history', withWorkspaceScope(scope)),
  omsHistoryPage: (params?: {
    connectorId?: string
    operator?: string
    from?: string
    to?: string
    page?: number
    size?: number
  }, scope?: ApiWorkspaceScope): Promise<{ items: any[]; total: number; page: number; size: number; hasNext: boolean }> =>
    api.get('/api/v1/integrations/oms/history/page', { params: cleanParams(params), ...withWorkspaceScope(scope) }),
  omsHistoryExport: (params?: {
    connectorId?: string
    operator?: string
    from?: string
    to?: string
  }, scope?: ApiWorkspaceScope): Promise<Blob> =>
    api.get('/api/v1/integrations/oms/history/export', {
      params: cleanParams(params),
      responseType: 'blob',
      ...withWorkspaceScope(scope),
    }),
  operations: (params?: { connectorId?: string; action?: string; limit?: number }, scope?: ApiWorkspaceScope): Promise<any[]> =>
    api.get('/api/v1/integrations/operations', { params: cleanParams(params), ...withWorkspaceScope(scope) }),
  healthChecks: (params?: { connectorId?: string; limit?: number }, scope?: ApiWorkspaceScope): Promise<any[]> =>
    api.get('/api/v1/integrations/health/checks', { params: cleanParams(params), ...withWorkspaceScope(scope) }),
  setConnectorLifecycle: (connectorId: string, body: { instanceId?: string; environment?: string; action: 'enable' | 'disable'; reason: string; acknowledgeUnhealthy?: boolean }, scope?: ApiWorkspaceScope): Promise<any> =>
    api.post(`/api/v1/integrations/connectors/${encodeURIComponent(connectorId)}/lifecycle`, body, withWorkspaceScope(scope)),
  retireConnector: (connectorId: string, reason: string, scope?: ApiWorkspaceScope): Promise<any> =>
    api.post(`/api/v1/integrations/connectors/${encodeURIComponent(connectorId)}/retire`, { reason }, withWorkspaceScope(scope)),
  restoreConnector: (connectorId: string, reason: string, scope?: ApiWorkspaceScope): Promise<any> =>
    api.post(`/api/v1/integrations/connectors/${encodeURIComponent(connectorId)}/restore`, { reason }, withWorkspaceScope(scope)),
  connectorLifecycleHistory: (connectorId: string, limit?: number, scope?: ApiWorkspaceScope): Promise<any[]> =>
    api.get(`/api/v1/integrations/connectors/${encodeURIComponent(connectorId)}/lifecycle/history`, { params: cleanParams({ limit }), ...withWorkspaceScope(scope) }),
  bulkConnectorLifecycle: (body: { connectorIds: string[]; action: 'enable' | 'disable'; reason: string; acknowledgeUnhealthy?: boolean }, scope?: ApiWorkspaceScope): Promise<any> =>
    api.post('/api/v1/integrations/connectors/lifecycle/bulk', body, withWorkspaceScope(scope)),
  connectorConfig: (connectorId: string, scope?: ApiWorkspaceScope): Promise<any> =>
    api.get(`/api/v1/integrations/connectors/${encodeURIComponent(connectorId)}/config`, withWorkspaceScope(scope)),
  validateConnectorConfig: (body: Record<string, any>, scope?: ApiWorkspaceScope): Promise<any> =>
    api.post('/api/v1/integrations/connectors/config/validate', body, withWorkspaceScope(scope)),
  applyConnectorConfig: (body: Record<string, any>, scope?: ApiWorkspaceScope): Promise<any> =>
    api.post('/api/v1/integrations/connectors/config/apply', body, withWorkspaceScope(scope)),
  probeConnector: (connectorId: string, params?: { instanceId?: string; environment?: string }, scope?: ApiWorkspaceScope): Promise<any> =>
    api.post(`/api/v1/integrations/connectors/${encodeURIComponent(connectorId)}/probe`, undefined, {
      params: cleanParams(params),
      ...withWorkspaceScope(scope),
    }),
  probeAll: (environment?: string, scope?: ApiWorkspaceScope): Promise<any> =>
    api.post('/api/v1/integrations/connectors/probe', undefined, {
      params: cleanParams({ environment }),
      ...withWorkspaceScope(scope),
    }),
  masterDataStatus: (scope?: ApiWorkspaceScope): Promise<any> =>
    api.get('/api/v1/integrations/master-data/status', withWorkspaceScope(scope)),
  availability: (body: {
    sku: string
    quantity?: number
    simulateResult?: string
    channel?: string
    nodeCode?: string
    sellingEntityId?: string
    marketId?: string
  }, scope?: ApiWorkspaceScope): Promise<any> =>
    api.post('/api/v1/inventory/availability', body, withWorkspaceScope(scope)),
  cachedSellable: (params: { sku: string; channel?: string; nodeCode?: string; sellingEntityId?: string }, scope?: ApiWorkspaceScope): Promise<any> =>
    api.get('/api/v1/inventory/sellable', { params: cleanParams(params), ...withWorkspaceScope(scope) }),
  crmCustomer360: (customerId: string, refresh = false): Promise<any> =>
    api.get(`/api/v1/integrations/crm/customers/${encodeURIComponent(customerId)}/360`, { params: cleanParams({ refresh }) }),
  crmSyncConsent: (customerId: string, body: { status: 'GRANTED' | 'WITHDRAWN'; purpose?: string; channel?: string; evidence?: string }): Promise<any> =>
    api.post(`/api/v1/integrations/crm/customers/${encodeURIComponent(customerId)}/consent`, body),
  carrierTrackingEvents: (params?: { trackingNo?: string; anomalyOnly?: boolean }): Promise<any> =>
    api.get('/api/v1/integrations/carrier/tracking-events', { params: cleanParams(params) }),
  carrierAnomalies: (): Promise<any> =>
    api.get('/api/v1/integrations/carrier/anomalies'),
  marketplaceMirror: (params?: { recordType?: string; staleOnly?: boolean }): Promise<any> =>
    api.get('/api/v1/integrations/marketplace2/mirror', { params: cleanParams(params) }),
  marketplaceDiscrepancies: (): Promise<any> =>
    api.get('/api/v1/integrations/marketplace2/mirror/discrepancies'),
  syncMarketplaceMirror: (): Promise<any> =>
    api.post('/api/v1/integrations/marketplace2/mirror/sync', {}),
}

export const paymentIntentApi = {
  list: (params?: { quoteNo?: string; orderNo?: string; status?: string; search?: string }): Promise<any[]> =>
    api.get('/api/v1/payment-intents', { params: cleanParams(params) }),
  page: (params?: { quoteNo?: string; orderNo?: string; status?: string; search?: string; page?: number; size?: number }): Promise<{ content: any[]; total: number; page: number; size: number; hasNext: boolean }> =>
    api.get('/api/v1/payment-intents/page', { params: cleanParams(params) }),
  summary: (): Promise<any> =>
    api.get('/api/v1/payment-intents/summary'),
  get: (intentNo: string): Promise<any> =>
    api.get(`/api/v1/payment-intents/${encodeURIComponent(intentNo)}`),
  create: (body: any, idempotencyKey?: string): Promise<any> =>
    api.post('/api/v1/payment-intents', body,
      idempotencyKey ? { headers: { 'Idempotency-Key': idempotencyKey } } : undefined),
  attempt: (intentNo: string, body: { provider?: string; simulateResult?: string; queryResult?: string }, idempotencyKey?: string): Promise<any> =>
    api.post(`/api/v1/payment-intents/${encodeURIComponent(intentNo)}/attempts`, body,
      idempotencyKey ? { headers: { 'Idempotency-Key': idempotencyKey } } : undefined),
  query: (intentNo: string, body?: { queryResult?: string }): Promise<any> =>
    api.post(`/api/v1/payment-intents/${encodeURIComponent(intentNo)}/query`, body || {}),
}

export const paymentLegacyApi = {
  get: (id: number): Promise<any> => api.get(`/api/v1/payments/${id}`),
  list: (params?: { page?: number; size?: number; status?: string }): Promise<any> =>
    api.get('/api/v1/payments', { params: cleanParams(params) }),
}

export const authApi = {
  login: (username: string, password: string): Promise<{ success: boolean; token: string; userId: string; roles: string[]; expiresIn: number }> =>
    api.post('/admin/api/v1/auth/login', { username, password }),
  oidcStatus: (): Promise<{ enabled: boolean; ready: boolean; missing?: string[]; clientId?: string; pkce?: string; refreshRotation?: boolean }> =>
    api.get('/admin/api/v1/auth/oidc/status'),
  oidcAuthorize: (): Promise<{ authorizationUrl: string; state: string; pkce?: string; expiresAt?: string }> =>
    api.post('/admin/api/v1/auth/oidc/authorize', {}),
  oidcCallback: (body: { code: string; state: string }): Promise<{ token: string; refreshToken?: string; userId: string; username?: string; roles: string[]; expiresIn?: number; jti?: string }> =>
    api.post('/admin/api/v1/auth/oidc/callback', body),
  oidcRefresh: (refreshToken: string): Promise<any> =>
    api.post('/admin/api/v1/auth/oidc/refresh', { refreshToken }),
}

export const highRiskApprovalApi = {
  list: (params?: { page?: number; size?: number; status?: string }): Promise<any> =>
    api.get('/admin/api/v1/high-risk-approvals', { params: cleanParams(params) }),
  request: (body: any): Promise<any> => api.post('/admin/api/v1/high-risk-approvals', body),
  approve: (id: number, comment?: string): Promise<any> => api.post(`/admin/api/v1/high-risk-approvals/${id}/approve`, { comment }),
  reject: (id: number, comment?: string): Promise<any> => api.post(`/admin/api/v1/high-risk-approvals/${id}/reject`, { comment }),
  breakGlass: (body: any): Promise<any> => api.post('/admin/api/v1/high-risk-approvals/break-glass', body),
  anomalies: (): Promise<any> => api.get('/admin/api/v1/high-risk-approvals/anomalies'),
  expire: (): Promise<any> => api.post('/admin/api/v1/high-risk-approvals/expire', {}),
}

export const accessGovernanceApi = {
  evaluatePdp: (body: any): Promise<any> => api.post('/admin/api/v1/pdp/evaluate', body),
  listDelegations: (): Promise<any[]> => api.get('/admin/api/v1/pdp/delegations'),
  createDelegation: (body: any): Promise<any> => api.post('/admin/api/v1/pdp/delegations', body),
  revokeDelegation: (delegationNo: string): Promise<any> =>
    api.post(`/admin/api/v1/pdp/delegations/${encodeURIComponent(delegationNo)}/revoke`, {}),
  listAccessReviews: (): Promise<any[]> => api.get('/admin/api/v1/access-reviews'),
  getAccessReview: (campaignNo: string): Promise<any> => api.get(`/admin/api/v1/access-reviews/${encodeURIComponent(campaignNo)}`),
  createAccessReview: (body: any): Promise<any> => api.post('/admin/api/v1/access-reviews', body),
  certifyAccessReviewItem: (itemId: number, note?: string): Promise<any> =>
    api.post(`/admin/api/v1/access-reviews/items/${itemId}/certify`, { note }),
  revokeAccessReviewItem: (itemId: number, note?: string): Promise<any> =>
    api.post(`/admin/api/v1/access-reviews/items/${itemId}/revoke`, { note }),
  listSessions: (): Promise<any> => api.get('/admin/api/v1/auth/sessions'),
  revokeSession: (jti: string, reason?: string): Promise<any> =>
    api.post(`/admin/api/v1/auth/sessions/${encodeURIComponent(jti)}/revoke`, { reason }),
}

export const runtimeFeatureFlagApi = {
  list: (): Promise<any[]> => api.get('/api/v1/feature-flags'),
  upsert: (body: any): Promise<any> => api.post('/api/v1/feature-flags', body),
  evaluate: (params: { flagKey: string; channel?: string; userId?: string }): Promise<any> =>
    api.get('/api/v1/feature-flags/evaluate', { params: cleanParams(params) }),
  history: (flagKey?: string): Promise<any[]> => api.get('/api/v1/feature-flags/history', { params: cleanParams({ flagKey }) }),
  rollback: (body: { flagKey: string; channel?: string; versionNo: number; maisonId?: string }): Promise<any> =>
    api.post('/api/v1/feature-flags/rollback', body),
  drift: (): Promise<any> => api.get('/api/v1/feature-flags/drift'),
}

export const privacyApi = {
  registerSubject: (body: any): Promise<any> => api.post('/admin/api/v1/privacy/subjects', body),
  status: (customerId?: string): Promise<any> => api.get('/admin/api/v1/privacy/status', { params: cleanParams({ customerId }) }),
  setLegalHold: (customerId: string, reason: string): Promise<any> =>
    api.post(`/admin/api/v1/privacy/subjects/${encodeURIComponent(customerId)}/legal-hold`, { reason }),
  releaseLegalHold: (id: number, note?: string): Promise<any> =>
    api.post(`/admin/api/v1/privacy/legal-holds/${id}/release`, { note }),
  erase: (customerId: string, reason?: string): Promise<any> =>
    api.post(`/admin/api/v1/privacy/subjects/${encodeURIComponent(customerId)}/erase`, { reason }),
}

export const consentApi = {
  list: (params?: { subject?: string; channel?: string; recipient?: string; purpose?: string }): Promise<any[]> =>
    api.get('/api/v1/consent/records', { params: cleanParams(params) }),
  upsert: (body: any): Promise<any> => api.post('/api/v1/consent/records', body),
  withdraw: (body: any): Promise<any> => api.post('/api/v1/consent/withdraw', body),
  propagation: (subject?: string): Promise<any[]> =>
    api.get('/api/v1/consent/propagation', { params: cleanParams({ subject }) }),
  check: (params: { channel: string; recipient: string; purpose?: string }): Promise<any> =>
    api.get('/api/v1/consent/check', { params: cleanParams(params) }),
}

export const ciamApi = {
  requestOtp: (body: any): Promise<any> => api.post('/api/v1/identity/ciam/otp/request', body),
  verifyOtp: (body: any): Promise<any> => api.post('/api/v1/identity/ciam/otp/verify', body),
  sessions: (customerId: string): Promise<any[]> => api.get('/api/v1/identity/ciam/sessions', { params: { customerId } }),
  checkSession: (sessionId: string): Promise<any> => api.get(`/api/v1/identity/ciam/sessions/${encodeURIComponent(sessionId)}/check`),
  revokeSession: (sessionId: string, reason?: string): Promise<any> =>
    api.post(`/api/v1/identity/ciam/sessions/${encodeURIComponent(sessionId)}/revoke`, { reason }),
  deleteCustomer: (customerId: string): Promise<any> =>
    api.post(`/api/v1/identity/ciam/customers/${encodeURIComponent(customerId)}/delete`, {}),
}

export const channelIdentityApi = {
  listClients: (): Promise<any[]> => api.get('/api/v1/identity/access/clients'),
  createClient: (body: any): Promise<any> => api.post('/api/v1/identity/access/clients', body),
  revokeClient: (clientId: string): Promise<any> => api.post(`/api/v1/identity/access/clients/${encodeURIComponent(clientId)}/revoke`, {}),
  validateClient: (body: any): Promise<any> => api.post('/api/v1/identity/access/validate', body),
  listDevices: (): Promise<any[]> => api.get('/api/v1/identity/access/devices'),
  bindDevice: (body: any): Promise<any> => api.post('/api/v1/identity/access/devices', body),
  revokeDevice: (deviceId: string): Promise<any> => api.post(`/api/v1/identity/access/devices/${encodeURIComponent(deviceId)}/revoke`, {}),
  validateDevice: (body: any): Promise<any> => api.post('/api/v1/identity/access/devices/validate', body),
  listPartners: (): Promise<any[]> => api.get('/api/v1/identity/access/partners'),
  registerPartner: (body: any): Promise<any> => api.post('/api/v1/identity/access/partners', body),
  approvePartner: (partnerId: string): Promise<any> => api.post(`/api/v1/identity/access/partners/${encodeURIComponent(partnerId)}/approve`, {}),
  suspendPartner: (partnerId: string): Promise<any> => api.post(`/api/v1/identity/access/partners/${encodeURIComponent(partnerId)}/suspend`, {}),
  offboardPartner: (partnerId: string): Promise<any> => api.post(`/api/v1/identity/access/partners/${encodeURIComponent(partnerId)}/offboard`, {}),
}

export const myAccessApi = {
  status: (): Promise<any> => api.get('/api/v1/identity/myaccess/status'),
  reconcile: (body?: any): Promise<any> => api.post('/api/v1/identity/myaccess/reconcile', body || {}),
}

export const notificationGovernanceApi = {
  list: (templateCode?: string): Promise<any[]> =>
    api.get('/api/v1/notifications/templates', { params: cleanParams({ templateCode }) }),
  createDraft: (body: any): Promise<any> => api.post('/api/v1/notifications/templates', body),
  approve: (id: number): Promise<any> => api.post(`/api/v1/notifications/templates/${id}/approve`, {}),
  activate: (id: number): Promise<any> => api.post(`/api/v1/notifications/templates/${id}/activate`, {}),
}

export const customizationApi = {
  options: (sku: string): Promise<any> => api.get('/api/v1/customization/options', { params: { sku } }),
  validate: (body: any): Promise<any> => api.post('/api/v1/customization/validate', body),
  confirm: (body: any): Promise<any> => api.post('/api/v1/customization/confirm', body),
  get: (requestNo: string): Promise<any> => api.get(`/api/v1/customization/requests/${encodeURIComponent(requestNo)}`),
  compensate: (requestNo: string, body?: { reason?: string }): Promise<any> =>
    api.post(`/api/v1/customization/requests/${encodeURIComponent(requestNo)}/compensate`, body || {}),
}

export const inventoryReservationAdminApi = {
  list: (params?: { orderNo?: string }): Promise<any> =>
    api.get('/api/v1/inventory/reservations', { params: cleanParams(params) }),
  reserve: (body: any): Promise<any> => api.post('/api/v1/inventory/reservations/reserve', body),
  release: (body: any): Promise<any> => api.post('/api/v1/inventory/reservations/release', body),
  convert: (body: any): Promise<any> => api.post('/api/v1/inventory/reservations/convert', body),
  adjust: (body: any): Promise<any> => api.post('/api/v1/inventory/reservations/adjust', body),
  expire: (): Promise<any> => api.post('/api/v1/inventory/reservations/expire', {}),
  reconcile: (body?: any): Promise<any> => api.post('/api/v1/inventory/reservations/reconcile', body || {}),
}

export default api
