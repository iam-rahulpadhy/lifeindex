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
    timezone?: string | null
  ) => void
  updateProfile: (data: {
    displayName?: string | null
    bio?: string | null
    quotation?: string | null
    captureButtonName?: string | null
    customDisciplines?: string | null
    timezone?: string | null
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
      role: null,
      setAuth: (token, username, displayName, bio, quotation, captureButtonName, customDisciplines, role, timezone = 'UTC') =>
        set({ token, username, displayName, bio, quotation, captureButtonName, customDisciplines, role, timezone }),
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
          role: null,
        }),
    }),
    {
      name: 'lifeindex-auth',   // localStorage key
    }
  )
)
