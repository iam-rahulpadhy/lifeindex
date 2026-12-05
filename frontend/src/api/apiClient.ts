/// <reference types="vite/client" />
import axios from 'axios'
import { useAuthStore } from '../store/authStore'

function resolveApiBaseUrl(rawUrl?: string): string {
  const candidate = rawUrl?.trim()
  if (!candidate) {
    return '/api'
  }
  const normalized = candidate.replace(/\/+$/, '')
  if (normalized.startsWith('http://') || normalized.startsWith('https://')) {
    return normalized.endsWith('/api') ? normalized : `${normalized}/api`
  }
  return normalized
}

export const API_BASE_URL = resolveApiBaseUrl(
  import.meta.env.VITE_API_BASE_URL || import.meta.env.VITE_API_URL
)

const apiClient = axios.create({
  baseURL: API_BASE_URL,
  timeout: 35000,
  headers: {
    'Content-Type': 'application/json',
  },
})

// ─── Request Interceptor: Attach JWT ──────────────────────────────────────
apiClient.interceptors.request.use((config) => {
  const token = useAuthStore.getState().token
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// ─── Response Interceptor: Handle 401 ─────────────────────────────────────
apiClient.interceptors.response.use(
  (response) => {
    if (typeof response.data === 'string' && response.data.trim().toLowerCase().startsWith('<!doctype html>')) {
      console.error('API returned HTML instead of JSON. The backend is likely unreachable.')
      return Promise.reject(new Error('Backend unreachable'))
    }
    return response
  },
  (error) => {
    if (error.response?.status === 401) {
      useAuthStore.getState().clearAuth()
      if (window.location.pathname !== '/login') {
        window.location.href = '/login'
      }
    }
    return Promise.reject(error)
  }
)

export default apiClient
