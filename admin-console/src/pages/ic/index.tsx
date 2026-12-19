import { Navigate } from 'react-router-dom'

/**
 * Legacy OMS integration hub (`/ic/oms`). The unified integration shell at
 * `/ic/landscape` is now the single entry point backed by Integration Runtime.
 */
export default function ICPage() {
  return <Navigate to="/ic/landscape?tab=oms" replace />
}
