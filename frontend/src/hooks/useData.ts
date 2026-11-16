import { useEffect, useRef } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { stockApi } from '../api/stock'
import { ledgerApi } from '../api/ledger'
import { getMilestones } from '../api/milestones'
import { checkInsApi } from '../api/checkins'
import { authApi } from '../api/auth'
import type { DailyCheckInStatus, EvaluationJobStatus } from '../types'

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

function isJobActive(status?: EvaluationJobStatus | null): boolean {
  return status === 'PENDING' || status === 'PROCESSING'
}

export function useTodayCheckIn() {
  const queryClient = useQueryClient()
  const prevStatusRef = useRef<DailyCheckInStatus | undefined>()

  const query = useQuery({
    queryKey: ['checkins', 'today'],
    queryFn: checkInsApi.getToday,
    staleTime: 15_000,
    refetchInterval: (q) => {
      const data = q.state.data
      if (data?.status === 'PENDING_EVALUATION' && isJobActive(data.evaluationJob?.status ?? 'PENDING')) {
        return Math.min(10_000, 2500 + Math.max(0, q.state.dataUpdateCount - 1) * 1500)
      }
      return false
    },
  })

  useEffect(() => {
    const currentStatus = query.data?.status
    if (prevStatusRef.current === 'PENDING_EVALUATION' && currentStatus === 'EVALUATED') {
      queryClient.invalidateQueries({ queryKey: ['stock'] })
      queryClient.invalidateQueries({ queryKey: ['checkins', 'history'] })
    }
    prevStatusRef.current = currentStatus
  }, [query.data?.status, queryClient])

  return query
}

export function useCheckIns() {
  return useQuery({
    queryKey: ['checkins', 'history'],
    queryFn: checkInsApi.getAll,
    staleTime: 30_000,
    refetchInterval: (q) => {
      const hasActive = (q.state.data ?? []).some(
        (c) => c.status === 'PENDING_EVALUATION' && isJobActive(c.evaluationJob?.status ?? 'PENDING')
      )
      return hasActive ? 6000 : false
    },
  })
}

export function useEvaluationJob(jobId?: string | null) {
  const queryClient = useQueryClient()
  const prevJobStatusRef = useRef<EvaluationJobStatus | undefined>()

  const query = useQuery({
    queryKey: ['evaluation-job', jobId],
    queryFn: () => checkInsApi.getEvaluationJob(jobId!),
    enabled: Boolean(jobId),
    staleTime: 1_500,
    refetchInterval: (q) => {
      const status = q.state.data?.status
      if (!status || isJobActive(status)) {
        return Math.min(8_000, 2000 + Math.max(0, q.state.dataUpdateCount - 1) * 1500)
      }
      return false
    },
  })

  useEffect(() => {
    const status = query.data?.status
    if (isJobActive(prevJobStatusRef.current) && (status === 'COMPLETED' || status === 'FAILED' || status === 'CANCELLED')) {
      queryClient.invalidateQueries({ queryKey: ['checkins'] })
      if (status === 'COMPLETED') {
        queryClient.invalidateQueries({ queryKey: ['stock'] })
      }
    }
    prevJobStatusRef.current = status
  }, [query.data?.status, queryClient])

  return query
}

export function useMilestones() {
  return useQuery({
    queryKey: ['milestones'],
    queryFn: getMilestones,
    staleTime: 5 * 60 * 1000,
  })
}
