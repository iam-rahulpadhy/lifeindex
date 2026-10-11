import apiClient from './apiClient'
import type { DailyLedger } from '../types'

export const ledgerApi = {
  getAll: async (): Promise<DailyLedger[]> => {
    const res = await apiClient.get<DailyLedger[]>('/ledger')
    return res.data
  },

  getById: async (id: string): Promise<DailyLedger> => {
    const res = await apiClient.get<DailyLedger>(`/ledger/${id}`)
    return res.data
  },
}
