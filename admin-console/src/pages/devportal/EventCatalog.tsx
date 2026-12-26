import { useEffect, useMemo, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { Zap, ArrowLeft, X } from 'lucide-react'
import type { ApiSchemaField, EventSchema } from '@/data/apiData'
import { eventSchemas as staticEventSchemas } from '@/data/apiData'
import { eventSchemaApi } from '@/services/api'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import Card from '@/components/ui/Card'
import Input from '@/components/ui/Input'
import PageState from '@/components/PageState'
import CatalogSourceNotice, { type CatalogSourceNoticeKind } from './CatalogSourceNotice'
import CopyButton from './CopyButton'
import {
  formatApiErrorWithDetail,
  isRegistrySource,
  normalizeEventSchemas,
  schemaFieldsFromExample,
} from './devportalUtils'

function resolveEventFields(event: EventSchema): { fields: ApiSchemaField[]; inferred: boolean } {
  if (event.fields && event.fields.length > 0) {
    return {
      inferred: false,
      fields: event.fields.map((field) => ({
        name: field.name,
        type: field.type || 'string',
        required: field.required,
        description: field.description,
        example: field.example,
      })),
    }
  }
  return {
    inferred: true,
    fields: schemaFieldsFromExample(event.example).map((field) => ({
      ...field,
      required: undefined,
    })),
  }
}

export default function EventCatalog() {
  const { t } = useTranslation()
  const [searchParams] = useSearchParams()
  const [selectedName, setSelectedName] = useState<string | null>(null)
  const [search, setSearch] = useState(() => searchParams.get('query') || searchParams.get('q') || '')
  const [mobileDetail, setMobileDetail] = useState(false)

  useEffect(() => {
    const queryParam = searchParams.get('query') || searchParams.get('q')
    if (queryParam !== null) setSearch(queryParam)
  }, [searchParams])

  const {
    data: rawData,
    isLoading,
    isError,
    error,
    refetch,
    isFetching,
  } = useQuery({
    queryKey: ['eventSchemas'],
    queryFn: eventSchemaApi.list,
    staleTime: 5 * 60 * 1000,
  })

  const normalized = useMemo(() => normalizeEventSchemas(rawData), [rawData])

  let sourceKind: CatalogSourceNoticeKind | null = null
  let items: EventSchema[] = []
  let errorMessage = ''
  let malformed = false

  if (isLoading) {
    sourceKind = 'loading'
    items = []
  } else if (isError) {
    sourceKind = 'static-fallback'
    items = staticEventSchemas
    errorMessage = formatApiErrorWithDetail(error, t)
  } else if (rawData === undefined || rawData === null || !normalized.valid) {
    malformed = true
    items = []
    errorMessage = t('devportal.invalidResponseFormat', {
      defaultValue: '后端返回的数据格式不符合预期。',
    })
  } else {
    sourceKind = isRegistrySource(normalized.source) ? 'registry' : 'backend-static'
    items = normalized.items
  }

  const query = search.trim().toLowerCase()
  const filtered = useMemo(() => {
    if (!query) return items
    return items.filter((event) =>
      [event.name, event.ceType, event.description, event.status]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(query)),
    )
  }, [items, query])

  const selectedEvent = useMemo(() => {
    if (filtered.length === 0) return null
    return filtered.find((event) => event.name === selectedName) || filtered[0]
  }, [filtered, selectedName])

  const fieldInfo = useMemo(
    () => (selectedEvent ? resolveEventFields(selectedEvent) : { fields: [], inferred: false }),
    [selectedEvent],
  )

  const selectEvent = (name: string) => {
    setSelectedName(name)
    setMobileDetail(true)
  }

  const clearSearch = () => setSearch('')

  return (
    <div className="space-y-3 min-w-0">
      {sourceKind && (sourceKind !== 'backend-static' || items.length > 0) && (
        <CatalogSourceNotice
          kind={sourceKind}
          resource="event"
          endpoint="/admin/api/v1/event-schemas"
          errorMessage={errorMessage}
          onRetry={() => void refetch()}
          retrying={isFetching}
        />
      )}
      {malformed && (
        <div
          role="alert"
          className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error break-words"
        >
          {errorMessage}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-[300px_minmax(0,1fr)] xl:grid-cols-[340px_minmax(0,1fr)] gap-4 items-start min-w-0">
        <div
          className={`${
            mobileDetail ? 'hidden lg:flex' : 'flex'
          } flex-col min-w-0 bg-surface-card rounded-md border border-surface-border overflow-hidden`}
        >
          <div className="p-3 border-b border-surface-border space-y-2">
            <Input
              label={t('devportal.searchEventsLabel', { defaultValue: '搜索事件' })}
              placeholder={t('devportal.searchEvents', { defaultValue: '搜索事件...' })}
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
            {!isLoading && (
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-surface-muted">
                <span role="status">
                  {t('devportal.eventResultCount', {
                    shown: filtered.length,
                    total: items.length,
                    defaultValue: `显示 ${filtered.length} / ${items.length} 个事件`,
                  })}
                </span>
                {search && (
                  <Button variant="ghost" size="sm" onClick={clearSearch}>
                    <X className="w-3.5 h-3.5" aria-hidden="true" />
                    {t('devportal.clearSearch', { defaultValue: '清除搜索' })}
                  </Button>
                )}
              </div>
            )}
          </div>

          <div className="flex-1 min-w-0">
            {isLoading ? (
              <div role="status" aria-live="polite" className="p-4 space-y-2">
                <span className="sr-only">{t('common.loading', { defaultValue: '加载中...' })}</span>
                {[0, 1, 2, 3, 4].map((item) => (
                  <div key={item} className="animate-pulse space-y-1.5">
                    <div className="h-4 w-2/3 rounded bg-surface-subtle" />
                    <div className="h-3 w-1/2 rounded bg-surface-subtle" />
                  </div>
                ))}
              </div>
            ) : filtered.length === 0 ? (
              <div className="p-4">
                <PageState
                  state="empty"
                  compact
                  title={
                    search.trim()
                      ? t('devportal.noMatchingEvents', { defaultValue: '未找到匹配事件' })
                      : t('devportal.noEventsAvailable', { defaultValue: '暂无事件定义' })
                  }
                  description={
                    search.trim()
                      ? t('devportal.noMatchingEventsDesc', {
                          query: search.trim(),
                          defaultValue: `没有事件匹配“${search.trim()}”。`,
                        })
                      : malformed
                        ? errorMessage
                        : t('devportal.noEventsAvailableDesc', {
                            defaultValue: '后端未返回事件定义。',
                          })
                  }
                />
                <div className="flex justify-center mt-2 gap-2">
                  {search.trim() ? (
                    <Button variant="secondary" size="sm" onClick={clearSearch}>
                      {t('devportal.clearSearch', { defaultValue: '清除搜索' })}
                    </Button>
                  ) : (
                    <Button variant="secondary" size="sm" loading={isFetching} onClick={() => void refetch()}>
                      {t('common.retry', { defaultValue: '重试' })}
                    </Button>
                  )}
                </div>
              </div>
            ) : (
              filtered.map((evt) => {
                const isActive = selectedEvent?.name === evt.name
                return (
                  <button
                    key={evt.name}
                    type="button"
                    onClick={() => selectEvent(evt.name)}
                    aria-current={isActive ? 'true' : undefined}
                    className={`w-full text-left px-4 py-3 min-h-[44px] border-b border-surface-border last:border-b-0 hover:bg-surface-subtle transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info/50 ${
                      isActive ? 'bg-status-info-bg' : ''
                    }`}
                  >
                    <span className="flex items-center gap-2 min-w-0">
                      <Zap className="w-3.5 h-3.5 text-status-warning shrink-0" aria-hidden="true" />
                      <span className="text-sm font-medium text-surface-ink break-all">{evt.name}</span>
                    </span>
                    <span className="block text-xs text-surface-muted mt-0.5 break-all">{evt.ceType}</span>
                  </button>
                )
              })
            )}
          </div>
        </div>

        <div className={`${mobileDetail ? 'block' : 'hidden lg:block'} min-w-0 space-y-4`}>
          <Button
            variant="ghost"
            size="sm"
            onClick={() => setMobileDetail(false)}
            className="lg:hidden"
          >
            <ArrowLeft className="w-4 h-4" aria-hidden="true" />
            {t('devportal.backToEventList', { defaultValue: '返回事件列表' })}
          </Button>

          {isLoading ? (
            <Card>
              <div role="status" aria-live="polite" className="space-y-3 animate-pulse">
                <span className="sr-only">{t('common.loading', { defaultValue: '加载中...' })}</span>
                <div className="h-5 w-1/3 rounded bg-surface-subtle" />
                <div className="h-4 w-2/3 rounded bg-surface-subtle" />
                <div className="h-24 w-full rounded bg-surface-subtle" />
              </div>
            </Card>
          ) : !selectedEvent ? (
            <Card>
              <PageState
                state="empty"
                compact
                title={
                  search.trim()
                    ? t('devportal.noMatchingEvents', { defaultValue: '未找到匹配事件' })
                    : t('devportal.noEventsAvailable', { defaultValue: '暂无事件定义' })
                }
                description={
                  search.trim()
                    ? t('devportal.noMatchingEventsDesc', {
                        query: search.trim(),
                        defaultValue: `没有事件匹配“${search.trim()}”。`,
                      })
                    : malformed
                      ? errorMessage
                      : t('devportal.noEventsAvailableDesc', {
                          defaultValue: '后端未返回事件定义。',
                        })
                }
              />
              <div className="flex justify-center mt-2">
                {search.trim() ? (
                  <Button variant="secondary" size="sm" onClick={clearSearch}>
                    {t('devportal.clearSearch', { defaultValue: '清除搜索' })}
                  </Button>
                ) : (
                  <Button variant="secondary" size="sm" loading={isFetching} onClick={() => void refetch()}>
                    {t('common.retry', { defaultValue: '重试' })}
                  </Button>
                )}
              </div>
            </Card>
          ) : (
            <>
              <Card
                title={<span className="break-all">{selectedEvent.name}</span>}
                extra={
                  <Badge
                    tone="info"
                    title={t('devportal.eventStatusTitle', {
                      status: selectedEvent.status,
                      defaultValue: `状态/版本标记：${selectedEvent.status}（后端未提供运行时变更记录）`,
                    })}
                  >
                    {selectedEvent.status}
                  </Badge>
                }
              >
                <div className="space-y-3 min-w-0">
                  <div className="flex items-start gap-2 min-w-0">
                    <Zap className="w-5 h-5 text-status-warning shrink-0 mt-0.5" aria-hidden="true" />
                    <div className="min-w-0">
                      <p className="text-xs font-mono text-surface-secondary break-all">
                        {selectedEvent.ceType || '—'}
                      </p>
                      <p className="text-sm text-surface-ink mt-2 break-words">
                        {selectedEvent.description || t('devportal.noDescriptionV2', { defaultValue: '暂无描述。' })}
                      </p>
                    </div>
                  </div>
                  <dl className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
                    <div className="min-w-0">
                      <dt className="text-surface-muted">
                        {t('devportal.schemaVersionLabel', { defaultValue: '版本标记' })}
                      </dt>
                      <dd className="font-mono text-surface-ink break-all mt-0.5">
                        {selectedEvent.version || selectedEvent.status}
                      </dd>
                    </div>
                    <div className="min-w-0">
                      <dt className="text-surface-muted">
                        {t('devportal.changeHistoryLabel', { defaultValue: '版本变更' })}
                      </dt>
                      <dd className="text-surface-secondary break-words mt-0.5">
                        {selectedEvent.changelog ||
                          t('devportal.changeHistoryUnavailable', {
                            defaultValue: '后端未提供版本变更记录',
                          })}
                      </dd>
                    </div>
                  </dl>
                  <p className="text-xs text-surface-muted break-words">
                    {t('devportal.eventSchemaLimitation', {
                      defaultValue: '后端当前仅提供示例载荷，未提供正式 JSON Schema；下方字段为根据示例推导的参考信息，不代表权威契约。',
                    })}
                  </p>
                </div>
              </Card>

              <Card
                title={
                  fieldInfo.inferred
                    ? t('devportal.eventFieldsInferredTitle', {
                        defaultValue: '字段（由示例载荷推导，非正式 Schema）',
                      })
                    : t('devportal.eventFieldsTitle', { defaultValue: 'Schema 字段' })
                }
              >
                {fieldInfo.fields.length === 0 ? (
                  <p className="text-sm text-surface-muted">
                    {t('devportal.noEventFields', {
                      defaultValue: '无法从示例载荷推导字段（示例可能不是 JSON 对象）。',
                    })}
                  </p>
                ) : (
                  <div className="overflow-x-auto rounded-md border border-surface-border min-w-0">
                    <table className="w-full min-w-[480px] text-sm">
                      <thead className="bg-surface-subtle text-surface-secondary text-xs font-semibold uppercase">
                        <tr>
                          <th className="px-3 py-2 text-left">{t('devportal.fieldName', { defaultValue: '字段' })}</th>
                          <th className="px-3 py-2 text-left">{t('devportal.paramType', { defaultValue: '类型' })}</th>
                          <th className="px-3 py-2 text-left">{t('devportal.required', { defaultValue: '必填' })}</th>
                          <th className="px-3 py-2 text-left">{t('devportal.exampleShort', { defaultValue: '示例' })}</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-surface-border">
                        {fieldInfo.fields.map((field, idx) => (
                          <tr key={`${field.name}-${idx}`} className="hover:bg-surface-subtle/60">
                            <td className="px-3 py-2 font-mono text-xs text-surface-ink break-all">
                              {field.name}
                            </td>
                            <td className="px-3 py-2 text-xs text-surface-secondary break-all">
                              {field.type || 'unknown'}
                            </td>
                            <td className="px-3 py-2 text-xs">
                              {field.required === true ? (
                                <Badge tone="danger" size="sm">
                                  {t('common.required', { defaultValue: '必填' })}
                                </Badge>
                              ) : field.required === false ? (
                                <span className="text-surface-muted">
                                  {t('common.optional', { defaultValue: '选填' })}
                                </span>
                              ) : (
                                <span className="text-surface-muted">—</span>
                              )}
                            </td>
                            <td className="px-3 py-2 font-mono text-xs text-surface-secondary break-all max-w-[240px]">
                              {field.example ?? '—'}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </Card>

              <Card
                title={t('devportal.eventExamplePayloadTitle', {
                  defaultValue: '示例载荷 JSON（非 Schema 定义）',
                })}
                extra={
                  <CopyButton
                    text={selectedEvent.example}
                    label={t('devportal.copyExamplePayload', { defaultValue: '复制示例 JSON' })}
                  />
                }
              >
                {selectedEvent.example ? (
                  <pre className="text-xs font-mono bg-surface-subtle text-surface-ink p-4 rounded-md border border-surface-border overflow-x-auto max-w-full whitespace-pre-wrap break-words">
                    {selectedEvent.example}
                  </pre>
                ) : (
                  <p className="text-sm text-surface-muted">
                    {t('common.noData', { defaultValue: '暂无数据' })}
                  </p>
                )}
              </Card>
            </>
          )}
        </div>
      </div>
    </div>
  )
}
