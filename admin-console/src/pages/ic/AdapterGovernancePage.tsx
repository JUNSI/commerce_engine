import { Navigate, useLocation } from 'react-router-dom'

/**
 * Legacy adapter governance page. Redirects into the unified integration shell
 * Adapters tab while preserving deep-link query params such as `detail`.
 */
export default function AdapterGovernancePage() {
  const location = useLocation()
  const params = new URLSearchParams(location.search)
  params.set('tab', 'adapters')
  return <Navigate to={`/ic/landscape?${params.toString()}`} replace />
}
