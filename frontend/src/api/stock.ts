import apiClient from './apiClient'
import type { GrowthEvent, StockChartPoint, StockSummary } from '../types'

export const stockApi = {
  getSummary: async (): Promise<StockSummary> => {
    const res = await apiClient.get<StockSummary>('/stock/summary')
    return res.data
  },

  getChartData: async (range: '1W' | '1M' | 'ALL'): Promise<StockChartPoint[]> => {
    const res = await apiClient.get<StockChartPoint[]>(`/stock/chart?range=${range}`)
    return res.data
  },

  getEvents: async (): Promise<GrowthEvent[]> => {
    const res = await apiClient.get<GrowthEvent[]>('/stock/events')
    return res.data
  },
}
