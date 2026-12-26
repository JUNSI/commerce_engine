import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { ApiEndpoint, ApiGroup } from '@/data/apiData'
import { apiGroups as staticApiGroups, STATIC_REFERENCE_SNAPSHOT } from '@/data/apiData'
import { discoveryApi, integrationApi } from '@/services/api'
import { convertOpenApiToGroup } from './devportalUtils'

function buildAdapterApiGroup(items: any[], t: any): ApiGroup | null {
  if (!Array.isArray(items) || items.length === 0) return null
  const endpoints: ApiEndpoint[] = items.map((item) => {
    const entry = String(item.entry || '')
    const target = String(item.target || '')
    const httpMatch = entry.match(/^(GET|POST|PUT|DELETE|PATCH)\s+(.+)$/i)
    const targetMatch = target.match(/^(GET|POST|PUT|DELETE|PATCH)\s+(.+)$/i)
    const method = String(httpMatch?.[1] || targetMatch?.[1] || 'POST').toUpperCase() as ApiEndpoint['method']
    const path = String(httpMatch?.[2] || entry || item.id || '').trim()
    const name = t(`integration.omsEffective.items.${item.id}.name`, { defaultValue: item.id })
    const desc = t(`integration.omsEffective.items.${item.id}.desc`, { defaultValue: '' })
    const catKey = item.category === 'push' && item.direction === 'OMS_TO_CE' ? 'pushOms' : item.category
    const category = t(`integration.omsEffective.categories.${catKey}`, { defaultValue: item.category })
    const state = t(`integration.omsEffective.states.${item.state}`, { defaultValue: item.state })
    const typeLabel = t(`integration.types.${item.adapterType}`, { defaultValue: item.adapterType })
    const details = [
      `[${category}]`,
      item.target ? `${t('integration.omsEffective.targetLabel', { defaultValue: 'Target' })}: ${item.target}` : '',
      item.protocol ? `${t('integration.omsEffective.protocolLabel', { defaultValue: 'Protocol / Auth' })}: ${item.protocol}${item.auth ? ` · ${item.auth}` : ''}` : '',
      state ? `${t('integration.omsEffective.colState', { defaultValue: 'State' })}: ${state}` : '',
    ].filter(Boolean).join(' · ')
    return {
      method,
      path,
      summary: `${name} · ${typeLabel}`,
      description: `${desc} ${details}`.trim(),
      responses: [{
        code: '—',
        description: t('devportal.adapterInterfaceDefinitionOnly', {
          defaultValue: 'Adapter interface definition; runtime state is tracked in Integration Adapter Inventory.',
        }),
      }],
      source: 'dynamic' as const,
    }
  })
  return {
    id: 'integration-adapter-apis',
    name: t('devportal.adapterApiGroupName', { defaultValue: 'Integration Adapter APIs' }),
    description: t('devportal.adapterApiGroupDesc', {
      defaultValue: 'OMS / payment / channel / logistics / SAP / CRM adapter interface catalog (active requests, passthrough, push, local projections).',
    }),
    version: 'v1',
    status: 'beta',
    serviceUrl: '',
    endpoints,
    source: 'dynamic',
  }
}

export type ApiCatalogMode = 'dynamic' | 'static'

export interface ApiCatalogProgress {
  done: number
  total: number
}

export interface UseApiCatalogResult {
  groups: ApiGroup[]
  mode: ApiCatalogMode
  loading: boolean
  error: string | null
  progress: ApiCatalogProgress | null
  lastUpdated: string | null
  hasLoadedDynamic: boolean
  loadDynamic: () => void
  useStatic: () => void
}

interface UseApiCatalogOptions {
  /**
   * When true, the bundled static snapshot is available immediately while
   * backend discovery runs in the background. Used by Playground's endpoint
   * selector and filtering so it never starts empty.
   */
  prefetchStatic?: boolean
}

const LIST_TIMEOUT_MS = 12_000
const OPENAPI_TIMEOUT_MS = 10_000
const OPENAPI_CONCURRENCY = 4

function withTimeout<T>(promise: Promise<T>, ms: number, message: string): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined
  const timeout = new Promise<never>((_, reject) => {
    timer = setTimeout(() => reject(new Error(message)), ms)
  })
  return Promise.race([promise, timeout]).finally(() => {
    if (timer) clearTimeout(timer)
  })
}

async function runWithConcurrency<T, R>(
  items: T[],
  limit: number,
  worker: (item: T) => Promise<R>,
  onProgress?: (done: number) => void,
): Promise<R[]> {
  const results: R[] = new Array(items.length)
  let nextIndex = 0
  let done = 0
  const runNext = async (): Promise<void> => {
    const index = nextIndex
    nextIndex += 1
    if (index >= items.length) return
    try {
      results[index] = await worker(items[index])
    } finally {
      done += 1
      onProgress?.(done)
      await runNext()
    }
  }
  const workers = Array.from({ length: Math.min(limit, items.length) }, () => runNext())
  await Promise.all(workers)
  return results
}

