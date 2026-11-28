import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ChevronRight, ChevronDown, Globe, Play } from 'lucide-react'
import type { ApiGroup, ApiEndpoint } from '@/generated/apiData'
import { apiGroups } from '@/generated/apiData'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import Card from '@/components/ui/Card'

const methodColors: Record<string, string> = {
  GET: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  POST: 'bg-primary-50 text-primary-700 border-primary-200',
  PUT: 'bg-amber-50 text-amber-700 border-amber-200',
  DELETE: 'bg-red-50 text-red-700 border-red-200',
  PATCH: 'bg-purple-50 text-purple-700 border-purple-200',
}

function EndpointRow({ ep, onSelect, isActive }: {
  ep: ApiEndpoint
  onSelect: () => void
  isActive: boolean
}) {
  return (
    <button
      onClick={onSelect}
      className={`w-full text-left px-4 py-3 border-b border-slate-100 hover:bg-slate-50 transition-colors flex items-center gap-3 ${
        isActive ? 'bg-primary-50' : ''
      }`}
    >
      <span className={`text-[10px] font-bold px-1.5 py-0.5 rounded border flex-shrink-0 ${methodColors[ep.method]}`}>
        {ep.method}
      </span>
      <span className="text-xs font-mono text-slate-500 flex-shrink-0 truncate max-w-[180px]">{ep.path}</span>
      <span className="text-sm text-slate-700 truncate">{ep.summary}</span>
    </button>
  )
}

