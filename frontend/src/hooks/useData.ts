import { useQuery } from '@tanstack/react-query'
import { stockApi } from '../api/stock'
import { ledgerApi } from '../api/ledger'
import { getMilestones } from '../api/milestones'
import { checkInsApi } from '../api/checkins'
import { authApi } from '../api/auth'

export function useAuthFeatures() {
  return useQuery({
    queryKey: ['auth', 'features'],
    queryFn: authApi.getFeatures,
    staleTime: 5 * 60 * 1000,
  })
}

export function useStockSummary() {
  return useQuery({
    queryKey: ['stock', 'summary'],
    queryFn: stockApi.getSummary,
    refetchInterval: 60_000,
    staleTime: 5 * 60 * 1000,
  })
}

export function useChartData(range: '1W' | '1M' | 'ALL') {
  return useQuery({
    queryKey: ['stock', 'chart', range],
    queryFn: () => stockApi.getChartData(range),
    staleTime: 5 * 60 * 1000,
  })
}

export function useGrowthEvents() {
  return useQuery({
    queryKey: ['stock', 'events'],
    queryFn: stockApi.getEvents,
    staleTime: 60_000,
  })
}

export function useLedger() {
  return useQuery({
    queryKey: ['ledger'],
    queryFn: ledgerApi.getAll,
    staleTime: 5 * 60 * 1000,
  })
}

export function useTodayCheckIn() {
  return useQuery({
    queryKey: ['checkins', 'today'],
    queryFn: checkInsApi.getToday,
    staleTime: 30_000,
  })
}

export function useCheckIns() {
  return useQuery({
    queryKey: ['checkins', 'history'],
    queryFn: checkInsApi.getAll,
    staleTime: 30_000,
  })
}

export function useMilestones() {
  return useQuery({
    queryKey: ['milestones'],
    queryFn: getMilestones,
    staleTime: 5 * 60 * 1000,
  })
}
