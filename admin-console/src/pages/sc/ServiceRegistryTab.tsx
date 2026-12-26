import { useState } from 'react'
import { Navigate, useSearchParams } from 'react-router-dom'
import ServicesTab from './service-registry/ServicesTab'
import ServiceDetailDrawer from './service-registry/ServiceDetailDrawer'

/**
 * Service Catalog is intentionally a single read-only view: live Runtime/BFF
 * deployment state + governed metadata. Legacy architecture topology,
 * dependency ledger tabs and in-console YAML writes were retired in favor of
 * Kubernetes discovery and GitOps-managed metadata.
 */
export default function ServiceRegistryTab() {
  const [searchParams] = useSearchParams()
  const [detailService, setDetailService] = useState<string | null>(null)
  if (searchParams.get('tab') === 'saga') {
    return <Navigate to="/sc/saga-management" replace />
  }
  return (
    <div className="min-w-0 space-y-4">
      <ServicesTab onOpenService={setDetailService} />
      <ServiceDetailDrawer
        serviceName={detailService}
        onClose={() => setDetailService(null)}
        onSelectService={setDetailService}
      />
    </div>
  )
}