function ParamTable({ params }: { params?: Array<{ name: string; in: string; required?: boolean; type: string; description?: string; enum?: string[]; default?: any }> }) {
  const { t } = useTranslation()
  if (!params || params.length === 0) return <p className="text-sm text-slate-400 italic">{t('devportal.noParameters')}</p>
  return (
    <div className="overflow-x-auto rounded-lg border border-slate-200">
      <table className="w-full text-sm">
        <thead className="bg-slate-50 text-slate-600 text-xs font-semibold uppercase">
          <tr>
            <th className="px-3 py-2 text-left">{t('devportal.paramName')}</th>
            <th className="px-3 py-2 text-left">{t('devportal.paramIn')}</th>
            <th className="px-3 py-2 text-left">{t('devportal.paramType')}</th>
            <th className="px-3 py-2 text-left">{t('devportal.required')}</th>
            <th className="px-3 py-2 text-left">{t('devportal.paramDescription')}</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {params.map((p) => (
            <tr key={p.name} className="hover:bg-slate-50">
              <td className="px-3 py-2 font-mono text-xs text-slate-800">{p.name}</td>
              <td className="px-3 py-2 text-xs text-slate-500">{p.in}</td>
              <td className="px-3 py-2 text-xs text-slate-500">
                {p.type}
                {p.enum && <span className="text-slate-400 ml-1">[{p.enum.join(', ')}]</span>}
              </td>
              <td className="px-3 py-2">{p.required ? <Badge tone="danger" size="sm">{t('common.required')}</Badge> : <span className="text-xs text-slate-400">{t('common.optional')}</span>}</td>
              <td className="px-3 py-2 text-xs text-slate-500">{p.description || '-'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function ResponseTable({ responses }: { responses: ApiEndpoint['responses'] }) {
  return (
    <div className="space-y-2">
      {responses.map((r) => (
        <div key={r.code} className="flex items-start gap-3 p-3 rounded-lg bg-slate-50 border border-slate-100">
          <Badge tone={r.code.startsWith('2') ? 'success' : r.code.startsWith('4') ? 'warning' : 'danger'}>{r.code}</Badge>
          <div className="flex-1 min-w-0">
            <p className="text-sm text-slate-700">{r.description}</p>
            {r.example && (
              <pre className="mt-2 text-[11px] font-mono text-slate-600 bg-white p-2 rounded border border-slate-200 overflow-x-auto">
                {r.example}
              </pre>
            )}
          </div>
        </div>
      ))}
    </div>
  )
}

export default function ApiCatalog({ onTryItOut }: { onTryItOut?: (group: ApiGroup, ep: ApiEndpoint) => void }) {
  const { t } = useTranslation()
  const [expandedGroups, setExpandedGroups] = useState<Set<string>>(new Set(['order']))
  const [selectedEndpoint, setSelectedEndpoint] = useState<{ group: ApiGroup; ep: ApiEndpoint } | null>(null)
  const [search, setSearch] = useState('')

  const toggleGroup = (id: string) => {
    setExpandedGroups((prev) => {
      const next = new Set(prev)
      if (next.has(id)) next.delete(id)
      else next.add(id)
      return next
    })
  }

  const filteredGroups = apiGroups.map((g) => ({
    ...g,
    endpoints: g.endpoints.filter(
      (ep) =>
        ep.summary.toLowerCase().includes(search.toLowerCase()) ||
        ep.path.toLowerCase().includes(search.toLowerCase())
    ),
  })).filter((g) => g.endpoints.length > 0)

  return (
    <div className="flex h-[calc(100vh-140px)] gap-4">
      {/* Left sidebar: groups + endpoints */}
      <div className="w-[420px] flex-shrink-0 flex flex-col bg-white rounded-xl border border-slate-200 overflow-hidden">
        <div className="p-3 border-b border-slate-100">
          <input
            type="text"
            placeholder={t('devportal.searchApis')}
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="w-full px-3 py-2 text-sm rounded-lg border border-slate-300 focus:outline-none focus:ring-2 focus:ring-primary-500 focus:border-primary-500"
          />
        </div>
        <div className="flex-1 overflow-y-auto">
          {filteredGroups.map((group) => (
            <div key={group.id}>
              <button
                onClick={() => toggleGroup(group.id)}
                className="w-full flex items-center gap-2 px-3 py-2.5 text-sm font-semibold text-slate-700 hover:bg-slate-50 transition-colors"
              >
                {expandedGroups.has(group.id) ? (
                  <ChevronDown className="w-4 h-4 text-slate-400" />
                ) : (
                  <ChevronRight className="w-4 h-4 text-slate-400" />
                )}
                <span className="truncate">{group.name}</span>
                <Badge tone={group.status === 'stable' ? 'success' : 'warning'} size="sm">{group.status}</Badge>
                <span className="ml-auto text-xs text-slate-400">{group.endpoints.length}</span>
              </button>
              {expandedGroups.has(group.id) && (
                <div>
                  {group.endpoints.map((ep, idx) => (
                    <EndpointRow
                      key={`${ep.method}-${ep.path}-${idx}`}
                      ep={ep}
                      isActive={selectedEndpoint?.ep === ep}
                      onSelect={() => setSelectedEndpoint({ group, ep })}
                    />
                  ))}
                </div>
              )}
            </div>
          ))}
        </div>
      </div>

      {/* Right panel: detail */}
      <div className="flex-1 overflow-y-auto">
        {selectedEndpoint ? (
          <div className="space-y-4">
            <Card>
              <div className="flex items-start justify-between">
                <div>
                  <div className="flex items-center gap-3 mb-2">
                    <span className={`text-xs font-bold px-2 py-1 rounded border ${methodColors[selectedEndpoint.ep.method]}`}>
                      {selectedEndpoint.ep.method}
                    </span>
                    <span className="text-sm font-mono text-slate-600">{selectedEndpoint.group.serviceUrl}{selectedEndpoint.ep.path}</span>
                  </div>
                  <h2 className="text-lg font-bold text-slate-800">{selectedEndpoint.ep.summary}</h2>
                  {selectedEndpoint.ep.description && (
                    <p className="text-sm text-slate-500 mt-1">{selectedEndpoint.ep.description}</p>
                  )}
                </div>
                {onTryItOut && (
                  <Button onClick={() => onTryItOut(selectedEndpoint.group, selectedEndpoint.ep)}>
                    <Play className="w-4 h-4 mr-1.5" />
                    {t('devportal.tryItOut')}
                  </Button>
                )}
              </div>
            </Card>

            {selectedEndpoint.ep.parameters && selectedEndpoint.ep.parameters.length > 0 && (
              <Card title={t('devportal.parameters')}>
                <ParamTable params={selectedEndpoint.ep.parameters} />
              </Card>
            )}

            {selectedEndpoint.ep.requestBody && (
              <Card title={t('devportal.requestBody')}>
                <p className="text-xs text-slate-500 mb-2">{selectedEndpoint.ep.requestBody.contentType} · {t(selectedEndpoint.ep.requestBody.example !== undefined ? 'devportal.exampleTitle' : 'devportal.schema')}</p>
                <pre className="text-xs font-mono bg-slate-900 text-slate-300 p-4 rounded-lg overflow-x-auto">
                  {selectedEndpoint.ep.requestBody.example ?? selectedEndpoint.ep.requestBody.schema}
                </pre>
              </Card>
            )}

            <Card title={t('devportal.responses')}>
              <ResponseTable responses={selectedEndpoint.ep.responses} />
            </Card>

            <Card title={t('devportal.serviceInfo')}>
              <div className="grid grid-cols-2 gap-4 text-sm">
                <div>
                  <span className="text-slate-500">{t('devportal.serviceLabel')}:</span>{' '}
                  <span className="font-medium text-slate-800">{selectedEndpoint.group.name}</span>
                </div>
                <div>
                  <span className="text-slate-500">{t('devportal.versionLabel')}:</span>{' '}
                  <span className="font-medium text-slate-800">{selectedEndpoint.group.version}</span>
                </div>
                <div>
                  <span className="text-slate-500">{t('devportal.baseUrl')}:</span>{' '}
                  <span className="font-mono text-slate-800">{selectedEndpoint.group.serviceUrl}</span>
                </div>
                <div>
                  <span className="text-slate-500">{t('devportal.statusLabel')}:</span>{' '}
                  <Badge tone={selectedEndpoint.group.status === 'stable' ? 'success' : 'warning'}>
                    {selectedEndpoint.group.status}
                  </Badge>
                </div>
              </div>
            </Card>
          </div>
        ) : (
          <div className="flex flex-col items-center justify-center h-full text-slate-400">
            <Globe className="w-12 h-12 mb-3 opacity-30" />
            <p className="text-sm">{t('devportal.selectEndpoint')}</p>
          </div>
        )}
      </div>
    </div>
  )
}
