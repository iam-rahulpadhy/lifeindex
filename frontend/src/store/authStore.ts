import { create } from 'zustand'
import { persist } from 'zustand/middleware'

interface AuthState {
  token: string | null
  username: string | null
  displayName: string | null
  bio: string | null
  quotation: string | null
  captureButtonName: string | null
  customDisciplines: string | null
  timezone: string | null
  aiAnalysisOptIn: boolean
  role: string | null
  setAuth: (
    token: string,
    username: string,
    displayName: string | null,
    bio: string | null,
    quotation: string | null,
    captureButtonName: string | null,
    customDisciplines: string | null,
    role: string,
    timezone?: string | null,
    aiAnalysisOptIn?: boolean,
  ) => void
  updateProfile: (data: {
    displayName?: string | null
    bio?: string | null
    quotation?: string | null
    captureButtonName?: string | null
    customDisciplines?: string | null
    timezone?: string | null
    aiAnalysisOptIn?: boolean
  }) => void
  clearAuth: () => void
}

export const useAuthStore = create<AuthState>()(
  persist(
    (set) => ({
      token: null,
      username: null,
      displayName: null,
      bio: null,
      quotation: null,
      captureButtonName: null,
      customDisciplines: null,
      timezone: 'UTC',
      aiAnalysisOptIn: false,
      role: null,
      setAuth: (
        token,
        username,
        displayName,
        bio,
        quotation,
        captureButtonName,
        customDisciplines,
        role,
        timezone = 'UTC',
        aiAnalysisOptIn = false,
      ) =>
        set({
          token,
          username,
          displayName,
          bio,
          quotation,
          captureButtonName,
          customDisciplines,
          role,
          timezone,
          aiAnalysisOptIn,
        }),
      updateProfile: (data) => set((state) => ({ ...state, ...data })),
      clearAuth: () =>
        set({
          token: null,
          username: null,
          displayName: null,
          bio: null,
          quotation: null,
          captureButtonName: null,
          customDisciplines: null,
          timezone: 'UTC',
          aiAnalysisOptIn: false,
          role: null,
        }),
    }),
    {
      name: 'lifeindex-simple-auth',   // localStorage key
    }
  )
)
