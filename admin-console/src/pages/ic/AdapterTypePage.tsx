import { Navigate, useLocation, useParams } from 'react-router-dom'

const LEGACY_TYPE_MAP: Record<string, string> = {
  pay: 'payment',
  payment: 'payment',
  logi: 'logistics',
  logistics: 'logistics',
  oms: 'oms',
  sap: 'sap',
  crm: 'crm',
  channel: 'channel',
}

/**
 * Legacy adapter type page (`/ic/adapters/:type`). Redirects into the unified
 * integration shell Adapters tab with the type filter preselected.
 */
export default function AdapterTypePage() {
  const { type } = useParams<{ type?: string }>()
  const location = useLocation()
  const params = new URLSearchParams(location.search)
  params.set('tab', 'adapters')
  if (type) {
    const normalized = LEGACY_TYPE_MAP[type.toLowerCase()] || type.toLowerCase()
    params.set('type', normalized)
  }
  return <Navigate to={`/ic/landscape?${params.toString()}`} replace />
}
