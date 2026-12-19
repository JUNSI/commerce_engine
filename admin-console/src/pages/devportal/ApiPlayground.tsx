import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { Send } from 'lucide-react'
import type { ApiGroup, ApiEndpoint } from '@/generated/apiData'
import { proxyApi } from '@/services/api'
import Button from '@/components/ui/Button'
import Card from '@/components/ui/Card'

const PROXY_SERVICES = new Set([
  'order', 'payment', 'inventory', 'cart', 'catalog', 'customer', 'saga-orchestrator'
])

function extractPath(url: string): string {
  try {
    const u = new URL(url)
    return u.pathname + u.search
  } catch {
    return url.startsWith('/') ? url : '/' + url
  }
}

interface PlaygroundProps {
  group?: ApiGroup
  endpoint?: ApiEndpoint
}

export default function ApiPlayground({ group, endpoint }: PlaygroundProps) {
  const { t } = useTranslation()
  const [url, setUrl] = useState('')
  const [method, setMethod] = useState('GET')
  const [headers, setHeaders] = useState('Content-Type: application/json\n')
  const [body, setBody] = useState('')
  const [response, setResponse] = useState('')
  const [status, setStatus] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  // Auto-populate when endpoint changes
  useEffect(() => {
    if (group && endpoint) {
      setUrl(`${group.serviceUrl}${endpoint.path}`)
      setMethod(endpoint.method)
      if (endpoint.requestBody) {
        setBody(endpoint.requestBody.example ?? '')
      } else {
        setBody('')
      }
      const defaultHeaders = ['Content-Type: application/json']
      if (endpoint.parameters) {
        endpoint.parameters.forEach((p) => {
          if (p.in === 'header' && p.required) {
            defaultHeaders.push(`${p.name}: `)
          }
        })
      }
      setHeaders(defaultHeaders.join('\n') + '\n')
      setResponse('')
      setStatus('')
      setError('')
    }
  }, [group, endpoint])

  const sendRequest = async () => {
    setLoading(true)
    setError('')
    setResponse('')
    setStatus('')

    try {
      const serviceId = group?.serviceId || group?.id || ''
      const path = extractPath(url)
      const headerMap: Record<string, string> = {}
      headers.split('\n').forEach((line) => {
        const idx = line.indexOf(':')
        if (idx > 0) {
          headerMap[line.slice(0, idx).trim()] = line.slice(idx + 1).trim()
        }
      })

      if (serviceId && PROXY_SERVICES.has(serviceId)) {
        const result = await proxyApi.call(
          serviceId,
          method,
          path,
          headerMap,
          body.trim() || undefined
        )
        setStatus(`${result.status}`)
        try {
          const json = JSON.parse(result.body)
          setResponse(JSON.stringify(json, null, 2))
        } catch {
          setResponse(result.body)
        }
      } else {
        // Fallback to direct fetch for admin-bff or unknown services
        const options: RequestInit = {
          method,
          headers: headerMap,
        }
        if (method !== 'GET' && method !== 'DELETE' && body.trim()) {
          options.body = body
        }
        const res = await fetch(url, options)
        const text = await res.text()
        setStatus(`${res.status} ${res.statusText}`)
        try {
          const json = JSON.parse(text)
          setResponse(JSON.stringify(json, null, 2))
        } catch {
          setResponse(text)
        }
      }
    } catch (err: any) {
      setError(err.message || 'Request failed')
    } finally {
      setLoading(false)
    }
  }

  const statusColor = (s: string) => {
    if (s.startsWith('2')) return 'text-emerald-600'
    if (s.startsWith('4')) return 'text-amber-600'
    if (s.startsWith('5')) return 'text-red-600'
    return 'text-slate-600'
  }

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <h2 className="text-lg font-bold text-slate-800">{t('devportal.playgroundTitle')}</h2>
        {endpoint && (
          <span className="text-xs text-slate-500">
            {endpoint.method} {endpoint.path}
          </span>
        )}
      </div>

      <Card>
        <div className="flex gap-2 mb-4">
          <select
            value={method}
            onChange={(e) => setMethod(e.target.value)}
            className="px-3 py-2 text-sm rounded-lg border border-slate-300 bg-white focus:outline-none focus:ring-2 focus:ring-primary-500"
          >
            {['GET', 'POST', 'PUT', 'DELETE', 'PATCH'].map((m) => (
              <option key={m} value={m}>{m}</option>
            ))}
          </select>
          <input
            type="text"
            value={url}
            onChange={(e) => setUrl(e.target.value)}
            placeholder={t('devportal.apiPlaygroundPlaceholder')}
            className="flex-1 px-3 py-2 text-sm rounded-lg border border-slate-300 focus:outline-none focus:ring-2 focus:ring-primary-500 font-mono"
          />
          <Button onClick={sendRequest} disabled={loading || !url}>
            {loading ? (
              <span className="flex items-center gap-1.5">
                <span className="w-3.5 h-3.5 border-2 border-white border-t-transparent rounded-full animate-spin" />
                {t('devportal.sending')}
              </span>
            ) : (
              <span className="flex items-center gap-1.5">
                <Send className="w-4 h-4" />
                {t('devportal.send')}
              </span>
            )}
          </Button>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
          <div>
            <label className="block text-xs font-semibold text-slate-600 uppercase mb-1.5">{t('devportal.headers')}</label>
            <textarea
              value={headers}
              onChange={(e) => setHeaders(e.target.value)}
              rows={5}
              className="w-full px-3 py-2 text-xs font-mono rounded-lg border border-slate-300 focus:outline-none focus:ring-2 focus:ring-primary-500 resize-y"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold text-slate-600 uppercase mb-1.5">{t('devportal.body')}</label>
            <textarea
              value={body}
              onChange={(e) => setBody(e.target.value)}
              rows={5}
              className="w-full px-3 py-2 text-xs font-mono rounded-lg border border-slate-300 focus:outline-none focus:ring-2 focus:ring-primary-500 resize-y"
            />
          </div>
        </div>
      </Card>

      {(status || response || error) && (
        <Card title={t('devportal.responseTitle')}>
          {status && (
            <div className="flex items-center gap-2 mb-3 pb-3 border-b border-slate-100">
              <span className="text-xs font-semibold text-slate-500">{t('devportal.statusColon')}</span>
              <span className={`text-sm font-bold ${statusColor(status)}`}>{status}</span>
            </div>
          )}
          {error ? (
            <div className="p-3 rounded-lg bg-red-50 border border-red-200">
              <p className="text-sm text-red-700">{error}</p>
            </div>
          ) : response ? (
            <pre className="text-xs font-mono bg-slate-900 text-slate-300 p-4 rounded-lg overflow-x-auto max-h-[400px] overflow-y-auto">
              {response}
            </pre>
          ) : null}
        </Card>
      )}
    </div>
  )
}
