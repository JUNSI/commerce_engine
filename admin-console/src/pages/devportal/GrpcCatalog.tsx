import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { Server, ArrowRight, Info, RefreshCw } from 'lucide-react'
import { grpcServices as staticGrpcServices } from '@/generated/apiData'
import { grpcServiceApi } from '@/services/api'
import Card from '@/components/ui/Card'

/**
 * gRPC Service Catalog
 *
 * Fetches gRPC service definitions from /admin/api/v1/grpc-services endpoint.
 * Falls back to statically-defined services if the API is unavailable.
 * In production, the backend should integrate with a Proto Registry
 * (e.g., Buf Schema Registry) to reflect actual runtime proto definitions.
 */
export default function GrpcCatalog() {
  const { t } = useTranslation()
  const [selectedMessage, setSelectedMessage] = useState<string | null>(null)

  const {
    data: apiServices = [],
    isLoading,
    error,
    refetch,
  } = useQuery({
    queryKey: ['grpcServices'],
    queryFn: grpcServiceApi.list,
    staleTime: 5 * 60 * 1000,
  })

  const grpcServices = apiServices.length > 0 ? apiServices : staticGrpcServices
  const [selectedService, setSelectedService] = useState<any>(grpcServices[0])

  useEffect(() => {
    if (grpcServices.length > 0 && !selectedService) {
      setSelectedService(grpcServices[0])
    }
  }, [grpcServices, selectedService])

  const msg = selectedMessage && selectedService
    ? selectedService.messages.find((m: any) => m.name === selectedMessage)
    : null

  return (
    <div className="flex h-[calc(100vh-140px)] gap-4 flex-col">
      {/* Data source notice */}
      <div className={`flex items-center gap-2 px-3 py-2 rounded-lg text-xs ${apiServices.length > 0 ? 'bg-green-50 border border-green-200 text-green-700' : 'bg-amber-50 border border-amber-200 text-amber-700'}`}>
        {apiServices.length > 0 ? <RefreshCw className="w-3.5 h-3.5 flex-shrink-0" /> : <Info className="w-3.5 h-3.5 flex-shrink-0" />}
        <span>
          {apiServices.length > 0
            ? (t('devportal.dynamicGrpcNotice') || '已接入后端 gRPC 服务定义 API')
            : (t('devportal.staticGrpcNotice') || '当前显示静态定义的 gRPC 服务。生产环境应接入 Proto Registry 获取实时定义。')}
        </span>
        {error && (
          <button onClick={() => refetch()} className="ml-auto text-xs underline hover:no-underline">
            {t('common.retry') || '重试'}
          </button>
        )}
      </div>
      <div className="flex flex-1 gap-4">
      {/* Left sidebar */}
      <div className="w-[280px] flex-shrink-0 flex flex-col bg-white rounded-xl border border-slate-200 overflow-hidden">
        <div className="p-3 border-b border-slate-100">
          <p className="text-xs font-semibold text-slate-500 uppercase">{t('devportal.grpcServicesTitle')}</p>
        </div>
        <div className="flex-1 overflow-y-auto">
          {isLoading ? (
            <div className="p-4 text-xs text-slate-400 text-center">{t('common.loading') || '加载中...'}</div>
          ) : (
            grpcServices.map((svc: any) => (
            <button
              key={svc.name}
              onClick={() => { setSelectedService(svc); setSelectedMessage(null) }}
              className={`w-full text-left px-4 py-3 border-b border-slate-100 hover:bg-slate-50 transition-colors flex items-center gap-2 ${
                selectedService.name === svc.name ? 'bg-primary-50' : ''
              }`}
            >
              <Server className="w-4 h-4 text-slate-400" />
              <span className="text-sm font-medium text-slate-800">{svc.name}</span>
            </button>
          ))
          )}
        </div>
      </div>

      {/* Right panel */}
      <div className="flex-1 overflow-y-auto space-y-4">
        <Card>
          <div className="flex items-center gap-3 mb-2">
            <Server className="w-5 h-5 text-primary-600" />
            <h2 className="text-lg font-bold text-slate-800">{selectedService.name}</h2>
          </div>
          <p className="text-xs font-mono text-slate-500">{t('devportal.package')} {selectedService.package}</p>
        </Card>

        <Card title={t('devportal.rpcMethods')}>
          <div className="space-y-3">
            {selectedService.methods.map((m: any) => (
              <div
                key={m.name}
                className="flex items-center gap-3 p-3 rounded-lg bg-slate-50 border border-slate-100"
              >
                <span className="text-sm font-semibold text-slate-800 min-w-[120px]">{m.name}</span>
                <button
                  onClick={() => setSelectedMessage(m.request)}
                  className="text-xs font-mono px-2 py-1 rounded bg-white border border-slate-200 text-primary-700 hover:bg-primary-50 transition-colors"
                >
                  {m.request}
                </button>
                <ArrowRight className="w-3.5 h-3.5 text-slate-400" />
                <button
                  onClick={() => setSelectedMessage(m.response)}
                  className="text-xs font-mono px-2 py-1 rounded bg-white border border-slate-200 text-primary-700 hover:bg-primary-50 transition-colors"
                >
                  {m.response}
                </button>
                {m.description && <span className="text-xs text-slate-500 ml-auto">{m.description}</span>}
              </div>
            ))}
          </div>
        </Card>

        <Card title={t('devportal.messages')}>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            {selectedService.messages.map((msgDef: any) => (
              <div
                key={msgDef.name}
                onClick={() => setSelectedMessage(msgDef.name)}
                className={`p-3 rounded-lg border cursor-pointer transition-colors ${
                  selectedMessage === msgDef.name
                    ? 'border-primary-300 bg-primary-50'
                    : 'border-slate-200 hover:bg-slate-50'
                }`}
              >
                <p className="text-sm font-semibold text-slate-800 mb-2">{msgDef.name}</p>
                <div className="space-y-1">
                  {msgDef.fields.map((f: any) => (
                    <div key={f.name} className="flex items-center gap-2 text-xs">
                      <span className="text-slate-400">{f.number}</span>
                      <span className="font-mono text-slate-600">{f.type}</span>
                      <span className="font-mono text-slate-800">{f.name}</span>
                    </div>
                  ))}
                </div>
              </div>
            ))}
          </div>
        </Card>

        {msg && (
          <Card title={`${t('devportal.messages')}: ${msg.name}`}>
            <pre className="text-xs font-mono bg-slate-900 text-slate-300 p-4 rounded-lg overflow-x-auto">
{`message ${msg.name} {
${msg.fields.map((f: any) => `  ${f.type} ${f.name} = ${f.number};`).join('\n')}
}`}
            </pre>
          </Card>
        )}
      </div>
    </div>
  </div>
  )
}
