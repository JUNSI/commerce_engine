import { useEffect, useId, useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import {
  AlertTriangle,
  ArrowLeft,
  ChevronDown,
  ChevronRight,
  Globe,
  Play,
  RefreshCw,
  Workflow,
  X,
} from 'lucide-react'
import type { ApiEndpoint, ApiGroup, ApiParam, ApiResponse, ApiSchemaField } from '@/data/apiData'
import { STATIC_REFERENCE_SNAPSHOT } from '@/data/apiData'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import Card from '@/components/ui/Card'
import IconButton from '@/components/ui/IconButton'
import PageState from '@/components/PageState'
import { formatDateTime } from '@/utils/format'
import SagaFlowViewer from '@/components/saga-designer/SagaFlowViewer'
import { usePermission } from '@/hooks/usePermission'
import { useApiCatalog } from './useApiCatalog'
import {
  sanitizeDescription,
  schemaFieldsFromExample,
} from './devportalUtils'

const methodColors: Record<string, string> = {
  GET: 'border-status-success-border bg-status-success-bg text-status-success',
  POST: 'border-status-info-border bg-status-info-bg text-status-info',
  PUT: 'border-status-warning-border bg-status-warning-bg text-status-warning',
  DELETE: 'border-status-error-border bg-status-error-bg text-status-error',
  PATCH: 'border-status-info-border bg-status-info-bg text-status-info',
}

function statusTone(status: string): 'success' | 'warning' | 'info' | 'default' {
  if (status === 'stable') return 'success'
  if (status === 'beta') return 'warning'
  if (status === 'draft') return 'info'
  return 'default'
}

function formatUpdatedAt(value: string | null): string {
  if (!value) return '—'
  if (/^\d{4}-\d{2}-\d{2}$/.test(value)) return value
  return formatDateTime(value, { dateOnly: false })
}

function filterGroups(groups: ApiGroup[], rawQuery: string): ApiGroup[] {
  const query = rawQuery.trim().toLowerCase()
  if (!query) return groups
  return groups
    .map((group) => {
      const groupMatches = [group.name, group.id, group.description, group.version, group.status]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(query))
      if (groupMatches) return group
      const endpoints = group.endpoints.filter((ep) => {
        const haystack = [
          ep.method,
          ep.path,
          ep.summary,
          ep.description || '',
          ...(ep.parameters || []).map((p) => `${p.name} ${p.description || ''}`),
        ]
        return haystack.some((value) => value.toLowerCase().includes(query))
      })
      return { ...group, endpoints }
    })
    .filter((group) => group.endpoints.length > 0)
}

