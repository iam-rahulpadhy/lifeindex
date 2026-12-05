import apiClient from './apiClient'
import type { DailyCheckIn, ConfirmReflectionRequest, EveningReflectionRequest, MorningPlanRequest } from '../types'

export const checkInsApi = {
  getToday: async (): Promise<DailyCheckIn> => {
    const res = await apiClient.get<DailyCheckIn>('/checkins/today')
    return res.data
  },

  getAll: async (): Promise<DailyCheckIn[]> => {
    const res = await apiClient.get<DailyCheckIn[]>('/checkins')
    return res.data
  },

  getById: async (id: string): Promise<DailyCheckIn> => {
    const res = await apiClient.get<DailyCheckIn>(`/checkins/${id}`)
    return res.data
  },

  savePlanDraft: async (data: MorningPlanRequest): Promise<DailyCheckIn> => {
    const res = await apiClient.put<DailyCheckIn>('/checkins/today/plan', data)
    return res.data
  },

  commitPlan: async (data?: MorningPlanRequest): Promise<DailyCheckIn> => {
    const res = await apiClient.post<DailyCheckIn>('/checkins/today/plan/commit', data ?? null)
    return res.data
  },

  saveEveningDraft: async (data: EveningReflectionRequest): Promise<DailyCheckIn> => {
    const res = await apiClient.put<DailyCheckIn>('/checkins/today/evening', data)
    return res.data
  },

  previewReflection: async (data: EveningReflectionRequest): Promise<DailyCheckIn> => {
    const res = await apiClient.post<DailyCheckIn>('/checkins/today/preview', data)
    return res.data
  },

  submitReflection: async (data: ConfirmReflectionRequest): Promise<DailyCheckIn> => {
    const res = await apiClient.post<DailyCheckIn>('/checkins/today/submit', data)
    return res.data
  },

}
