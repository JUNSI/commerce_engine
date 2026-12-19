import { useState, useEffect } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import type { ApiGroup, ApiEndpoint } from '@/generated/apiData'
import ApiCatalog from './ApiCatalog'
import ApiPlayground from './ApiPlayground'
import EventCatalog from './EventCatalog'
import GrpcCatalog from './GrpcCatalog'

type TabId = 'apis' | 'playground' | 'events' | 'grpc'

export default function DevPortalPage() {
  const location = useLocation()
  const navigate = useNavigate()
  const activeTab = (location.pathname.split('/').pop() || 'apis') as TabId
  const [playgroundContext, setPlaygroundContext] = useState<{ group?: ApiGroup; endpoint?: ApiEndpoint }>({})

  useEffect(() => {
    if (location.pathname === '/devportal') {
      navigate('/devportal/apis', { replace: true })
    }
  }, [location.pathname, navigate])

  const handleTryItOut = (group: ApiGroup, endpoint: ApiEndpoint) => {
    setPlaygroundContext({ group, endpoint })
    navigate('/devportal/playground')
  }

  return (
    <div className="space-y-4">
      {activeTab === 'apis' && <ApiCatalog onTryItOut={handleTryItOut} />}
      {activeTab === 'playground' && <ApiPlayground group={playgroundContext.group} endpoint={playgroundContext.endpoint} />}
      {activeTab === 'events' && <EventCatalog />}
      {activeTab === 'grpc' && <GrpcCatalog />}
    </div>
  )
}
