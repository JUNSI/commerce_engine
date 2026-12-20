import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { ArrowLeft, ArrowRight, Server, X } from 'lucide-react'
import type { ProtoService } from '@/data/apiData'
import { grpcServices as staticGrpcServices } from '@/data/apiData'
import { grpcServiceApi } from '@/services/api'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import Card from '@/components/ui/Card'
import Input from '@/components/ui/Input'
import PageState from '@/components/PageState'
import CatalogSourceNotice, { type CatalogSourceNoticeKind } from './CatalogSourceNotice'
import CopyButton from './CopyButton'
import {
  buildProtoText,
  formatApiErrorWithDetail,
  isRegistrySource,
  normalizeGrpcServices,
} from './devportalUtils'

export default function GrpcCatalog() {
  const { t } = useTranslation()
  const [selectedServiceName, setSelectedServiceName] = useState<string | null>(null)
  const [selectedMessageName, setSelectedMessageName] = useState<string | null>(null)
  const [search, setSearch] = useState('')
  const [mobileDetail, setMobileDetail] = useState(false)

  const {
    data: rawData,
    isLoading,
    isError,
    error,
    refetch,
    isFetching,
  } = useQuery({
    queryKey: ['grpcServices'],
    queryFn: grpcServiceApi.list,
    staleTime: 5 * 60 * 1000,
  })

  const normalized = useMemo(() => normalizeGrpcServices(rawData), [rawData])

  let sourceKind: CatalogSourceNoticeKind | null = null
  let items: ProtoService[] = []
  let errorMessage = ''
  let malformed = false

  if (isLoading) {
    sourceKind = 'loading'
    items = []
  } else if (isError) {
    sourceKind = 'static-fallback'
    items = staticGrpcServices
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
    return items.filter((service) =>
      [
        service.name,
        service.package,
        ...service.methods.flatMap((method) => [method.name, method.request, method.response, method.description || '']),
        ...service.messages.map((message) => message.name),
      ]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(query)),
    )
  }, [items, query])

  const selectedService = useMemo(() => {
    if (filtered.length === 0) return null
    return filtered.find((service) => service.name === selectedServiceName) || filtered[0]
  }, [filtered, selectedServiceName])

  const selectedMessage = useMemo(() => {
    if (!selectedService || !selectedMessageName) return null
    return selectedService.messages.find((message) => message.name === selectedMessageName) || null
  }, [selectedService, selectedMessageName])

  const protoText = useMemo(
    () => (selectedService && selectedMessage ? buildProtoText(selectedService, selectedMessage) : ''),
    [selectedService, selectedMessage],
  )

  const selectService = (name: string) => {
    setSelectedServiceName(name)
    setSelectedMessageName(null)
    setMobileDetail(true)
  }

  const clearSearch = () => setSearch('')

  return (
    <div className="space-y-3 min-w-0">
      {sourceKind && (sourceKind !== 'backend-static' || items.length > 0) && (
        <CatalogSourceNotice
          kind={sourceKind}
          resource="grpc"
          endpoint="/admin/api/v1/grpc-services"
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

      <div className="grid grid-cols-1 lg:grid-cols-[280px_minmax(0,1fr)] xl:grid-cols-[320px_minmax(0,1fr)] gap-4 items-start min-w-0">
        <div
          className={`${
            mobileDetail ? 'hidden lg:flex' : 'flex'
          } flex-col min-w-0 bg-surface-card rounded-md border border-surface-border overflow-hidden`}
        >
          <div className="p-3 border-b border-surface-border space-y-2">
            <Input
              label={t('devportal.searchGrpcLabel', { defaultValue: '搜索 gRPC 服务' })}
              placeholder={t('devportal.searchGrpcPlaceholder', {
                defaultValue: '按服务、方法或消息搜索…',
              })}
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
            {!isLoading && (
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-surface-muted">
                <span role="status">
                  {t('devportal.grpcResultCount', {
                    shown: filtered.length,
                    total: items.length,
                    defaultValue: `显示 ${filtered.length} / ${items.length} 个服务`,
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
                {[0, 1, 2].map((item) => (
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
                      ? t('devportal.noMatchingGrpc', { defaultValue: '未找到匹配的 gRPC 服务' })
                      : t('devportal.noGrpcAvailable', { defaultValue: '暂无 gRPC 服务定义' })
                  }
                  description={
                    search.trim()
                      ? t('devportal.noMatchingGrpcDesc', {
                          query: search.trim(),
                          defaultValue: `没有服务匹配“${search.trim()}”。`,
                        })
                      : malformed
                        ? errorMessage
                        : t('devportal.noGrpcAvailableDesc', {
                            defaultValue: '后端未返回 gRPC 服务定义。',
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
              </div>
            ) : (
              filtered.map((service) => {
                const isActive = selectedService?.name === service.name
                return (
                  <button
                    key={service.name}
                    type="button"
                    onClick={() => selectService(service.name)}
                    aria-current={isActive ? 'true' : undefined}
                    className={`w-full text-left px-4 py-3 min-h-[44px] border-b border-surface-border last:border-b-0 hover:bg-surface-subtle transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info/50 ${
                      isActive ? 'bg-status-info-bg' : ''
                    }`}
                  >
                    <span className="flex items-center gap-2 min-w-0">
                      <Server className="w-4 h-4 text-surface-muted shrink-0" aria-hidden="true" />
                      <span className="text-sm font-medium text-surface-ink break-all">{service.name}</span>
                    </span>
                    <span className="block text-xs font-mono text-surface-muted mt-0.5 break-all">
                      {service.package || '—'}
                    </span>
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
            {t('devportal.backToGrpcList', { defaultValue: '返回 gRPC 服务列表' })}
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
          ) : !selectedService ? (
            <Card>
              <PageState
                state="empty"
                compact
                title={
                  search.trim()
                    ? t('devportal.noMatchingGrpc', { defaultValue: '未找到匹配的 gRPC 服务' })
                    : t('devportal.noGrpcAvailable', { defaultValue: '暂无 gRPC 服务定义' })
                }
                description={
                  search.trim()
                    ? t('devportal.noMatchingGrpcDesc', {
                        query: search.trim(),
                        defaultValue: `没有服务匹配“${search.trim()}”。`,
                      })
                    : malformed
                      ? errorMessage
                      : t('devportal.noGrpcAvailableDesc', {
                          defaultValue: '后端未返回 gRPC 服务定义。',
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
              <Card>
                <div className="flex items-start gap-3 min-w-0">
                  <Server className="w-5 h-5 text-status-info shrink-0 mt-0.5" aria-hidden="true" />
                  <div className="min-w-0">
                    <h2 className="text-lg font-bold text-surface-ink break-all">{selectedService.name}</h2>
                    <p className="text-xs font-mono text-surface-secondary break-all mt-1">
                      {t('devportal.package', { defaultValue: '包' })} {selectedService.package || '—'}
                    </p>
                    <div className="flex flex-wrap gap-2 mt-2 text-xs text-surface-muted">
                      <Badge tone="default" size="sm">
                        {t('devportal.methodCount', {
                          count: selectedService.methods.length,
                          defaultValue: `${selectedService.methods.length} 个方法`,
                        })}
                      </Badge>
                      <Badge tone="default" size="sm">
                        {t('devportal.messageCount', {
                          count: selectedService.messages.length,
                          defaultValue: `${selectedService.messages.length} 条消息`,
                        })}
                      </Badge>
                    </div>
                  </div>
                </div>
              </Card>

              <Card title={t('devportal.rpcMethods', { defaultValue: 'RPC 方法' })}>
                {selectedService.methods.length === 0 ? (
                  <p className="text-sm text-surface-muted">
                    {t('devportal.noRpcMethods', { defaultValue: '该服务未定义 RPC 方法。' })}
                  </p>
                ) : (
                  <div className="space-y-2.5">
                    {selectedService.methods.map((method) => (
                      <div
                        key={method.name}
                        className="flex flex-col sm:flex-row sm:flex-wrap sm:items-center gap-2 p-3 rounded-md bg-surface-subtle border border-surface-border min-w-0"
                      >
                        <span className="text-sm font-semibold text-surface-ink break-all min-w-0">
                          {method.name}
                        </span>
                        <div className="flex flex-wrap items-center gap-2 min-w-0">
                          <button
                            type="button"
                            aria-pressed={selectedMessageName === method.request}
                            onClick={() =>
                              setSelectedMessageName((prev) => (prev === method.request ? null : method.request))
                            }
                            className={`min-h-[40px] text-xs font-mono px-2.5 py-1 rounded-md border transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 break-all ${
                              selectedMessageName === method.request
                                ? 'border-status-info-border bg-status-info-bg text-status-info'
                                : 'border-surface-border bg-surface-card text-status-info hover:bg-surface-subtle'
                            }`}
                          >
                            {method.request || '—'}
                          </button>
                          <ArrowRight className="w-3.5 h-3.5 text-surface-muted shrink-0" aria-hidden="true" />
                          <button
                            type="button"
                            aria-pressed={selectedMessageName === method.response}
                            onClick={() =>
                              setSelectedMessageName((prev) => (prev === method.response ? null : method.response))
                            }
                            className={`min-h-[40px] text-xs font-mono px-2.5 py-1 rounded-md border transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 break-all ${
                              selectedMessageName === method.response
                                ? 'border-status-info-border bg-status-info-bg text-status-info'
                                : 'border-surface-border bg-surface-card text-status-info hover:bg-surface-subtle'
                            }`}
                          >
                            {method.response || '—'}
                          </button>
                        </div>
                        {method.description && (
                          <span className="text-xs text-surface-secondary sm:ml-auto break-words min-w-0">
                            {method.description}
                          </span>
                        )}
                      </div>
                    ))}
                  </div>
                )}
              </Card>

              <Card title={t('devportal.messages', { defaultValue: '消息定义' })}>
                {selectedService.messages.length === 0 ? (
                  <p className="text-sm text-surface-muted">
                    {t('devportal.noMessages', { defaultValue: '该服务未定义消息。' })}
                  </p>
                ) : (
                  <div className="grid grid-cols-1 md:grid-cols-2 gap-3 min-w-0">
                    {selectedService.messages.map((message) => {
                      const isSelected = selectedMessageName === message.name
                      return (
                        <button
                          key={message.name}
                          type="button"
                          aria-pressed={isSelected}
                          onClick={() =>
                            setSelectedMessageName((prev) => (prev === message.name ? null : message.name))
                          }
                          className={`text-left p-3 min-h-[44px] rounded-md border transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 min-w-0 ${
                            isSelected
                              ? 'border-primary-400 bg-status-info-bg'
                              : 'border-surface-border bg-surface-card hover:bg-surface-subtle'
                          }`}
                        >
                          <span className="block text-sm font-semibold text-surface-ink mb-2 break-all">
                            {message.name}
                          </span>
                          {message.fields.length === 0 ? (
                            <span className="block text-xs text-surface-muted">
                              {t('devportal.noFields', { defaultValue: '无字段' })}
                            </span>
                          ) : (
                            <span className="block space-y-1">
                              {message.fields.map((field) => (
                                <span
                                  key={`${field.number}-${field.name}`}
                                  className="flex flex-wrap items-center gap-2 text-xs min-w-0"
                                >
                                  <span className="text-surface-muted shrink-0">{field.number}</span>
                                  <span className="font-mono text-surface-secondary break-all">{field.type}</span>
                                  <span className="font-mono text-surface-ink break-all">{field.name}</span>
                                </span>
                              ))}
                            </span>
                          )}
                        </button>
                      )
                    })}
                  </div>
                )}
              </Card>

              <Card
                title={
                  selectedMessage
                    ? t('devportal.protoDefinitionTitle', {
                        name: selectedMessage.name,
                        defaultValue: `Proto 定义：${selectedMessage.name}`,
                      })
                    : t('devportal.protoDefinition', { defaultValue: 'Proto 定义' })
                }
                extra={
                  selectedMessage ? (
                    <CopyButton
                      text={protoText}
                      label={t('devportal.copyProto', { defaultValue: '复制 Proto' })}
                    />
                  ) : undefined
                }
              >
                {selectedMessage ? (
                  <pre className="text-xs font-mono bg-surface-subtle text-surface-ink p-4 rounded-md border border-surface-border overflow-x-auto max-w-full whitespace-pre-wrap break-words">
                    {protoText}
                  </pre>
                ) : (
                  <p className="text-sm text-surface-muted">
                    {t('devportal.selectMessageForProto', {
                      defaultValue: '选择消息卡片或 RPC 请求/响应类型以查看并复制 Proto 定义。',
                    })}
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
