import { useCallback } from 'react'
import { useQuery } from '@tanstack/react-query'
import api from '@/services/api'

export type ModuleKey = 'approvals' | 'compliance' | 'referentials' | 'saga'

export function moduleKeyForRoute(to: string): ModuleKey | null {
  const path = to.split('?')[0]
  if (path === '/sc/approvals') return 'approvals'
  if (path === '/sc/compliance') return 'compliance'
  if (path === '/sc/referentials') return 'referentials'
  if (path === '/sc/saga-management' || path === '/sc/saga-designer') return 'saga'
  return null
}

export function useModuleAvailability() {
  const query = useQuery({
    queryKey: ['platform-module-availability'],
    queryFn: async () => {
      const res: any = await api.get('/admin/api/v1/platform/module-availability')
      const modules = res?.modules && typeof res.modules === 'object' ? res.modules : res
      return modules && typeof modules === 'object' ? (modules as Record<string, boolean>) : {}
    },
    staleTime: 30_000,
    retry: false,
  })
  const data = query.data
  const isModuleEnabled = useCallback(
    (key: ModuleKey | null) => {
      if (!key) return true
      if (!data) return true
      return data[key] !== false
    },
    [data],
  )
  return { isModuleEnabled, loading: query.isLoading, data, refetch: query.refetch }
}
