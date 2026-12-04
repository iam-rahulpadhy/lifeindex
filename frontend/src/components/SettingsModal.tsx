import { useState, useEffect } from 'react'
import { useNavigate } from 'react-router-dom'
import { motion, AnimatePresence } from 'framer-motion'
import { X, Download, Trash2 } from 'lucide-react'
import { useQueryClient } from '@tanstack/react-query'
import { useAuthStore } from '../store/authStore'
import apiClient from '../api/apiClient'
import { authApi } from '../api/auth'
import { useAuthFeatures } from '../hooks/useData'
import BooleanToggle from './BooleanToggle'

interface SettingsModalProps {
  isOpen: boolean
  onClose: () => void
}

const MAX_AVATAR_BYTES = 2 * 1024 * 1024
const ALLOWED_AVATAR_TYPES = ['image/png', 'image/jpeg', 'image/webp']
const COMMON_TIMEZONES = [
  'UTC',
  'America/New_York',
  'America/Chicago',
  'America/Denver',
  'America/Los_Angeles',
  'Europe/London',
  'Europe/Berlin',
  'Asia/Dubai',
  'Asia/Kolkata',
  'Asia/Singapore',
  'Asia/Tokyo',
  'Australia/Sydney',
]

export default function SettingsModal({ isOpen, onClose }: SettingsModalProps) {
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const { displayName, bio, quotation, captureButtonName, customDisciplines, timezone, aiAnalysisOptIn, milestonePenaltyOptIn, demoAccount, updateProfile, clearAuth } = useAuthStore()
  const { data: features } = useAuthFeatures()

  const [editName, setEditName] = useState(displayName || '')
  const [editBio, setEditBio] = useState(bio || '')
  const [editQuotation, setEditQuotation] = useState(quotation || '')
  const [btnName, setBtnName] = useState(captureButtonName || 'Daily Overview')
  const [disciplines, setDisciplines] = useState(
    customDisciplines ? customDisciplines.split(',').join('\n') : ''
  )
  const [editTimezone, setEditTimezone] = useState(timezone || 'UTC')
  const [editAiOptIn, setEditAiOptIn] = useState(Boolean(aiAnalysisOptIn))
  const [editMilestonePenaltyOptIn, setEditMilestonePenaltyOptIn] = useState(Boolean(milestonePenaltyOptIn))
  const [saving, setSaving] = useState(false)
  const [exporting, setExporting] = useState(false)
  const [confirmDeleteAccount, setConfirmDeleteAccount] = useState(false)
  const [deletingAccount, setDeletingAccount] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [avatarFile, setAvatarFile] = useState<File | null>(null)
  const [avatarPreview, setAvatarPreview] = useState<string | null>(null)
  const username = useAuthStore(s => s.username)

  useEffect(() => {
    if (isOpen) {
      setEditName(displayName || '')
      setEditBio(bio || '')
      setEditQuotation(quotation || '')
      setBtnName(captureButtonName || 'Daily Overview')
      setDisciplines(customDisciplines ? customDisciplines.split(',').join('\n') : '')
      setEditTimezone(timezone || 'UTC')
      setEditAiOptIn(Boolean(aiAnalysisOptIn))
      setEditMilestonePenaltyOptIn(Boolean(milestonePenaltyOptIn))
      setAvatarFile(null)
      setAvatarPreview(null)
      setConfirmDeleteAccount(false)
      setError(null)
    }
  }, [isOpen, displayName, bio, quotation, captureButtonName, customDisciplines, timezone, aiAnalysisOptIn, milestonePenaltyOptIn])

  const handleAvatarChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    if (e.target.files && e.target.files[0]) {
      const file = e.target.files[0]
      if (!ALLOWED_AVATAR_TYPES.includes(file.type)) {
        setError('Avatar must be a PNG, JPEG, or WebP image.')
        return
      }
      if (file.size > MAX_AVATAR_BYTES) {
        setError('Avatar image must be 2MB or smaller.')
        return
      }
      setError(null)
      setAvatarFile(file)
      setAvatarPreview(URL.createObjectURL(file))
    }
  }

  const handleSave = async () => {
    setSaving(true)
    setError(null)
    try {
      const formattedDisciplines = disciplines
        .split('\n')
        .map(d => d.trim())
        .filter(d => d.length > 0)
        .join(',')

      const res = await authApi.updateProfile({
        displayName: editName.trim() || undefined,
        bio: editBio.trim() || undefined,
        quotation: editQuotation.trim() || undefined,
        captureButtonName: btnName,
        customDisciplines: formattedDisciplines,
        timezone: editTimezone.trim() || 'UTC',
        aiAnalysisOptIn: editAiOptIn,
        milestonePenaltyOptIn: editMilestonePenaltyOptIn,
      })

      updateProfile({
        displayName: res.displayName || null,
        bio: res.bio || null,
        quotation: res.quotation || null,
        captureButtonName: res.captureButtonName || null,
        customDisciplines: res.customDisciplines || null,
        timezone: res.timezone || 'UTC',
        aiAnalysisOptIn: Boolean(res.aiAnalysisOptIn),
        milestonePenaltyOptIn: Boolean(res.milestonePenaltyOptIn),
      })

      if (avatarFile) {
        await authApi.updateAvatar(avatarFile)
        window.dispatchEvent(new Event('avatarUpdated'))
      }

      queryClient.invalidateQueries({ queryKey: ['checkins'] })
      onClose()
    } catch (err: unknown) {
      const msg = (err as { response?: { data?: { message?: string } } })
        ?.response?.data?.message ?? 'Failed to save profile settings.'
      setError(msg)
    } finally {
      setSaving(false)
    }
  }

  const handleExportData = async () => {
    setExporting(true)
    setError(null)
    try {
      const payload = await authApi.exportMyData()
      const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' })
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = `lifeindex-export-${new Date().toISOString().slice(0, 10)}.json`
      link.click()
      URL.revokeObjectURL(url)
    } catch {
      setError('Failed to export account data.')
    } finally {
      setExporting(false)
    }
  }

  const handleDeleteAccount = async () => {
    if (!confirmDeleteAccount) {
      setConfirmDeleteAccount(true)
      setTimeout(() => setConfirmDeleteAccount(false), 4000)
      return
    }
    setDeletingAccount(true)
    setError(null)
    try {
      await authApi.deleteMyAccount()
      clearAuth()
      queryClient.clear()
      onClose()
      navigate('/login')
    } catch {
      setError('Failed to delete account.')
      setDeletingAccount(false)
    }
  }

  return (
    <AnimatePresence>
      {isOpen && (
        <>
          <motion.div
            className="fixed inset-0 bg-black/60 backdrop-blur-sm z-50"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            onClick={onClose}
          />
          <motion.div
            className="fixed top-1/2 left-1/2 -translate-x-1/2 -translate-y-1/2 w-full max-w-md bg-bg-surface border border-bg-border rounded-2xl shadow-2xl z-50 overflow-hidden"
            initial={{ opacity: 0, scale: 0.95, y: '-45%' }}
            animate={{ opacity: 1, scale: 1, y: '-50%' }}
            exit={{ opacity: 0, scale: 0.95, y: '-45%' }}
            transition={{ duration: 0.2 }}
          >
            <div className="flex items-center justify-between px-6 py-4 border-b border-bg-border">
              <h2 className="text-lg font-bold text-text-primary">Customization</h2>
              <button
                onClick={onClose}
                className="p-1 rounded-md text-text-muted hover:text-text-primary hover:bg-bg-hover transition-colors"
              >
                <X size={20} />
              </button>
            </div>

            <div className="p-6 space-y-6 max-h-[70vh] overflow-y-auto custom-scrollbar">

              {/* Profile Picture Section */}
              <div className="flex flex-col items-center gap-4 border-b border-bg-border pb-6">
                <div className="relative w-24 h-24 rounded-full overflow-hidden border-2 border-bg-border bg-bg-base flex items-center justify-center">
                  {avatarPreview ? (
                    <img src={avatarPreview} alt="Avatar Preview" className="w-full h-full object-cover" />
                  ) : username ? (
                    <img
                      src={`${apiClient.defaults.baseURL}/users/${username}/avatar?t=${Date.now()}`}
                      alt="Current Avatar"
                      className="w-full h-full object-cover"
                      onError={(e) => { e.currentTarget.style.display = 'none' }}
                    />
                  ) : null}
                  {!avatarPreview && (
                    <span className="absolute text-2xl font-bold text-text-muted -z-10">
                      {username?.charAt(0).toUpperCase()}
                    </span>
                  )}
                </div>
                <label className="cursor-pointer bg-bg-surface hover:bg-bg-hover border border-bg-border text-text-primary px-4 py-2 rounded-lg text-sm font-semibold transition-colors">
                  Upload Picture
                  <input
                    type="file"
                    accept="image/png, image/jpeg, image/webp"
                    className="hidden"
                    onChange={handleAvatarChange}
                  />
                </label>
              </div>

              <div>
                <label className="block text-sm font-semibold text-text-secondary mb-2">
                  Display Name
                </label>
                <input
                  type="text"
                  value={editName}
                  onChange={(e) => setEditName(e.target.value)}
                  maxLength={50}
                  className="w-full bg-bg-base border border-bg-border rounded-lg px-4 py-2 text-text-primary focus:outline-none focus:border-accent-bull transition-colors"
                  placeholder="e.g., Jordan Lee"
                />
              </div>

              <div>
                <label className="block text-sm font-semibold text-text-secondary mb-2">
                  Tagline (Bio)
                </label>
                <input
                  type="text"
                  value={editBio}
                  onChange={(e) => setEditBio(e.target.value)}
                  maxLength={50}
                  className="w-full bg-bg-base border border-bg-border rounded-lg px-4 py-2 text-text-primary focus:outline-none focus:border-accent-bull transition-colors"
                  placeholder="e.g., Systems Engineer"
                />
              </div>

              <div>
                <label className="block text-sm font-semibold text-text-secondary mb-2">
                  Quotation
                </label>
                <input
                  type="text"
                  value={editQuotation}
                  onChange={(e) => setEditQuotation(e.target.value)}
                  maxLength={100}
                  className="w-full bg-bg-base border border-bg-border rounded-lg px-4 py-2 text-text-primary focus:outline-none focus:border-accent-bull transition-colors italic"
                  placeholder="e.g., Steady progress compounds."
                />
                <p className="text-xs text-text-muted mt-2">
                  A short optional quote to display under your tagline.
                </p>
              </div>

              <div>
                <div className="flex items-center justify-between mb-2">
                  <label className="block text-sm font-semibold text-text-secondary">
                    Timezone (IANA)
                  </label>
                  <button
                    type="button"
                    onClick={() => {
                      const browserTz = Intl.DateTimeFormat().resolvedOptions().timeZone
                      if (browserTz) setEditTimezone(browserTz)
                    }}
                    className="text-[11px] font-mono text-text-muted hover:text-text-primary underline underline-offset-2"
                  >
                    Use browser timezone
                  </button>
                </div>
                <input
                  type="text"
                  list="iana-timezone-options"
                  value={editTimezone}
                  onChange={(e) => setEditTimezone(e.target.value)}
                  maxLength={64}
                  className="w-full bg-bg-base border border-bg-border rounded-lg px-4 py-2 text-text-primary font-mono text-sm focus:outline-none focus:border-accent-bull transition-colors"
                  placeholder="UTC or America/New_York"
                />
                <datalist id="iana-timezone-options">
                  {COMMON_TIMEZONES.map((tz) => (
                    <option key={tz} value={tz} />
                  ))}
                </datalist>
                <p className="text-xs text-text-muted mt-2">
                  Determines your server-derived local date for daily check-ins.
                </p>
              </div>

              <div>
                <label className="block text-sm font-semibold text-text-secondary mb-2">
                  Action Button Text
                </label>
                <input
                  type="text"
                  value={btnName}
                  onChange={(e) => setBtnName(e.target.value)}
                  maxLength={30}
                  className="w-full bg-bg-base border border-bg-border rounded-lg px-4 py-2 text-text-primary focus:outline-none focus:border-accent-bull transition-colors"
                  placeholder="e.g., Daily Check-In"
                />
                <div className="flex justify-between items-center mt-2">
                  <p className="text-xs text-text-muted">
                    Customize the main action button on your dashboard.
                  </p>
                  <span className={`text-xs font-mono ${btnName.length >= 28 ? 'text-accent-bear' : 'text-text-muted'}`}>
                    {btnName.length}/30
                  </span>
                </div>
              </div>

              <div>
                <label className="block text-sm font-semibold text-text-secondary mb-2">
                  Goal Templates (Disciplines)
                </label>
                <textarea
                  value={disciplines}
                  onChange={(e) => setDisciplines(e.target.value)}
                  className="w-full h-32 bg-bg-base border border-bg-border rounded-lg px-4 py-2 text-text-primary font-mono text-sm focus:outline-none focus:border-accent-bull transition-colors resize-none"
                  placeholder="Meditation\nWorkout\nReading"
                />
                <p className="text-xs text-text-muted mt-2">
                  Optional quick-add templates for your morning goal plan (one per line).
                </p>
              </div>

              <div className="border-t border-bg-border pt-4 space-y-2">
                <div className="flex items-center justify-between">
                  <span className="text-sm font-semibold text-text-secondary">
                    AI Analysis &amp; Privacy
                  </span>
                  <span className="text-[10px] font-mono px-2 py-0.5 rounded border border-bg-border text-text-muted">
                    {demoAccount ? 'Synthetic Sandbox (Offline)' : (features?.aiProviderLabel || 'Synthetic Demo')}
                  </span>
                </div>
                <p className="text-xs text-text-muted leading-relaxed">
                  {demoAccount
                    ? 'Synthetic sandbox sessions always run offline with deterministic evaluation and never invoke external AI providers.'
                    : (features?.aiPrivacyNotice ||
                        'External AI analysis transmits only bounded daily reflection data when opted in; synthetic demo mode runs offline without external API calls.')}
                </p>
                {!demoAccount && (
                  <BooleanToggle
                    id="ai-opt-in-toggle"
                    label="Opt in to external AI journal analysis"
                    value={editAiOptIn}
                    onChange={setEditAiOptIn}
                  />
                )}
              </div>

              <div className="border-t border-bg-border pt-4 space-y-2">
                <div className="flex items-center justify-between">
                  <span className="text-sm font-semibold text-text-secondary">
                    Milestone Deadline Policy
                  </span>
                  <span className="text-[10px] font-mono px-2 py-0.5 rounded border border-bg-border text-text-muted">
                    +2% / -1%
                  </span>
                </div>
                <p className="text-xs text-text-muted leading-relaxed">
                  Milestones completed on time earn a one-time +2% adjustment after target date ends. Excused or cancelled milestones never penalize your index.
                </p>
                <BooleanToggle
                  id="milestone-penalty-opt-in-toggle"
                  label="Apply -1% adjustment if an unexcused milestone misses its deadline"
                  value={editMilestonePenaltyOptIn}
                  onChange={setEditMilestonePenaltyOptIn}
                />
              </div>

              <div className="border-t border-bg-border pt-4 space-y-2.5">
                <div className="flex items-center justify-between">
                  <span className="text-sm font-semibold text-text-secondary">
                    Data Export &amp; Account Deletion
                  </span>
                </div>
                <p className="text-xs text-text-muted leading-relaxed">
                  Your journals, goals, and index history are scoped strictly to your account. Export everything as JSON or permanently delete your account and all data.
                </p>
                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    disabled={exporting || saving || deletingAccount}
                    onClick={handleExportData}
                    className="flex-1 flex items-center justify-center gap-1.5 px-3 py-2 rounded-lg border border-bg-border text-xs font-mono font-semibold text-text-secondary hover:text-text-primary hover:bg-bg-hover transition-colors disabled:opacity-50"
                  >
                    <Download size={13} />
                    {exporting ? 'Exporting...' : 'Export JSON'}
                  </button>
                  <button
                    type="button"
                    disabled={deletingAccount || saving}
                    onClick={handleDeleteAccount}
                    className={`flex-1 flex items-center justify-center gap-1.5 px-3 py-2 rounded-lg border text-xs font-mono font-semibold transition-colors disabled:opacity-50 ${
                      confirmDeleteAccount
                        ? 'border-accent-bear bg-accent-bear/15 text-accent-bear'
                        : 'border-accent-bear/30 text-accent-bear/80 hover:bg-accent-bear/10'
                    }`}
                  >
                    <Trash2 size={13} />
                    {deletingAccount
                      ? 'Deleting...'
                      : confirmDeleteAccount
                      ? 'Confirm Erase?'
                      : 'Delete Account'}
                  </button>
                </div>
              </div>

              {error && (
                <p className="text-xs font-mono text-red-500 bg-red-500/10 border border-red-500/20 rounded-lg px-3 py-2">
                  {error}
                </p>
              )}
            </div>

            <div className="p-6 pt-0 flex justify-end gap-3">
              <button
                onClick={onClose}
                className="px-4 py-2 rounded-lg text-sm font-semibold text-text-secondary hover:text-text-primary hover:bg-bg-hover transition-colors"
              >
                Cancel
              </button>
              <button
                onClick={handleSave}
                disabled={saving}
                className="px-4 py-2 rounded-lg text-sm font-bold bg-accent-bull text-bg-base hover:opacity-90 transition-opacity disabled:opacity-50"
              >
                {saving ? 'Saving...' : 'Save Changes'}
              </button>
            </div>
          </motion.div>
        </>
      )}
    </AnimatePresence>
  )
}