export function useApiCatalog(options: UseApiCatalogOptions = {}): UseApiCatalogResult {
  const { prefetchStatic = false } = options
  const { t } = useTranslation()
  const [groups, setGroups] = useState<ApiGroup[]>(prefetchStatic ? staticApiGroups : [])
  const [mode, setMode] = useState<ApiCatalogMode>(prefetchStatic ? 'static' : 'dynamic')
  const [loading, setLoading] = useState(!prefetchStatic)
  const [error, setError] = useState<string | null>(null)
  const [progress, setProgress] = useState<ApiCatalogProgress | null>(null)
  const [lastUpdated, setLastUpdated] = useState<string | null>(
    prefetchStatic ? STATIC_REFERENCE_SNAPSHOT.updatedAt : null,
  )
  const [hasLoadedDynamic, setHasLoadedDynamic] = useState(false)
  const [adapterItems, setAdapterItems] = useState<any[] | null>(null)

  const mountedRef = useRef(true)
  const requestSeqRef = useRef(0)
  const groupsRef = useRef<ApiGroup[]>(groups)
  const tRef = useRef(t)
  tRef.current = t

  const loadDynamic = useCallback(async () => {
    const seq = ++requestSeqRef.current
    const tr = tRef.current
    setLoading(true)
    setError(null)
    setProgress(null)
    try {
      const servicesRaw = await withTimeout(
        discoveryApi.listServices(),
        LIST_TIMEOUT_MS,
        tr('devportal.discoveryTimeout', {
          defaultValue: 'Timed out while loading the service list. Please retry or use the static reference.',
        }),
      )
      if (!mountedRef.current || seq !== requestSeqRef.current) return
      const services = Array.isArray(servicesRaw) ? servicesRaw : []
      const available = services.filter(
        (svc: any) => svc && typeof svc.id === 'string' && svc.available !== false,
      )
      if (available.length === 0) {
        throw new Error(
          tr('devportal.noDynamicApis', {
            defaultValue: 'No dynamic APIs are currently available. You can use the static reference snapshot.',
          }),
        )
      }
      setProgress({ done: 0, total: available.length })
      const fetched = await runWithConcurrency(
        available,
        OPENAPI_CONCURRENCY,
        async (svc: any): Promise<ApiGroup | null> => {
          try {
            const openApi = await withTimeout(
              discoveryApi.getOpenApi(svc.id),
              OPENAPI_TIMEOUT_MS,
              tr('devportal.openApiTimeout', {
                defaultValue: 'Timed out loading OpenAPI document.',
              }),
            )
            if (!openApi || openApi.error) return null
            const group = convertOpenApiToGroup(svc.id, svc.name || svc.id, openApi, {
              name: svc.name,
              version: svc.version,
              description: svc.description,
              openapiUrl: svc.openapiUrl,
              swaggerUiUrl: svc.swaggerUiUrl,
            })
            return group.endpoints.length > 0 ? group : null
          } catch (serviceError) {
            console.warn(`Failed to load OpenAPI for ${svc.id}:`, serviceError)
            return null
          }
        },
        (done) => {
          if (!mountedRef.current || seq !== requestSeqRef.current) return
          setProgress({ done, total: available.length })
        },
      )
      if (!mountedRef.current || seq !== requestSeqRef.current) return
      const nextGroups = fetched.filter((group): group is ApiGroup => group !== null)
      if (nextGroups.length === 0) {
        throw new Error(
          tr('devportal.noDynamicApis', {
            defaultValue: 'No dynamic APIs are currently available. You can use the static reference snapshot.',
          }),
        )
      }
      groupsRef.current = nextGroups
      setGroups(nextGroups)
      setMode('dynamic')
      setError(null)
      setLastUpdated(new Date().toISOString())
      setHasLoadedDynamic(true)
    } catch (loadError: any) {
      if (!mountedRef.current || seq !== requestSeqRef.current) return
      const message =
        loadError?.message ||
        tr('devportal.loadError', { defaultValue: 'Failed to load catalog' })
      setError(message)
      if (groupsRef.current.length === 0) {
        // Initial dynamic failure: auto-fallback so the user never sees a blank catalog,
        // while keeping the error banner and retry/dynamic actions visible.
        groupsRef.current = staticApiGroups
        setGroups(staticApiGroups)
        setMode('static')
        setLastUpdated(STATIC_REFERENCE_SNAPSHOT.updatedAt)
      }
    } finally {
      if (mountedRef.current && seq === requestSeqRef.current) {
        setLoading(false)
        setProgress(null)
      }
    }
  }, [])

  const useStatic = useCallback(() => {
    requestSeqRef.current += 1
    groupsRef.current = staticApiGroups
    setGroups(staticApiGroups)
    setMode('static')
    setError(null)
    setLoading(false)
    setProgress(null)
    setLastUpdated(STATIC_REFERENCE_SNAPSHOT.updatedAt)
  }, [])

  const loadDynamicRef = useRef(loadDynamic)
  loadDynamicRef.current = loadDynamic

  useEffect(() => {
    mountedRef.current = true
    void loadDynamicRef.current()
    return () => {
      mountedRef.current = false
      requestSeqRef.current += 1
    }
  }, [])

  useEffect(() => {
    let active = true
    integrationApi.adapterInterfaceCatalog()
      .then((items) => {
        if (active && Array.isArray(items)) setAdapterItems(items)
      })
      .catch(() => {})
    return () => {
      active = false
    }
  }, [])

  const adapterGroup = useMemo(
    () => (adapterItems ? buildAdapterApiGroup(adapterItems, t) : null),
    [adapterItems, t],
  )
  const mergedGroups = useMemo(
    () => (adapterGroup ? [...groups, adapterGroup] : groups),
    [groups, adapterGroup],
  )

  return {
    groups: mergedGroups,
    mode,
    loading,
    error,
    progress,
    lastUpdated,
    hasLoadedDynamic,
    loadDynamic: () => {
      void loadDynamic()
    },
    useStatic,
  }
}
