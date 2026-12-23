import { useQuery } from '@tanstack/react-query'
import { serviceRegistryApi } from '@/services/api'
import { normalizePage, type ServiceItem } from './utils'

/**
 * Shared full-catalog fetch (contract-sized). One cache entry serves the catalog
 * grid and the detail drawer's embedded-module reverse lookup, so grouping and
 * host/child navigation never issue duplicate requests.
 */
export function useAllServices(autoRefresh = false, enabled = true) {
  return useQuery({
    queryKey: ['service-registry-all'],
    queryFn: async () => {
      const res = await serviceRegistryApi.listServices({ page: 0, size: 200, includeLegacy: true })
      return normalizePage<ServiceItem>(res, 0, 200)
    },
    enabled,
    placeholderData: (previousData) => previousData,
    refetchInterval: autoRefresh ? 30_000 : false,
  })
}
