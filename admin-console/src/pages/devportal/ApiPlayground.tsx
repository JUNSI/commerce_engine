import NativeSelect from '@/components/ui/NativeSelect'
import { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import {
  AlertTriangle,
  ArrowLeft,
  History,
  RefreshCw,
  RotateCcw,
  Send,
  Square,
  Trash2,
} from 'lucide-react'
import type { ApiEndpoint, ApiGroup, ApiParam } from '@/data/apiData'
import api from '@/services/api'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import Card from '@/components/ui/Card'
import IconButton from '@/components/ui/IconButton'
import Input from '@/components/ui/Input'
import PageState from '@/components/PageState'
import { formatDateTime } from '@/utils/format'
import Select from '@/components/ui/Select'
import TextArea from '@/components/ui/TextArea'
import { usePermission } from '@/hooks/usePermission'
import CopyButton from './CopyButton'
import { useApiCatalog } from './useApiCatalog'
import {
  PROXY_ENDPOINT,
  PROXY_SERVICES,
  buildInitialParamValues,
  buildParameterDefs,
  buildRequestPath,
  formatBytes,
  generateProxyCurl,
  httpStatusText,
  isProxyService,
  paramKey,
  parseHeaderLines,
  parsePersistedParams,
  parseRequestBody,
  pickPersistableParams,
  readPlaygroundHistory,
  sanitizeBodyForHistory,
  sanitizeDescription,
  sanitizeHistoryHeadersText,
  statusTone,
  writePlaygroundHistory,
  type PlaygroundHistoryEntry,
} from './devportalUtils'

interface PlaygroundProps {
  group?: ApiGroup
  endpoint?: ApiEndpoint
}

interface ResponseView {
  status: number
  statusText: string
  body: string
  sizeBytes: number
  durationMs: number
  headers?: Record<string, any>
  receivedAt: string
}

const REQUEST_TIMEOUT_MS = 30_000
const DEFAULT_HEADERS = 'Content-Type: application/json\n'

function buildDefaultHeaders(): string {
  return DEFAULT_HEADERS
}

function ApiPlaygroundInner({ group: fallbackGroup, endpoint: fallbackEndpoint }: PlaygroundProps) {
  const { t } = useTranslation()
  const [searchParams, setSearchParams] = useSearchParams()
  const catalog = useApiCatalog({ prefetchStatic: true })
  const groups = catalog.groups
  const selectorSearchId = useId()
  const endpointSelectId = useId()

  const hasUrlQuery = Boolean(searchParams.get('service') || searchParams.get('path'))
  const urlService =
    searchParams.get('service') ||
    (!hasUrlQuery ? fallbackGroup?.serviceId || fallbackGroup?.id || '' : '')
  const urlGroup =
    searchParams.get('group') || (!hasUrlQuery ? fallbackGroup?.id || '' : '')
  const urlMethod = (
    searchParams.get('method') ||
    (!hasUrlQuery ? fallbackEndpoint?.method || '' : '') ||
    ''
  ).toUpperCase()
  const urlPath = searchParams.get('path') || (!hasUrlQuery ? fallbackEndpoint?.path || '' : '')
  const urlParamsRaw = searchParams.get('params')
  const urlParamValues = useMemo(() => parsePersistedParams(urlParamsRaw), [urlParamsRaw])

  const resolved = useMemo(() => {
    if (!urlPath && !urlService) return null
    const findInGroups = (list: ApiGroup[]) => {
      let group = list.find((g) => {
        const matchesService = urlService && (g.serviceId === urlService || g.id === urlService)
        const matchesGroup = urlGroup && g.id === urlGroup
        return matchesService || matchesGroup
      })
      if (!group && urlPath) {
        group = list.find((g) => g.endpoints.some((ep) => ep.path === urlPath))
      }
      if (!group || !urlPath) return null
      const ep =
        group.endpoints.find(
          (candidate) => candidate.path === urlPath && (!urlMethod || candidate.method === urlMethod),
        ) || group.endpoints.find((candidate) => candidate.path === urlPath)
      if (!ep) return null
      return { group, endpoint: ep }
    }
    const fromCatalog = findInGroups(groups)
    if (fromCatalog) return fromCatalog
    if (
      fallbackGroup &&
      fallbackEndpoint &&
      fallbackEndpoint.path === urlPath &&
      (!urlService || fallbackGroup.id === urlService || fallbackGroup.serviceId === urlService)
    ) {
      return { group: fallbackGroup, endpoint: fallbackEndpoint }
    }
    return null
  }, [groups, urlPath, urlService, urlGroup, urlMethod, fallbackGroup, fallbackEndpoint])

  const resolvedGroup = resolved?.group || null
  const resolvedEndpoint = resolved?.endpoint || null
  const selectedService = urlService || resolvedGroup?.serviceId || resolvedGroup?.id || ''
  const selectedGroupId = resolvedGroup?.id || urlGroup || undefined
  const pathTemplate = urlPath || resolvedEndpoint?.path || ''
  const methodValue = urlMethod || resolvedEndpoint?.method || 'GET'
  const endpointKey = `${selectedGroupId || ''}|${selectedService}|${pathTemplate}|${resolvedEndpoint?.method || ''}`

  const paramDefs = useMemo(
    () => buildParameterDefs(resolvedEndpoint, pathTemplate),
    [resolvedEndpoint, pathTemplate],
  )

  const [paramValues, setParamValues] = useState<Record<string, string>>({})
  const [headersText, setHeadersText] = useState<string>(DEFAULT_HEADERS)
  const [body, setBody] = useState<string>('')
  const [response, setResponse] = useState<ResponseView | null>(null)
  const [errorMessage, setErrorMessage] = useState('')
  const [loading, setLoading] = useState(false)
  const [selectorSearch, setSelectorSearch] = useState('')
  const [history, setHistory] = useState<PlaygroundHistoryEntry[]>(() => readPlaygroundHistory())

  const initializedKeyRef = useRef('')
  const replayRef = useRef<PlaygroundHistoryEntry | null>(null)
  const abortRef = useRef<AbortController | null>(null)
  const cancelRequestedRef = useRef(false)
  const timedOutRef = useRef(false)
  const historyRef = useRef(history)
  historyRef.current = history
  const mountedRef = useRef(true)

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
      abortRef.current?.abort()
    }
  }, [])

  useEffect(() => {
    if (!pathTemplate) return
    const key = endpointKey
    if (initializedKeyRef.current !== key) {
      initializedKeyRef.current = key
      const replay = replayRef.current
      const replayMatches =
        replay &&
        replay.service === selectedService &&
        replay.path === pathTemplate
      if (replay && replayMatches) {
        setParamValues(buildInitialParamValues(paramDefs, replay.paramValues))
        setHeadersText(replay.headersText || buildDefaultHeaders())
        setBody(replay.body || '')
        replayRef.current = null
      } else {
        setParamValues(buildInitialParamValues(paramDefs, urlParamValues))
        setHeadersText(buildDefaultHeaders())
        setBody(resolvedEndpoint?.requestBody?.example || '')
      }
      setResponse(null)
      setErrorMessage('')
      setLoading(false)
    } else if (resolvedEndpoint) {
      setParamValues((prev) => {
        const missing = paramDefs.filter((param) => prev[paramKey(param)] === undefined)
        if (missing.length === 0) return prev
        const next = { ...prev }
        missing.forEach((param) => {
          const keyName = paramKey(param)
          next[keyName] =
            param.default !== undefined && param.default !== null && param.in !== 'path'
              ? String(param.default)
              : ''
        })
        return next
      })
      setBody((prev) => prev || resolvedEndpoint.requestBody?.example || '')
    }
    // Only re-initialize when the selected endpoint changes; metadata updates fill gaps.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [endpointKey])

  const updateQuery = useCallback(
    (options: {
      groupId?: string
      service: string
      method: string
      path: string
      paramValues?: Record<string, string>
    }) => {
      const params = new URLSearchParams()
      if (options.groupId) params.set('group', options.groupId)
      if (options.service) params.set('service', options.service)
      params.set('method', options.method.toUpperCase())
      params.set('path', options.path)
      const persisted = pickPersistableParams(options.paramValues || {})
      if (Object.keys(persisted).length > 0) {
        params.set('params', JSON.stringify(persisted))
      }
      setSearchParams(params, { replace: true })
    },
    [setSearchParams],
  )

  const selectorGroups = useMemo(() => {
    const query = selectorSearch.trim().toLowerCase()
    if (!query) return groups
    return groups
      .map((group) => {
        const groupMatches = [group.name, group.id, group.description]
          .filter(Boolean)
          .some((value) => String(value).toLowerCase().includes(query))
        if (groupMatches) return group
        const endpoints = group.endpoints.filter((ep) =>
          [ep.method, ep.path, ep.summary, ep.description || ''].some((value) =>
            value.toLowerCase().includes(query),
          ),
        )
        return { ...group, endpoints }
      })
      .filter((group) => group.endpoints.length > 0)
  }, [groups, selectorSearch])

  const selectorOptionMap = useMemo(() => {
    const map = new Map<string, { group: ApiGroup; endpoint: ApiEndpoint }>()
    selectorGroups.forEach((group) => {
      group.endpoints.forEach((endpoint) => {
        map.set(`${group.id}::${endpoint.method}::${endpoint.path}`, { group, endpoint })
      })
    })
    return map
  }, [selectorGroups])

  const currentOptionValue =
    resolvedGroup && resolvedEndpoint
      ? `${resolvedGroup.id}::${resolvedEndpoint.method}::${resolvedEndpoint.path}`
      : ''
  const selectorValue = selectorOptionMap.has(currentOptionValue) ? currentOptionValue : ''

  const handleSelectEndpoint = (value: string) => {
    const picked = selectorOptionMap.get(value)
    if (!picked) return
    replayRef.current = null
    updateQuery({
      groupId: picked.group.id,
      service: picked.group.serviceId || picked.group.id,
      method: picked.endpoint.method,
      path: picked.endpoint.path,
    })
  }

  const handleParamChange = (key: string, value: string) => {
    const next = { ...paramValues, [key]: value }
    setParamValues(next)
    if (pathTemplate) {
      updateQuery({
        groupId: selectedGroupId,
        service: selectedService,
        method: methodValue,
        path: pathTemplate,
        paramValues: next,
      })
    }
  }

  const handleMethodChange = (value: string) => {
    if (!pathTemplate) return
    updateQuery({
      groupId: selectedGroupId,
      service: selectedService,
      method: value,
      path: pathTemplate,
      paramValues,
    })
  }

  const headerParse = useMemo(() => parseHeaderLines(headersText), [headersText])

  const finalHeaders = useMemo(() => {
    const merged: Record<string, string> = { ...headerParse.headers }
    paramDefs.forEach((param) => {
      if (param.in !== 'header') return
      const value = (paramValues[paramKey(param)] || '').trim()
      if (value) merged[param.name] = value
    })
    return merged
  }, [headerParse.headers, paramDefs, paramValues])

  const contentType = useMemo(() => {
    const entry = Object.entries(finalHeaders).find(([key]) => key.toLowerCase() === 'content-type')
    return entry?.[1] || 'application/json'
  }, [finalHeaders])

  const parsedBody = useMemo(() => parseRequestBody(body, contentType), [body, contentType])
  const headersError =
    headerParse.errors.length > 0
      ? t('devportal.invalidHeaderLines', {
          lines: headerParse.errors.join(', '),
          defaultValue: `请求头格式无效（${headerParse.errors.join(', ')}），每行应为 Name: value`,
        })
      : ''
  const bodyError =
    parsedBody.kind === 'invalid'
      ? t('devportal.invalidJsonBody', {
          detail: parsedBody.error,
          defaultValue: `请求体不是合法 JSON：${parsedBody.error}`,
        })
      : ''

  const resolvedRequest = useMemo(
    () => buildRequestPath(pathTemplate, paramDefs, paramValues),
    [pathTemplate, paramDefs, paramValues],
  )

  const paramErrors = useMemo(() => {
    const errors: Record<string, string> = {}
    paramDefs.forEach((param) => {
      const key = paramKey(param)
      const value = (paramValues[key] || '').trim()
      if (param.required && !value) {
        errors[key] = t('devportal.fieldRequired', { defaultValue: '必填项' })
      }
    })
    return errors
  }, [paramDefs, paramValues, t])
  const hasParamErrors = Object.keys(paramErrors).length > 0

  const proxySupported = isProxyService(selectedService)

  let sendDisabledReason = ''
  if (!pathTemplate) {
    sendDisabledReason = t('devportal.selectEndpointFirst', {
      defaultValue: '请先选择一个 API 端点。',
    })
  } else if (!proxySupported) {
    sendDisabledReason = t('devportal.proxyUnsupportedService', {
      service: selectedService || '—',
      allowed: PROXY_SERVICES.join(', '),
      defaultValue: `服务 ${selectedService || '—'} 未开放 BFF 代理在线调用。允许的服务：${PROXY_SERVICES.join(', ')}`,
    })
  } else if (resolvedRequest.unresolved.length > 0) {
    sendDisabledReason = t('devportal.resolvePathTokens', {
      tokens: resolvedRequest.unresolved.map((token) => `{${token}}`).join(', '),
      defaultValue: `请先填写路径参数以替换 ${resolvedRequest.unresolved.map((token) => `{${token}}`).join(', ')}`,
    })
  } else if (hasParamErrors) {
    sendDisabledReason = t('devportal.fillRequiredParams', {
      defaultValue: '请填写所有必填参数后再发送。',
    })
  } else if (headersError) {
    sendDisabledReason = headersError
  } else if (bodyError) {
    sendDisabledReason = bodyError
  }
  const canSend = !loading && !sendDisabledReason

  const requestBodyValue = useMemo(() => {
    if (methodValue === 'GET' || methodValue === 'DELETE') return undefined
    if (parsedBody.kind === 'json') return parsedBody.value
    if (parsedBody.kind === 'text') return parsedBody.value
    return undefined
  }, [methodValue, parsedBody])

  const curlCommand = useMemo(
    () =>
      generateProxyCurl({
        service: selectedService,
        method: methodValue,
        path: resolvedRequest.resolvedPath,
        headers: finalHeaders,
        body: requestBodyValue,
      }),
    [selectedService, methodValue, resolvedRequest.resolvedPath, finalHeaders, requestBodyValue],
  )

  const saveHistory = (entry: Omit<PlaygroundHistoryEntry, 'id' | 'timestamp'>) => {
    const fullEntry: PlaygroundHistoryEntry = {
      ...entry,
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      timestamp: Date.now(),
    }
    const next = [fullEntry, ...historyRef.current].slice(0, 20)
    historyRef.current = next
    setHistory(next)
    writePlaygroundHistory(next)
  }

  const describeProxyError = (error: any): string => {
    const status = error?.response?.status
    const rawDetail = error?.response?.data?.message || error?.response?.data?.error
    if (status === 401) {
      return t('errors.unauthorized', { defaultValue: '登录已失效，请重新登录。' })
    }
    if (status === 403) {
      return t('devportal.proxyForbidden', {
        defaultValue: '无权调用 BFF 代理接口（需要 dp:api:playground 权限）。',
      })
    }
    if (status === 404) {
      return t('errors.notFound', { defaultValue: '未找到对应资源。' })
    }
    if (status === 400) {
      return rawDetail
        ? `${t('errors.validationFailed', { defaultValue: '请求参数校验失败，请检查输入。' })}: ${rawDetail}`
        : t('errors.validationFailed', { defaultValue: '请求参数校验失败，请检查输入。' })
    }
    if (error?.code === 'ERR_NETWORK' || /network error|failed to fetch/i.test(String(error?.message || ''))) {
      return t('errors.network', { defaultValue: '网络连接失败，请检查服务是否可用。' })
    }
    if (typeof status === 'number' && status >= 500) {
      return t('devportal.proxyBackendError', {
        status,
        defaultValue: `代理服务暂时不可用（HTTP ${status}）。`,
      })
    }
    if (rawDetail) return String(rawDetail)
    return t('errors.unknown', { defaultValue: '操作失败，请稍后重试。' })
  }

  const handleSend = async () => {
    if (loading) return
    if (sendDisabledReason) {
      setErrorMessage(sendDisabledReason)
      return
    }
    setLoading(true)
    setErrorMessage('')
    cancelRequestedRef.current = false
    timedOutRef.current = false
    const controller = new AbortController()
    abortRef.current = controller
    const timer = setTimeout(() => {
      timedOutRef.current = true
      controller.abort()
    }, REQUEST_TIMEOUT_MS)
    const started = performance.now()
    const payload = {
      service: selectedService,
      method: methodValue,
      path: resolvedRequest.resolvedPath,
      headers: finalHeaders,
      body: requestBodyValue,
    }
    try {
      const rawResult: any = await api.post(PROXY_ENDPOINT, payload, {
        signal: controller.signal,
        timeout: REQUEST_TIMEOUT_MS,
      })
      if (!mountedRef.current || abortRef.current !== controller) return
      const result =
        rawResult && typeof rawResult === 'object' && ('status' in rawResult || 'body' in rawResult)
          ? rawResult
          : rawResult?.data && typeof rawResult.data === 'object'
            ? rawResult.data
            : rawResult || {}
      const durationMs = Math.max(0, Math.round(performance.now() - started))
      const status = Number(result?.status ?? 200)
      const rawBody =
        typeof result?.body === 'string'
          ? result.body
          : result?.body !== undefined && result?.body !== null
            ? JSON.stringify(result.body)
            : ''
      let formattedBody = rawBody
      try {
        formattedBody = JSON.stringify(JSON.parse(rawBody), null, 2)
      } catch {
        // keep raw text response
      }
      const headersSource =
        result?.headers && typeof result.headers === 'object'
          ? result.headers
          : rawResult?.headers && typeof rawResult.headers === 'object'
            ? rawResult.headers
            : undefined
      const responseHeaders = headersSource
        ? (headersSource as Record<string, any>)
        : undefined
      setResponse({
        status,
        statusText: httpStatusText(status),
        body: formattedBody,
        sizeBytes: new Blob([rawBody]).size,
        durationMs,
        headers: responseHeaders,
        receivedAt: new Date().toISOString(),
      })
      saveHistory({
        groupId: selectedGroupId,
        service: selectedService,
        method: methodValue,
        path: pathTemplate,
        requestPath: resolvedRequest.resolvedPath,
        paramValues: pickPersistableParams(paramValues),
        headersText: sanitizeHistoryHeadersText(headersText),
        body: sanitizeBodyForHistory(body),
        status,
        durationMs,
      })
    } catch (error: any) {
      if (!mountedRef.current || abortRef.current !== controller) return
      const durationMs = Math.max(0, Math.round(performance.now() - started))
      let message: string
      if (cancelRequestedRef.current) {
        message = t('devportal.requestCanceled', { defaultValue: '请求已取消。' })
      } else if (
        timedOutRef.current ||
        error?.code === 'ECONNABORTED' ||
        error?.code === 'ERR_CANCELED' ||
        /timeout/i.test(String(error?.message || ''))
      ) {
        message = t('devportal.requestTimeout', {
          seconds: Math.round(REQUEST_TIMEOUT_MS / 1000),
          defaultValue: `请求超时（${Math.round(REQUEST_TIMEOUT_MS / 1000)} 秒），已自动取消。`,
        })
      } else {
        message = describeProxyError(error)
      }
      setErrorMessage(message)
      saveHistory({
        groupId: selectedGroupId,
        service: selectedService,
        method: methodValue,
        path: pathTemplate,
        requestPath: resolvedRequest.resolvedPath,
        paramValues: pickPersistableParams(paramValues),
        headersText: sanitizeHistoryHeadersText(headersText),
        body: sanitizeBodyForHistory(body),
        durationMs,
        error: message,
      })
    } finally {
      clearTimeout(timer)
      if (abortRef.current === controller) {
        abortRef.current = null
        if (mountedRef.current) setLoading(false)
      }
    }
  }

  const handleCancel = () => {
    cancelRequestedRef.current = true
    abortRef.current?.abort()
  }

  const replayEntry = (entry: PlaygroundHistoryEntry) => {
    const sameEndpoint = selectedService === entry.service && pathTemplate === entry.path
    if (sameEndpoint) {
      setParamValues(buildInitialParamValues(paramDefs, entry.paramValues))
      setHeadersText(entry.headersText || buildDefaultHeaders())
      setBody(entry.body || '')
      setResponse(null)
      setErrorMessage('')
      replayRef.current = null
    } else {
      replayRef.current = entry
    }
    updateQuery({
      groupId: entry.groupId,
      service: entry.service,
      method: entry.method,
      path: entry.path,
      paramValues: entry.paramValues,
    })
    if (!entry.headersText) {
      setHeadersText(buildDefaultHeaders())
    }
  }

  const removeHistoryEntry = (id: string) => {
    const next = historyRef.current.filter((entry) => entry.id !== id)
    historyRef.current = next
    setHistory(next)
    writePlaygroundHistory(next)
  }

  const clearHistory = () => {
    historyRef.current = []
    setHistory([])
    writePlaygroundHistory([])
  }

  const formatBody = () => {
    if (parsedBody.kind !== 'json') return
    setBody(JSON.stringify(parsedBody.value, null, 2))
  }

  const resetBody = () => setBody(resolvedEndpoint?.requestBody?.example || '')
  const resetHeaders = () => setHeadersText(buildDefaultHeaders())

  const parameterSection = (location: ApiParam['in'], title: string) => {
    const defs = paramDefs.filter((param) => param.in === location)
    if (defs.length === 0) return null
    return (
      <div className="space-y-2.5 min-w-0">
        <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-secondary">{title}</h3>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          {defs.map((param) => {
            const key = paramKey(param)
            const value = paramValues[key] ?? ''
            const label = `${param.name} (${param.in})`
            const hint = param.description
            const error = paramErrors[key]
            if (param.enum && param.enum.length > 0) {
              return (
                <Select
                  key={key}
                  label={label}
                  required={param.required}
                  value={value}
                  error={error}
                  hint={hint}
                  options={[
                    { value: '', label: t('devportal.selectPlaceholder', { defaultValue: '请选择' }) },
                    ...param.enum.map((option) => ({ value: option, label: option })),
                  ]}
                  onChange={(next) => handleParamChange(key, next)}
                />
              )
            }
            if (param.type === 'boolean') {
              return (
                <Select
                  key={key}
                  label={label}
                  value={value}
                  error={error}
                  hint={hint}
                  options={[
                    { value: '', label: t('devportal.selectPlaceholder', { defaultValue: '请选择' }) },
                    { value: 'true', label: 'true' },
                    { value: 'false', label: 'false' },
                  ]}
                  onChange={(next) => handleParamChange(key, next)}
                />
              )
            }
            return (
              <Input
                key={key}
                label={label}
                required={param.required}
                value={value}
                error={error}
                hint={hint}
                placeholder={param.default !== undefined ? String(param.default) : param.name}
                autoComplete="off"
                onChange={(e) => handleParamChange(key, e.target.value)}
              />
            )
          })}
        </div>
      </div>
    )
  }

  const responseHeaders = response?.headers
    ? Object.entries(response.headers).map(([key, value]) => ({
        key,
        value: Array.isArray(value) ? value.join(', ') : String(value),
      }))
    : []

  return (
    <div className="space-y-4 min-w-0">
      <Card bodyClassName="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <Link
            to="/devportal/apis"
            className="inline-flex items-center gap-1.5 min-h-[40px] text-sm font-medium text-status-info hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 rounded"
          >
            <ArrowLeft className="w-4 h-4" aria-hidden="true" />
            {t('devportal.backToCatalog', { defaultValue: '返回 API 目录' })}
          </Link>
          <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
            <Badge tone={catalog.mode === 'dynamic' ? 'success' : 'warning'} size="sm">
              {catalog.mode === 'dynamic'
                ? t('devportal.sourceDynamicOpenApi', { defaultValue: 'OpenAPI 动态发现' })
                : t('devportal.sourceStaticSnapshot', { defaultValue: '静态参考快照' })}
            </Badge>
            {catalog.loading && (
              <span role="status" className="inline-flex items-center gap-1">
                <RefreshCw className="w-3 h-3 animate-spin" aria-hidden="true" />
                {t('common.loading', { defaultValue: '加载中...' })}
              </span>
            )}
          </div>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 gap-3 min-w-0">
          <Input
            id={selectorSearchId}
            label={t('devportal.searchEndpoints', { defaultValue: '搜索端点' })}
            placeholder={t('devportal.searchEndpointsPlaceholder', {
              defaultValue: '按服务、方法、路径或描述搜索…',
            })}
            value={selectorSearch}
            onChange={(e) => setSelectorSearch(e.target.value)}
          />
          <div>
            <label
              htmlFor={endpointSelectId}
              className="block text-sm font-medium text-surface-secondary mb-1.5"
            >
              {t('devportal.endpointSelectorLabel', { defaultValue: '选择端点' })}
            </label>
            <NativeSelect
              id={endpointSelectId}
              value={selectorValue}
              onChange={(e) => handleSelectEndpoint(e.target.value)}
              className="w-full min-h-[40px] px-3 py-2 rounded-md border border-surface-border-strong text-sm text-surface-ink bg-surface-card focus:outline-none focus:ring-2 focus:ring-status-info/30 focus:border-primary-500"
            >
              <option value="">
                {t('devportal.selectEndpointOption', { defaultValue: '请选择 API 端点…' })}
              </option>
              {selectorGroups.map((group) => (
                <optgroup key={group.id} label={group.name}>
                  {group.endpoints.map((endpoint) => (
                    <option
                      key={`${group.id}-${endpoint.method}-${endpoint.path}`}
                      value={`${group.id}::${endpoint.method}::${endpoint.path}`}
                    >
                      {endpoint.method} {endpoint.path} — {endpoint.summary}
                    </option>
                  ))}
                </optgroup>
              ))}
            </NativeSelect>
          </div>
        </div>

        {resolvedEndpoint ? (
          <div className="min-w-0 rounded-md border border-surface-border bg-surface-subtle px-3 py-2.5">
            <div className="flex flex-wrap items-center gap-2">
              <Badge tone="info" size="sm">{resolvedEndpoint.method}</Badge>
              <span className="text-sm font-mono text-surface-ink break-all">{resolvedEndpoint.path}</span>
              <span className="text-sm text-surface-secondary break-words">{resolvedEndpoint.summary}</span>
            </div>
            {resolvedEndpoint.description && (
              <p className="text-xs text-surface-secondary mt-1.5 break-words">
                {sanitizeDescription(resolvedEndpoint.description)}
              </p>
            )}
          </div>
        ) : pathTemplate ? (
          <div
            role="status"
            className="flex items-start gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning"
          >
            <AlertTriangle className="w-4 h-4 shrink-0" aria-hidden="true" />
            <span className="break-words">
              {t('devportal.endpointNotInCatalog', {
                path: pathTemplate,
                defaultValue: `目录中未找到 ${pathTemplate}，将按 URL 中的路径生成参数表单。`,
              })}
            </span>
          </div>
        ) : (
          <div className="text-sm text-surface-muted">
            {t('devportal.selectEndpointToStart', {
              defaultValue: '请选择端点，或从 API 目录点击“试一试”进入。',
            })}
          </div>
        )}
      </Card>

      {!pathTemplate ? (
        <Card>
          <PageState
            state="empty"
            compact
            title={t('devportal.noEndpointSelected', { defaultValue: '尚未选择端点' })}
            description={t('devportal.noEndpointSelectedDesc', {
              defaultValue: '使用上方端点选择器搜索并选择 API 端点，或返回 API 目录后点击 Try It Out。',
            })}
          />
        </Card>
      ) : (
        <form
          className="space-y-4 min-w-0"
          onSubmit={(e) => {
            e.preventDefault()
            void handleSend()
          }}
        >
          {!proxySupported && (
            <div
              role="alert"
              className="flex items-start gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning"
            >
              <AlertTriangle className="w-4 h-4 shrink-0" aria-hidden="true" />
              <span className="break-words">
                {t('devportal.proxyUnsupportedService', {
                  service: selectedService || '—',
                  allowed: PROXY_SERVICES.join(', '),
                  defaultValue: `服务 ${selectedService || '—'} 未开放 BFF 代理在线调用。允许的服务：${PROXY_SERVICES.join(', ')}`,
                })}
              </span>
            </div>
          )}

          <Card
            title={t('devportal.request')}
            extra={
              <span className="text-xs text-surface-muted">
                {t('devportal.proxyOnlyHint', {
                  defaultValue: '仅通过 BFF 代理 /admin/api/v1/proxy 发送',
                })}
              </span>
            }
          >
            <div className="space-y-4 min-w-0">
              <div className="grid grid-cols-1 sm:grid-cols-[160px_minmax(0,1fr)] gap-3 items-start">
                <Select
                  label={t('devportal.method', { defaultValue: '方法' })}
                  value={methodValue}
                  options={['GET', 'POST', 'PUT', 'DELETE', 'PATCH'].map((method) => ({
                    value: method,
                    label: method,
                  }))}
                  onChange={handleMethodChange}
                />
                <div className="min-w-0">
                  <span className="block text-sm font-medium text-surface-secondary mb-1.5">
                    {t('devportal.requestPath', { defaultValue: '请求路径' })}
                  </span>
                  <div className="min-h-[40px] flex items-center px-3 py-2 rounded-md border border-surface-border bg-surface-subtle text-sm font-mono text-surface-ink break-all">
                    {resolvedRequest.resolvedPath || pathTemplate}
                  </div>
                </div>
              </div>

              <div
                role="status"
                className="rounded-md border border-surface-border bg-surface-subtle px-3 py-2 text-xs text-surface-secondary break-all"
              >
                <span className="font-semibold text-surface-secondary">
                  {t('devportal.actualTarget', { defaultValue: '实际请求目标' })}：
                </span>
                <span className="font-mono text-surface-ink">
                  {methodValue} {resolvedRequest.resolvedPath}
                </span>
                <span className="ml-2 font-mono">
                  {t('devportal.viaProxyService', {
                    service: selectedService || '—',
                    defaultValue: `· BFF 代理 service=${selectedService || '—'}`,
                  })}
                </span>
              </div>

              <div className="space-y-4 min-w-0">
                {parameterSection('path', t('devportal.pathParameters', { defaultValue: '路径参数' }))}
                {parameterSection('query', t('devportal.queryParameters', { defaultValue: '查询参数' }))}
                {parameterSection('header', t('devportal.headerParameters', { defaultValue: '请求头参数' }))}
              </div>

              <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 min-w-0">
                <div className="space-y-2 min-w-0">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="text-xs text-surface-muted">
                      {t('devportal.headersHint', {
                        defaultValue: '每行一个 Header: value，# 开头为注释',
                      })}
                    </span>
                    <Button variant="ghost" size="sm" onClick={resetHeaders}>
                      <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" />
                      {t('devportal.resetHeaders', { defaultValue: '重置请求头' })}
                    </Button>
                  </div>
                  <TextArea
                    label={t('devportal.headers', { defaultValue: '请求头' })}
                    value={headersText}
                    onChange={(e) => setHeadersText(e.target.value)}
                    rows={6}
                    error={headersError}
                    hint={t('devportal.headersFormatHint', {
                      defaultValue: '每行格式：Name: value（重复 Key 以最后一个为准）',
                    })}
                    className="font-mono text-xs"
                    spellCheck={false}
                  />
                  {headerParse.duplicates.length > 0 && (
                    <p className="text-xs text-status-warning break-words">
                      {t('devportal.duplicateHeadersWarning', {
                        headers: headerParse.duplicates.join(', '),
                        defaultValue: `存在重复请求头：${headerParse.duplicates.join(', ')}，将使用最后一个值。`,
                      })}
                    </p>
                  )}
                </div>

                <div className="space-y-2 min-w-0">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="text-xs text-surface-muted">
                      {methodValue === 'GET' || methodValue === 'DELETE'
                        ? t('devportal.bodyIgnoredForMethod', {
                            defaultValue: 'GET/DELETE 请求不会发送请求体。',
                          })
                        : t('devportal.bodyJsonHint', {
                            defaultValue: '支持 JSON 校验与格式化；示例来自端点目录。',
                          })}
                    </span>
                    <div className="flex flex-wrap items-center gap-1.5">
                      <Button
                        variant="ghost"
                        size="sm"
                        onClick={formatBody}
                        disabled={parsedBody.kind !== 'json'}
                      >
                        {t('devportal.formatJson', { defaultValue: '格式化 JSON' })}
                      </Button>
                      <Button variant="ghost" size="sm" onClick={resetBody}>
                        <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" />
                        {t('devportal.resetBody', { defaultValue: '重置为示例' })}
                      </Button>
                    </div>
                  </div>
                  <TextArea
                    label={t('devportal.body', { defaultValue: '请求体' })}
                    value={body}
                    onChange={(e) => setBody(e.target.value)}
                    rows={6}
                    error={bodyError}
                    hint={t('devportal.bodyValidationHint', {
                      defaultValue: '非空内容按 JSON 校验；非法 JSON 无法发送。',
                    })}
                    placeholder={'{\n  \n}'}
                    className="font-mono text-xs"
                    spellCheck={false}
                  />
                </div>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                <Button type="submit" disabled={!canSend || loading} loading={loading}>
                  {!loading && <Send className="w-4 h-4" aria-hidden="true" />}
                  {loading
                    ? t('devportal.sending', { defaultValue: '发送中...' })
                    : t('devportal.send', { defaultValue: '发送' })}
                </Button>
                {loading && (
                  <Button variant="secondary" onClick={handleCancel}>
                    <Square className="w-4 h-4" aria-hidden="true" />
                    {t('devportal.cancelRequest', { defaultValue: '取消请求' })}
                  </Button>
                )}
                {!loading && sendDisabledReason && (
                  <span className="text-xs text-status-warning break-words" role="status">
                    {sendDisabledReason}
                  </span>
                )}
              </div>
            </div>
          </Card>

          <div className="grid grid-cols-1 xl:grid-cols-2 gap-4 min-w-0">
            <Card
              title={t('devportal.responseTitle', { defaultValue: '响应' })}
              extra={
                response ? (
                  <CopyButton
                    text={response.body}
                    label={t('devportal.copyResponse', { defaultValue: '复制响应' })}
                  />
                ) : undefined
              }
            >
              <div aria-busy={loading || undefined} className="space-y-3 min-w-0">
                {loading && (
                  <div role="status" className="text-xs text-surface-muted flex items-center gap-2">
                    <RefreshCw className="w-3.5 h-3.5 animate-spin" aria-hidden="true" />
                    {t('devportal.sending', { defaultValue: '发送中...' })}
                  </div>
                )}
                {errorMessage && (
                  <div
                    role="alert"
                    className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error break-words"
                  >
                    {errorMessage}
                  </div>
                )}
                {response ? (
                  <>
                    <div className="flex flex-wrap items-center gap-2 text-xs">
                      <Badge tone={statusTone(response.status)}>
                        {response.status} {response.statusText}
                      </Badge>
                      <span className="text-surface-secondary">
                        {t('devportal.durationLabel', {
                          ms: response.durationMs,
                          defaultValue: `耗时 ${response.durationMs} ms`,
                        })}
                      </span>
                      <span className="text-surface-secondary">
                        {t('devportal.sizeLabel', {
                          size: formatBytes(response.sizeBytes),
                          defaultValue: `大小 ${formatBytes(response.sizeBytes)}`,
                        })}
                      </span>
                      <span className="text-surface-muted break-all">
                        {formatDateTime(response.receivedAt)}
                      </span>
                    </div>
                    <div className="min-w-0">
                      <h4 className="text-xs font-semibold uppercase text-surface-secondary mb-1.5">
                        {t('devportal.responseHeaders', { defaultValue: '响应头' })}
                      </h4>
                      {responseHeaders.length > 0 ? (
                        <div className="overflow-x-auto rounded-md border border-surface-border">
                          <table className="w-full text-xs">
                            <tbody className="divide-y divide-surface-border">
                              {responseHeaders.map((item) => (
                                <tr key={item.key}>
                                  <td className="px-2.5 py-1.5 font-mono text-surface-secondary align-top">
                                    {item.key}
                                  </td>
                                  <td className="px-2.5 py-1.5 font-mono text-surface-ink break-all">
                                    {item.value}
                                  </td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      ) : (
                        <p className="text-xs text-surface-muted">
                          {t('devportal.responseHeadersUnavailable', {
                            defaultValue: '当前 BFF 代理接口仅返回状态码与响应体，未暴露下游响应头。',
                          })}
                        </p>
                      )}
                    </div>
                    <pre className="text-xs font-mono bg-surface-subtle text-surface-ink p-4 rounded-md border border-surface-border overflow-x-auto max-h-[480px] overflow-y-auto whitespace-pre-wrap break-words">
                      {response.body || '—'}
                    </pre>
                  </>
                ) : (
                  !loading && !errorMessage && (
                    <p className="text-sm text-surface-muted">
                      {t('devportal.noResponseYet', {
                        defaultValue: '发送请求后在此查看状态码、耗时、响应头与响应体。',
                      })}
                    </p>
                  )
                )}
              </div>
            </Card>

            <div className="space-y-4 min-w-0">
              <Card
                title="cURL"
                extra={<CopyButton text={curlCommand} label={t('devportal.copyCurl', { defaultValue: '复制 cURL' })} />}
              >
                <pre className="text-xs font-mono bg-surface-subtle text-surface-ink p-3 rounded-md border border-surface-border overflow-x-auto max-w-full whitespace-pre-wrap break-words">
                  {curlCommand}
                </pre>
                <p className="text-xs text-surface-muted mt-2">
                  {t('devportal.curlHint', {
                    defaultValue: 'cURL 通过 BFF 代理转发；请以环境变量提供 $CE_BASE_URL 与 $CE_TOKEN。',
                  })}
                </p>
              </Card>
            </div>
          </div>
        </form>
      )}

      <Card
        title={
          <span className="inline-flex items-center gap-2">
            <History className="w-4 h-4" aria-hidden="true" />
            {t('devportal.requestHistory', { defaultValue: '请求历史' })}
          </span>
        }
        extra={
          <Button variant="secondary" size="sm" onClick={clearHistory} disabled={history.length === 0}>
            <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
            {t('devportal.clearHistory', { defaultValue: '清空历史' })}
          </Button>
        }
      >
        {history.length === 0 ? (
          <p className="text-sm text-surface-muted">
            {t('devportal.historyEmpty', { defaultValue: '暂无请求历史。' })}
          </p>
        ) : (
          <ul className="space-y-2">
            {history.map((entry) => (
              <li
                key={entry.id}
                className="flex flex-col sm:flex-row sm:items-center gap-2 p-2.5 rounded-md border border-surface-border bg-surface-subtle min-w-0"
              >
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <Badge tone="info" size="sm">{entry.method}</Badge>
                    {entry.status !== undefined && (
                      <Badge tone={statusTone(entry.status)} size="sm">{entry.status}</Badge>
                    )}
                    <span className="text-xs font-mono text-surface-ink break-all">
                      {entry.requestPath || entry.path}
                    </span>
                  </div>
                  <p className="text-xs text-surface-muted mt-1 break-all">
                    {t('devportal.historyMeta', {
                      service: entry.service,
                      time: formatDateTime(String(entry.timestamp || '')),
                      defaultValue: `service=${entry.service} · ${formatDateTime(String(entry.timestamp || ''))}`,
                    })}
                    {entry.durationMs !== undefined &&
                      ` · ${t('devportal.durationShort', { ms: entry.durationMs, defaultValue: `${entry.durationMs} ms` })}`}
                    {entry.error && ` · ${entry.error}`}
                  </p>
                </div>
                <div className="flex items-center gap-1.5 shrink-0">
                  <Button variant="secondary" size="sm" onClick={() => replayEntry(entry)}>
                    <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" />
                    {t('devportal.replay', { defaultValue: '回放' })}
                  </Button>
                  <IconButton
                    size="sm"
                    label={t('devportal.removeHistoryItem', { defaultValue: '删除此历史记录' })}
                    onClick={() => removeHistoryEntry(entry.id)}
                  >
                    <Trash2 className="w-4 h-4" aria-hidden="true" />
                  </IconButton>
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </div>
  )
}

export default function ApiPlayground(props: PlaygroundProps) {
  const { t } = useTranslation()
  const canUsePlayground = usePermission('dp:api:playground')
  if (!canUsePlayground) {
    return (
      <div className="bg-surface-card border border-surface-border rounded-md p-4">
        <PageState
          state="forbidden"
          title={t('common.unauthorizedTitle', { defaultValue: '无权限访问' })}
          description={t('devportal.playgroundPermissionRequired', {
            defaultValue: '需要 dp:api:playground 权限才能打开 API Playground。',
          })}
        />
      </div>
    )
  }
  return <ApiPlaygroundInner {...props} />
}