function SchemaFieldsTable({ fields }: { fields: ApiSchemaField[] }) {
  const { t } = useTranslation()
  if (!fields || fields.length === 0) return null
  return (
    <div className="overflow-x-auto rounded-md border border-surface-border min-w-0">
      <table className="w-full min-w-[520px] text-sm">
        <thead className="bg-surface-subtle text-surface-secondary text-xs font-semibold uppercase">
          <tr>
            <th className="px-3 py-2 text-left">{t('devportal.fieldName', { defaultValue: '字段' })}</th>
            <th className="px-3 py-2 text-left">{t('devportal.paramType', { defaultValue: '类型' })}</th>
            <th className="px-3 py-2 text-left">{t('devportal.required', { defaultValue: '必填' })}</th>
            <th className="px-3 py-2 text-left">{t('devportal.paramDescription', { defaultValue: '描述' })}</th>
            <th className="px-3 py-2 text-left">{t('devportal.exampleShort', { defaultValue: '示例' })}</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-surface-border">
          {fields.map((field, idx) => (
            <tr key={`${field.name}-${idx}`} className="hover:bg-surface-subtle/60">
              <td className="px-3 py-2 font-mono text-xs text-surface-ink break-all">{field.name}</td>
              <td className="px-3 py-2 text-xs text-surface-secondary">{field.type}</td>
              <td className="px-3 py-2">
                {field.required ? (
                  <Badge tone="danger" size="sm">{t('common.required', { defaultValue: '必填' })}</Badge>
                ) : (
                  <span className="text-xs text-surface-muted">{t('common.optional', { defaultValue: '选填' })}</span>
                )}
              </td>
              <td className="px-3 py-2 text-xs text-surface-secondary break-words">{field.description || '—'}</td>
              <td className="px-3 py-2 text-xs font-mono text-surface-secondary break-all max-w-[220px]">
                {field.example ?? '—'}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function ParamTable({ params }: { params?: ApiParam[] }) {
  const { t } = useTranslation()
  if (!params || params.length === 0) {
    return (
      <p className="text-sm text-surface-muted italic">
        {t('devportal.noParameters', { defaultValue: '无参数' })}
      </p>
    )
  }
  return (
    <div className="overflow-x-auto rounded-md border border-surface-border min-w-0">
      <table className="w-full min-w-[520px] text-sm">
        <thead className="bg-surface-subtle text-surface-secondary text-xs font-semibold uppercase">
          <tr>
            <th className="px-3 py-2 text-left">{t('devportal.paramName', { defaultValue: '名称' })}</th>
            <th className="px-3 py-2 text-left">{t('devportal.paramIn', { defaultValue: '位置' })}</th>
            <th className="px-3 py-2 text-left">{t('devportal.paramType', { defaultValue: '类型' })}</th>
            <th className="px-3 py-2 text-left">{t('devportal.required', { defaultValue: '必填' })}</th>
            <th className="px-3 py-2 text-left">{t('devportal.paramDescription', { defaultValue: '描述' })}</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-surface-border">
          {params.map((p) => (
            <tr key={`${p.in}-${p.name}`} className="hover:bg-surface-subtle/60">
              <td className="px-3 py-2 font-mono text-xs text-surface-ink break-all">{p.name}</td>
              <td className="px-3 py-2 text-xs text-surface-secondary">{p.in}</td>
              <td className="px-3 py-2 text-xs text-surface-secondary">
                {p.type}
                {p.enum && p.enum.length > 0 && (
                  <span className="text-surface-muted ml-1">[{p.enum.join(', ')}]</span>
                )}
              </td>
              <td className="px-3 py-2">
                {p.required ? (
                  <Badge tone="danger" size="sm">{t('common.required', { defaultValue: '必填' })}</Badge>
                ) : (
                  <span className="text-xs text-surface-muted">{t('common.optional', { defaultValue: '选填' })}</span>
                )}
              </td>
              <td className="px-3 py-2 text-xs text-surface-secondary break-words">{p.description || '—'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function ResponseTable({ responses }: { responses: ApiResponse[] }) {
  const { t } = useTranslation()
  if (!responses || responses.length === 0) {
    return <p className="text-sm text-surface-muted">{t('common.noData', { defaultValue: '暂无数据' })}</p>
  }
  return (
    <div className="space-y-2">
      {responses.map((r) => (
        <div key={r.code} className="flex items-start gap-3 p-3 rounded-md bg-surface-subtle border border-surface-border min-w-0">
          <Badge
            tone={
              r.code.startsWith('2')
                ? 'success'
                : r.code.startsWith('3')
                  ? 'info'
                  : r.code.startsWith('4')
                    ? 'warning'
                    : 'danger'
            }
          >
            {r.code}
          </Badge>
          <div className="flex-1 min-w-0 space-y-2">
            <p className="text-sm text-surface-ink break-words">{r.description || '—'}</p>
            {r.example && (
              <pre className="text-xs font-mono text-surface-ink bg-surface-card p-3 rounded-md border border-surface-border overflow-x-auto max-w-full">
                {r.example}
              </pre>
            )}
            {r.fields && r.fields.length > 0 && <SchemaFieldsTable fields={r.fields} />}
          </div>
        </div>
      ))}
    </div>
  )
}

function EndpointRow({
  ep,
  onSelect,
  isActive,
}: {
  ep: ApiEndpoint
  onSelect: () => void
  isActive: boolean
}) {
  return (
    <button
      type="button"
      onClick={onSelect}
      aria-current={isActive ? 'true' : undefined}
      className={`w-full text-left px-4 py-3 min-h-[44px] border-b border-surface-border last:border-b-0 hover:bg-surface-subtle transition-colors flex items-start gap-2.5 focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info/50 ${
        isActive ? 'bg-status-info-bg' : ''
      }`}
    >
      <span
        className={`text-xs font-bold px-1.5 py-0.5 rounded border flex-shrink-0 ${methodColors[ep.method] || methodColors.PATCH}`}
      >
        {ep.method}
      </span>
      <span className="min-w-0 flex-1">
        <span className="block text-xs font-mono text-surface-secondary break-all">{ep.path}</span>
        <span className="block text-sm text-surface-ink break-words mt-0.5">{ep.summary}</span>
      </span>
    </button>
  )
}

export default function ApiCatalog({ onTryItOut }: { onTryItOut?: (group: ApiGroup, ep: ApiEndpoint) => void }) {
  const { t } = useTranslation()
  const canUsePlayground = usePermission('dp:api:playground')
  const searchId = useId()
  const tryHintId = useId()
  const {
    groups,
    mode,
    loading,
    error,
    progress,
    lastUpdated,
    hasLoadedDynamic,
    loadDynamic,
    useStatic,
  } = useApiCatalog()
  const [searchParams] = useSearchParams()
  const [expandedGroups, setExpandedGroups] = useState<Set<string>>(new Set())
  const [selected, setSelected] = useState<{ groupId: string; method: string; path: string } | null>(null)
  const [search, setSearch] = useState(() => searchParams.get('query') || searchParams.get('q') || '')
  const [mobileDetail, setMobileDetail] = useState(false)

  useEffect(() => {
    const queryParam = searchParams.get('query') || searchParams.get('q')
    if (queryParam !== null) setSearch(queryParam)
  }, [searchParams])

  useEffect(() => {
    if (groups.length === 0) return
    setExpandedGroups((prev) => {
      const next = new Set([...prev].filter((id) => groups.some((group) => group.id === id)))
      if (next.size === 0) next.add(groups[0].id)
      return next
    })
  }, [groups])

  const filteredGroups = useMemo(() => filterGroups(groups, search), [groups, search])

  useEffect(() => {
    if (!search.trim() || filteredGroups.length === 0) return
    setExpandedGroups((prev) => {
      if (filteredGroups.every((group) => prev.has(group.id))) return prev
      const next = new Set(prev)
      filteredGroups.forEach((group) => next.add(group.id))
      return next
    })
  }, [search, filteredGroups])

  const selectedGroup = selected ? groups.find((group) => group.id === selected.groupId) || null : null
  const selectedEp =
    selectedGroup && selected
      ? selectedGroup.endpoints.find(
          (ep) => ep.method === selected.method && ep.path === selected.path,
        ) || null
      : null
  const selectedEndpoint = selectedGroup && selectedEp ? { group: selectedGroup, ep: selectedEp } : null

  const totalEndpointCount = filteredGroups.reduce((sum, group) => sum + group.endpoints.length, 0)

  const toggleGroup = (id: string) => {
    setExpandedGroups((prev) => {
      const next = new Set(prev)
      if (next.has(id)) next.delete(id)
      else next.add(id)
      return next
    })
  }

  const selectEndpoint = (group: ApiGroup, ep: ApiEndpoint) => {
    setSelected({ groupId: group.id, method: ep.method, path: ep.path })
    setMobileDetail(true)
  }

  const staticBannerText = t('devportal.staticReferenceBanner', {
    source: STATIC_REFERENCE_SNAPSHOT.source,
    date: formatUpdatedAt(lastUpdated || STATIC_REFERENCE_SNAPSHOT.updatedAt),
    defaultValue: `静态参考快照 · 来源：${STATIC_REFERENCE_SNAPSHOT.source} · 最后更新：${formatUpdatedAt(lastUpdated || STATIC_REFERENCE_SNAPSHOT.updatedAt)}`,
  })
  const dynamicBannerText = t('devportal.dynamicReferenceBanner', {
    count: groups.reduce((sum, group) => sum + group.endpoints.length, 0),
    date: formatUpdatedAt(lastUpdated),
    defaultValue: `OpenAPI 动态发现（${groups.reduce((sum, group) => sum + group.endpoints.length, 0)} 个端点）· 更新于 ${formatUpdatedAt(lastUpdated)}`,
  })

  const requestBodyFields =
    selectedEndpoint?.ep.requestBody?.fields && selectedEndpoint.ep.requestBody.fields.length > 0
      ? selectedEndpoint.ep.requestBody.fields
      : schemaFieldsFromExample(selectedEndpoint?.ep.requestBody?.example)

  return (
    <div className="space-y-3 min-w-0">
      {error && (
        <div
          role="alert"
          className="flex flex-wrap items-center gap-2 px-3 py-2 rounded-md border border-status-error-border bg-status-error-bg text-status-error text-xs"
        >
          <AlertTriangle className="w-4 h-4 shrink-0" aria-hidden="true" />
          <span className="min-w-0 break-words">{error}</span>
          <div className="ml-auto flex flex-wrap items-center gap-2">
            <Button variant="secondary" size="sm" loading={loading} onClick={loadDynamic}>
              <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
              {t('devportal.retryDynamic', { defaultValue: '重试动态目录' })}
            </Button>
            <Button variant="secondary" size="sm" onClick={useStatic}>
              {t('devportal.viewStaticDocs', { defaultValue: '查看静态文档' })}
            </Button>
          </div>
        </div>
      )}

      {mode === 'static' ? (
        <div
          role="status"
          className="flex flex-wrap items-center gap-2 px-3 py-2 rounded-md border border-status-warning-border bg-status-warning-bg text-status-warning text-xs"
        >
          <span className="w-1.5 h-1.5 rounded-full bg-current shrink-0" aria-hidden="true" />
          <span className="min-w-0 break-words">{staticBannerText}</span>
          <span className="min-w-0 break-words opacity-90">
            {t('devportal.staticReferenceNotLive', { defaultValue: '非实时注册表' })}
          </span>
        </div>
      ) : (
        <div
          role="status"
          className="flex flex-wrap items-center gap-2 px-3 py-2 rounded-md border border-status-success-border bg-status-success-bg text-status-success text-xs"
        >
          <span className="w-1.5 h-1.5 rounded-full bg-current shrink-0" aria-hidden="true" />
          <span className="min-w-0 break-words">{dynamicBannerText}</span>
          <button
            type="button"
            onClick={useStatic}
            className="ml-auto underline hover:no-underline min-h-[36px] px-1 focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 rounded"
          >
            {t('devportal.viewStaticDocs', { defaultValue: '查看静态文档' })}
          </button>
        </div>
      )}

      {loading && progress && (
        <div role="status" aria-live="polite" className="text-xs text-surface-muted flex items-center gap-2">
          <RefreshCw className="w-3.5 h-3.5 animate-spin" aria-hidden="true" />
          {t('devportal.loadingProgress', {
            done: progress.done,
            total: progress.total,
            defaultValue: `正在加载服务 OpenAPI：${progress.done}/${progress.total}`,
          })}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-[360px_minmax(0,1fr)] xl:grid-cols-[420px_minmax(0,1fr)] gap-4 items-start min-w-0">
        <div
          className={`${
            mobileDetail ? 'hidden lg:flex' : 'flex'
          } flex-col min-w-0 bg-surface-card rounded-md border border-surface-border overflow-hidden`}
        >
          <div className="p-3 border-b border-surface-border flex items-center gap-2">
            <div className="relative flex-1 min-w-0">
              <label htmlFor={searchId} className="sr-only">
                {t('devportal.searchApis', { defaultValue: '搜索 API...' })}
              </label>
              <input
                id={searchId}
                type="search"
                placeholder={t('devportal.searchApis', { defaultValue: '搜索 API...' })}
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                className="w-full min-h-[40px] pl-3 pr-11 py-2 text-sm rounded-md border border-surface-border-strong bg-surface-card text-surface-ink placeholder:text-surface-muted/70 focus:outline-none focus:ring-2 focus:ring-status-info/30 focus:border-primary-500"
              />
              {search && (
                <button
                  type="button"
                  onClick={() => setSearch('')}
                  aria-label={t('devportal.clearSearch', { defaultValue: '清除搜索' })}
                  className="absolute right-0 top-1/2 -translate-y-1/2 inline-flex items-center justify-center w-10 h-10 rounded-md text-surface-muted hover:text-surface-ink hover:bg-surface-subtle"
                >
                  <X className="w-4 h-4" aria-hidden="true" />
                </button>
              )}
            </div>
            <IconButton
              label={mode === 'dynamic' ? t('devportal.refreshDynamic', { defaultValue: '刷新动态目录' }) : t('devportal.loadDynamic', { defaultValue: '加载动态目录' })}
              onClick={loadDynamic}
              disabled={loading}
            >
              <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} aria-hidden="true" />
            </IconButton>
          </div>

          {search.trim() && (
            <div role="status" className="px-3 py-2 border-b border-surface-border text-xs text-surface-secondary">
              {t('devportal.searchResultCount', {
                endpoints: totalEndpointCount,
                groups: filteredGroups.length,
                defaultValue: `找到 ${totalEndpointCount} 个端点（${filteredGroups.length} 个服务）`,
              })}
            </div>
          )}

          <div className="flex-1 min-w-0">
            {loading && groups.length === 0 && (
              <div className="p-4">
                <PageState
                  state="loading"
                  compact
                  title={t('devportal.loadingApis', { defaultValue: '正在加载 API...' })}
                />
              </div>
            )}
            {!loading && groups.length === 0 && (
              <div className="p-4">
                <PageState
                  state="empty"
                  compact
                  title={t('devportal.noApisLoaded', { defaultValue: '暂无已加载 API' })}
                  description={error || undefined}
                  onRetry={loadDynamic}
                />
                <div className="flex justify-center">
                  <Button variant="secondary" size="sm" onClick={useStatic}>
                    {t('devportal.viewStaticDocs', { defaultValue: '查看静态文档' })}
                  </Button>
                </div>
              </div>
            )}
            {groups.length > 0 && filteredGroups.length === 0 && (
              <div className="p-4">
                <PageState
                  state="empty"
                  compact
                  title={t('devportal.noSearchResultsApis', { defaultValue: '未找到匹配的 API' })}
                  description={t('devportal.noSearchResultsHint', {
                    query: search.trim(),
                    defaultValue: `没有端点匹配“${search.trim()}”，请尝试其他方法、路径或关键词。`,
                  })}
                />
                <div className="flex justify-center mt-2">
                  <Button variant="secondary" size="sm" onClick={() => setSearch('')}>
                    {t('devportal.clearSearch', { defaultValue: '清除搜索' })}
                  </Button>
                </div>
              </div>
            )}
            {filteredGroups.map((group) => {
              const isExpanded = expandedGroups.has(group.id) || Boolean(search.trim())
              return (
                <div key={group.id} className="border-b border-surface-border last:border-b-0">
                  <button
                    type="button"
                    onClick={() => toggleGroup(group.id)}
                    aria-expanded={isExpanded}
                    aria-controls={`api-group-${group.id}`}
                    className="w-full flex items-center gap-2 px-3 py-2.5 min-h-[44px] text-left text-sm font-semibold text-surface-ink hover:bg-surface-subtle transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info/50"
                  >
                    {isExpanded ? (
                      <ChevronDown className="w-4 h-4 text-surface-muted shrink-0" aria-hidden="true" />
                    ) : (
                      <ChevronRight className="w-4 h-4 text-surface-muted shrink-0" aria-hidden="true" />
                    )}
                    <span className="min-w-0 truncate">{group.name}</span>
                    <Badge tone={statusTone(group.status)} size="sm">
                      {group.status === 'unknown'
                        ? t('devportal.statusUnknown', { defaultValue: '未声明' })
                        : group.status}
                    </Badge>
                    <span className="ml-auto text-xs text-surface-muted shrink-0">{group.endpoints.length}</span>
                  </button>
                  {isExpanded && (
                    <div id={`api-group-${group.id}`}>
                      {group.endpoints.map((ep, idx) => {
                        const isActive =
                          selectedEndpoint?.group.id === group.id &&
                          selectedEndpoint?.ep.method === ep.method &&
                          selectedEndpoint?.ep.path === ep.path
                        return (
                          <EndpointRow
                            key={`${ep.method}-${ep.path}-${idx}`}
                            ep={ep}
                            isActive={isActive}
                            onSelect={() => selectEndpoint(group, ep)}
                          />
                        )
                      })}
                    </div>
                  )}
                </div>
              )
            })}
          </div>

          {groups.length > 0 && mode === 'dynamic' && (
            <div className="px-3 py-2 border-t border-surface-border flex flex-wrap items-center justify-between gap-2 text-xs text-surface-muted">
              <span>
                {t('devportal.dynamicModeActive', { defaultValue: '动态模式：数据来自后端' })}
              </span>
              {hasLoadedDynamic && (
                <span>
                  {t('devportal.totalServices', {
                    count: groups.length,
                    defaultValue: `共 ${groups.length} 个服务`,
                  })}
                </span>
              )}
            </div>
          )}
        </div>

        <div className={`${mobileDetail ? 'block' : 'hidden lg:block'} min-w-0`}>
          <Button
            variant="ghost"
            size="sm"
            onClick={() => setMobileDetail(false)}
            className="lg:hidden mb-3"
          >
            <ArrowLeft className="w-4 h-4" aria-hidden="true" />
            {t('devportal.backToApiList', { defaultValue: '返回 API 列表' })}
          </Button>

          {selectedEndpoint ? (
            <div className="space-y-4 min-w-0">
              <Card>
                <div className="flex flex-col gap-4 sm:flex-row sm:items-start sm:justify-between">
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2 mb-2">
                      <span
                        className={`text-xs font-bold px-2 py-1 rounded border ${methodColors[selectedEndpoint.ep.method] || methodColors.PATCH}`}
                      >
                        {selectedEndpoint.ep.method}
                      </span>
                      <span className="text-sm font-mono text-surface-secondary break-all">
                        {selectedEndpoint.ep.path}
                      </span>
                    </div>
                    <h2 className="text-lg font-bold text-surface-ink break-words">
                      {selectedEndpoint.ep.summary}
                    </h2>
                    {selectedEndpoint.ep.description ? (
                      <p className="text-sm text-surface-secondary mt-1 break-words">
                        {sanitizeDescription(selectedEndpoint.ep.description)}
                      </p>
                    ) : (
                      <p className="text-sm text-status-warning mt-1 italic">
                        {t('devportal.noDescriptionV2', { defaultValue: '暂无接口描述。' })}
                      </p>
                    )}
                  </div>
                  <div className="flex flex-col items-start sm:items-end gap-1 shrink-0">
                    <Button
                      className="whitespace-nowrap"
                      disabled={!canUsePlayground}
                      aria-describedby={!canUsePlayground ? tryHintId : undefined}
                      onClick={() => onTryItOut?.(selectedEndpoint.group, selectedEndpoint.ep)}
                    >
                      <Play className="w-4 h-4 mr-1.5 flex-shrink-0" aria-hidden="true" />
                      {t('devportal.tryItOut', { defaultValue: 'Try It Out' })}
                    </Button>
                    {!canUsePlayground && (
                      <p id={tryHintId} className="text-xs text-status-warning max-w-[240px] break-words">
                        {t('devportal.tryItOutPermissionHint', {
                          defaultValue: '需要 dp:api:playground 权限才能在线调试。',
                        })}
                      </p>
                    )}
                  </div>
                </div>
              </Card>

              {selectedEndpoint.ep.parameters && selectedEndpoint.ep.parameters.length > 0 && (
                <Card title={t('devportal.parameters', { defaultValue: '参数' })}>
                  <ParamTable params={selectedEndpoint.ep.parameters} />
                </Card>
              )}

              {selectedEndpoint.ep.requestBody && (
                <Card title={t('devportal.requestBody', { defaultValue: '请求体' })}>
                  <div className="flex flex-wrap items-center gap-2 mb-2">
                    <span className="text-xs font-mono text-surface-secondary break-all">
                      {selectedEndpoint.ep.requestBody.contentType}
                    </span>
                    {selectedEndpoint.ep.requestBody.required && (
                      <Badge tone="danger" size="sm">{t('common.required', { defaultValue: '必填' })}</Badge>
                    )}
                  </div>
                  {selectedEndpoint.ep.requestBody.example ? (
                    <pre className="text-xs font-mono bg-surface-subtle text-surface-ink p-4 rounded-md border border-surface-border overflow-x-auto max-w-full">
                      {selectedEndpoint.ep.requestBody.example}
                    </pre>
                  ) : (
                    <p className="text-sm text-surface-muted">{t('common.noData', { defaultValue: '暂无数据' })}</p>
                  )}
                  {requestBodyFields.length > 0 && (
                    <div className="mt-3 space-y-1.5">
                      <p className="text-xs font-medium text-surface-secondary">
                        {t('devportal.requestFieldsTitle', { defaultValue: '请求字段（Schema / 示例推导）' })}
                      </p>
                      <SchemaFieldsTable fields={requestBodyFields} />
                    </div>
                  )}
                </Card>
              )}

              <Card title={t('devportal.responses', { defaultValue: '响应' })}>
                <ResponseTable responses={selectedEndpoint.ep.responses} />
              </Card>

              {selectedEndpoint.ep.sagaType && (
                <Card title={t('devportal.sagaFlowTitle', { defaultValue: 'Saga 执行流程' })}>
                  <div className="mb-2 flex items-center gap-2">
                    <Workflow className="w-4 h-4 text-primary-500 shrink-0" aria-hidden="true" />
                    <span className="text-xs font-medium text-surface-secondary break-all">
                      {selectedEndpoint.ep.sagaType}
                    </span>
                  </div>
                  <SagaFlowViewer sagaType={selectedEndpoint.ep.sagaType} height={340} />
                </Card>
              )}

              <Card title={t('devportal.serviceInfo', { defaultValue: '服务信息' })}>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 text-sm min-w-0">
                  <div className="min-w-0">
                    <span className="text-surface-muted">{t('devportal.serviceLabel', { defaultValue: '服务' })}：</span>
                    <span className="font-medium text-surface-ink break-words">{selectedEndpoint.group.name}</span>
                  </div>
                  <div className="min-w-0">
                    <span className="text-surface-muted">{t('devportal.versionLabel', { defaultValue: '版本' })}：</span>
                    <span className="font-mono text-surface-ink break-all">{selectedEndpoint.group.version}</span>
                  </div>
                  <div className="min-w-0 sm:col-span-2">
                    <span className="text-surface-muted">{t('devportal.baseUrl', { defaultValue: '基础 URL' })}：</span>
                    {selectedEndpoint.group.serviceUrl ? (
                      <span className="font-mono text-surface-ink break-all">{selectedEndpoint.group.serviceUrl}</span>
                    ) : (
                      <span className="font-mono text-surface-ink break-all">
                        {t('devportal.viaProxyBase', {
                          service: selectedEndpoint.group.serviceId || selectedEndpoint.group.id,
                          defaultValue: `经 BFF 代理 /admin/api/v1/proxy（service: ${selectedEndpoint.group.serviceId || selectedEndpoint.group.id}）`,
                        })}
                      </span>
                    )}
                  </div>
                  <div className="min-w-0">
                    <span className="text-surface-muted">{t('devportal.sourceLabel', { defaultValue: '数据来源' })}：</span>
                    <span className="text-surface-ink">
                      {selectedEndpoint.group.id === 'integration-adapter-apis'
                        ? t('devportal.sourceAdapterCatalog', { defaultValue: '适配器接口目录（Integration Runtime）' })
                        : mode === 'dynamic' || selectedEndpoint.group.source === 'dynamic'
                          ? t('devportal.sourceDynamicOpenApi', { defaultValue: 'OpenAPI 动态发现' })
                          : t('devportal.sourceStaticSnapshot', { defaultValue: '静态参考快照' })}
                    </span>
                  </div>
                  <div className="min-w-0">
                    <span className="text-surface-muted">{t('devportal.statusLabel', { defaultValue: '状态' })}：</span>
                    <Badge tone={statusTone(selectedEndpoint.group.status)}>
                      {selectedEndpoint.group.status === 'unknown'
                        ? t('devportal.statusUnknown', { defaultValue: '未声明' })
                        : selectedEndpoint.group.status}
                    </Badge>
                  </div>
                </div>
              </Card>
            </div>
          ) : (
            <Card>
              <div className="flex flex-col items-center justify-center py-10 text-surface-muted text-center">
                <Globe className="w-10 h-10 mb-3 opacity-40" aria-hidden="true" />
                <p className="text-sm">
                  {t('devportal.selectEndpoint', { defaultValue: '从左侧面板选择 API 端点查看详情' })}
                </p>
              </div>
            </Card>
          )}
        </div>
      </div>
    </div>
  )
}
