import axios, { CanceledError, type InternalAxiosRequestConfig } from 'axios'
import { getSessionRevision, getToken, getUserId, getUserRoles, renewToken, shouldRenewToken, updateLastActivity, clearAuth } from './auth'

const API_BASE = (import.meta as any).env?.VITE_API_BASE || 'http://localhost:8104'

const api = axios.create({
  baseURL: API_BASE,
  timeout: 10000,
  headers: {
    'Content-Type': 'application/json',
  },
})

const requestSessions = new WeakMap<InternalAxiosRequestConfig, number>()

function belongsToCurrentSession(config: InternalAxiosRequestConfig): boolean {
  return requestSessions.get(config) === getSessionRevision()
}

api.interceptors.request.use((config) => {
  updateLastActivity()
  if (shouldRenewToken(getToken())) {
    renewToken()
  }
  const token = getToken()
  const userId = getUserId()
  const roles = getUserRoles()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  if (userId) {
    config.headers['X-User-Id'] = userId
  }
  if (roles.length > 0) {
    config.headers['X-Roles'] = roles.join(',')
  }
  requestSessions.set(config, getSessionRevision())
  return config
}, undefined, { synchronous: true })

api.interceptors.response.use(
  (response) => {
    if (!belongsToCurrentSession(response.config)) throw new CanceledError('Admin session changed')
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
    if (axios.isAxiosError(error) && error.config && !belongsToCurrentSession(error.config)) {
      return Promise.reject(new CanceledError('Admin session changed'))
    }
    if (axios.isAxiosError(error) && error.config
        && (error.response?.status === 401 || error.response?.status === 403)) {
      clearAuth()
      window.location.href = '/login'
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
  createdAt: string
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
}

export const inventoryApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/inventory', { params: cleanParams(params) }),
}

export const customerApi = {
  list: (params?: { page?: number; size?: number; q?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/customers', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/customers', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/customers/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/customers/${id}`),
}

export const productApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/products', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/products', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/products/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/products/${id}`),
}

export const campaignApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/campaigns', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/campaigns', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/campaigns/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/campaigns/${id}`),
}

export const afterSalesApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/after-sales', { params: cleanParams(params) }),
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
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/compliance-rules', { params: cleanParams(params) }),
  create: (body: any): Promise<any> => api.post('/admin/api/v1/compliance-rules', body),
  update: (id: number, body: any): Promise<any> => api.put(`/admin/api/v1/compliance-rules/${id}`, body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/compliance-rules/${id}`),
}

export const referentialApi = {
  list: (params?: { page?: number; size?: number; category?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/referentials', { params: cleanParams(params) }),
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
  list: (params?: { page?: number; size?: number; status?: string }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/approvals', { params: cleanParams(params) }),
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
}

export const searchApi = {
  global: (q: string): Promise<{ orders: any[]; customers: any[]; products: any[] }> =>
    api.get('/admin/api/v1/search/global', { params: { q } }),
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
  definitions: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/sagas/definitions', { params: cleanParams(params) }),
  definitionDetail: (type: string): Promise<any> =>
    api.get(`/admin/api/v1/sagas/definitions/${type}`),
  saveDefinition: (type: string, yaml: string): Promise<any> =>
    api.post(`/admin/api/v1/sagas/definitions/${type}`, { yaml }),
  deleteDefinition: (type: string): Promise<any> =>
    api.delete(`/admin/api/v1/sagas/definitions/${type}`),
}

export const riskReviewApi = {
  list: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/orders/risk-review', { params: cleanParams(params) }),
  decision: (id: number, decision: 'APPROVE' | 'REJECT', reason?: string): Promise<any> =>
    api.post(`/admin/api/v1/orders/${id}/risk-decision`, { decision, reason }),
}

export const auditApi = {
  list: (params?: { entityType?: string; entityId?: string; operator?: string; startDate?: string; endDate?: string; page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/audit-logs', { params: cleanParams(params) }),
}

export const dcApi = {
  infrastructure: (): Promise<Record<string, { status: string; detail: string; responseTimeMs: number }>> =>
    api.get('/admin/api/v1/health/infrastructure'),
}

export const serviceRegistryApi = {
  listServices: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/services', { params: cleanParams(params) }),
  getServiceDetail: (name: string): Promise<any> =>
    api.get(`/admin/api/v1/services/${encodeURIComponent(name)}`),
  getDependenciesYaml: (): Promise<{ yaml: string; path: string }> =>
    api.get('/admin/api/v1/services/dependencies'),
  saveDependenciesYaml: (yaml: string): Promise<any> =>
    api.post('/admin/api/v1/services/dependencies', { yaml }),
  validateDependenciesYaml: (yaml: string): Promise<{ valid: boolean; message: string }> =>
    api.post('/admin/api/v1/services/dependencies/validate', { yaml }),
  listDependencies: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/services/dependencies/list', { params: cleanParams(params) }),
}

export const mqApi = {
  queues: (params?: { page?: number; size?: number }): Promise<PageResult<any>> =>
    api.get('/admin/api/v1/mq/queues', { params: cleanParams(params) }),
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
  create: (body: any): Promise<any> => api.post('/admin/api/v1/permissions', body),
  delete: (id: number): Promise<any> => api.delete(`/admin/api/v1/permissions/${id}`),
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

export default api
