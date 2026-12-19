import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { Zap, Copy, Check, Info, RefreshCw } from 'lucide-react'
import { eventSchemas as staticEventSchemas } from '@/generated/apiData'
import { eventSchemaApi } from '@/services/api'
import Badge from '@/components/ui/Badge'
import Card from '@/components/ui/Card'

/**
 * Event Schema Catalog
 *
 * Fetches event schemas from /admin/api/v1/event-schemas endpoint.
 * Falls back to statically-defined schemas if the API is unavailable.
 * In production, the backend should integrate with a Schema Registry
 * (e.g., Confluent Schema Registry) to reflect actual runtime definitions.
 */
export default function EventCatalog() {
  const { t } = useTranslation()
  const [copied, setCopied] = useState(false)
  const [search, setSearch] = useState('')

  const {
    data: apiSchemas = [],
    isLoading,
    error,
    refetch,
  } = useQuery({
    queryKey: ['eventSchemas'],
    queryFn: eventSchemaApi.list,
    staleTime: 5 * 60 * 1000,
  })

  const eventSchemas = apiSchemas.length > 0 ? apiSchemas : staticEventSchemas
  const [selectedEvent, setSelectedEvent] = useState(eventSchemas[0])

  useEffect(() => {
    if (eventSchemas.length > 0 && !selectedEvent) {
      setSelectedEvent(eventSchemas[0])
    }
  }, [eventSchemas, selectedEvent])

  const filtered = eventSchemas.filter(
    (e: any) =>
      e.name.toLowerCase().includes(search.toLowerCase()) ||
      e.ceType.toLowerCase().includes(search.toLowerCase())
  )

  const copyExample = () => {
    navigator.clipboard.writeText(selectedEvent.example)
    setCopied(true)
    setTimeout(() => setCopied(false), 2000)
  }

  return (
    <div className="flex h-[calc(100vh-140px)] gap-4 flex-col">
      {/* Data source notice */}
      <div className={`flex items-center gap-2 px-3 py-2 rounded-lg text-xs ${apiSchemas.length > 0 ? 'bg-green-50 border border-green-200 text-green-700' : 'bg-amber-50 border border-amber-200 text-amber-700'}`}>
        {apiSchemas.length > 0 ? <RefreshCw className="w-3.5 h-3.5 flex-shrink-0" /> : <Info className="w-3.5 h-3.5 flex-shrink-0" />}
        <span>
          {apiSchemas.length > 0
            ? (t('devportal.dynamicEventNotice') || '已接入后端事件 Schema API')
            : (t('devportal.staticEventNotice') || '当前显示静态定义的事件 Schema。生产环境应接入 Schema Registry 获取实时定义。')}
        </span>
        {error && (
          <button onClick={() => refetch()} className="ml-auto text-xs underline hover:no-underline">
            {t('common.retry') || '重试'}
          </button>
        )}
      </div>
      <div className="flex flex-1 gap-4">
      {/* Left sidebar */}
      <div className="w-[320px] flex-shrink-0 flex flex-col bg-white rounded-xl border border-slate-200 overflow-hidden">
        <div className="p-3 border-b border-slate-100">
          <input
            type="text"
            placeholder={t('devportal.searchEvents')}
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="w-full px-3 py-2 text-sm rounded-lg border border-slate-300 focus:outline-none focus:ring-2 focus:ring-primary-500"
          />
        </div>
        <div className="flex-1 overflow-y-auto">
          {isLoading ? (
            <div className="p-4 text-xs text-slate-400 text-center">{t('common.loading') || '加载中...'}</div>
          ) : (
            filtered.map((evt: any) => (
            <button
              key={evt.name}
              onClick={() => { setSelectedEvent(evt); setCopied(false) }}
              className={`w-full text-left px-4 py-3 border-b border-slate-100 hover:bg-slate-50 transition-colors ${
                selectedEvent.name === evt.name ? 'bg-primary-50' : ''
              }`}
            >
              <div className="flex items-center gap-2">
                <Zap className="w-3.5 h-3.5 text-amber-500" />
                <span className="text-sm font-medium text-slate-800">{evt.name}</span>
              </div>
              <p className="text-[11px] text-slate-400 mt-0.5 truncate">{evt.ceType}</p>
            </button>
          ))
          )}
        </div>
      </div>

      {/* Right panel */}
      <div className="flex-1 overflow-y-auto space-y-4">
        <Card>
          <div className="flex items-start justify-between">
            <div>
              <div className="flex items-center gap-3 mb-2">
                <Zap className="w-5 h-5 text-amber-500" />
                <h2 className="text-lg font-bold text-slate-800">{selectedEvent.name}</h2>
                <Badge tone="info">{selectedEvent.status}</Badge>
              </div>
              <p className="text-xs font-mono text-slate-500">{selectedEvent.ceType}</p>
              <p className="text-sm text-slate-600 mt-2">{selectedEvent.description}</p>
            </div>
          </div>
        </Card>

        <Card
          title={t('devportal.exampleTitle')}
          className="relative"
        >
          <button
            onClick={copyExample}
            className="absolute top-4 right-4 text-xs text-slate-400 hover:text-slate-600 flex items-center gap-1"
          >
            {copied ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
            {copied ? t('common.copied') : t('common.copy')}
          </button>
          <pre className="text-xs font-mono bg-slate-900 text-slate-300 p-4 rounded-lg overflow-x-auto">
            {selectedEvent.example}
          </pre>
        </Card>
      </div>
    </div>
  </div>
  )
}
