import { useQuery } from '@tanstack/react-query'
import { monitoringApi } from '@/services/api'

export function useRuntimeMetrics() {
  return useQuery({
    queryKey: ['dc', 'monitoring-runtime-metrics'],
    queryFn: () => monitoringApi.runtimeMetrics(),
    refetchInterval: 30000,
    refetchIntervalInBackground: false,
    staleTime: 10000,
    retry: 1,
  })
}

export function useDomainSummary() {
  return useQuery({
    queryKey: ['dc', 'monitoring-domain-summary'],
    queryFn: () => monitoringApi.domainSummary(),
    refetchInterval: 30000,
    refetchIntervalInBackground: false,
    staleTime: 10000,
    retry: 1,
  })
}
