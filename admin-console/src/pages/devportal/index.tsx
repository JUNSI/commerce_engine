import { useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import type { ApiGroup, ApiEndpoint } from '@/generated/apiData'
import ApiCatalog from './ApiCatalog'
import ApiPlayground from './ApiPlayground'
import EventCatalog from './EventCatalog'
import GrpcCatalog from './GrpcCatalog'

type TabId = 'apis' | 'playground' | 'events' | 'grpc'

export default function DevPortalPage() {
  const { t } = useTranslation()
  const location = useLocation()
  const navigate = useNavigate()
  const activeTab = (location.pathname.split('/').pop() || 'apis') as TabId
  const [playgroundContext, setPlaygroundContext] = useState<{ group?: ApiGroup; endpoint?: ApiEndpoint }>({})

  const handleTryItOut = (group: ApiGroup, endpoint: ApiEndpoint) => {
    setPlaygroundContext({ group, endpoint })
    navigate('/devportal/playground')
  }

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-bold text-slate-800">{t('devportal.title')}</h1>
        <p className="text-sm text-slate-500 mt-1">{t('devportal.subtitle')}</p>
      </div>
      {activeTab === 'apis' && <ApiCatalog onTryItOut={handleTryItOut} />}
      {activeTab === 'playground' && <ApiPlayground group={playgroundContext.group} endpoint={playgroundContext.endpoint} />}
      {activeTab === 'events' && <EventCatalog />}
      {activeTab === 'grpc' && <GrpcCatalog />}
    </div>
  )
}
