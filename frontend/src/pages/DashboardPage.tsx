import { useState, useMemo, useEffect } from 'react'
import { Link } from 'react-router-dom'
import { motion } from 'framer-motion'
import { Plus, Settings, Clock, Lock, CheckCircle2 } from 'lucide-react'
import apiClient from '../api/apiClient'
import { authApi } from '../api/auth'
import Navbar from '../components/Navbar'
import PriceHeader, { StatBadge } from '../components/PriceHeader'
import StockChart from '../components/StockChart'
import ActiveMilestonesCard from '../components/ActiveMilestonesCard'
import LogEntryPanel from '../components/LogEntryPanel'
import LedgerCard from '../components/LedgerCard'
import CheckInCard from '../components/CheckInCard'
import GrowthEventCard from '../components/GrowthEventCard'
import SettingsModal from '../components/SettingsModal'
import {
  useStockSummary,
  useChartData,
  useGrowthEvents,
  useLedger,
  useTodayCheckIn,
  useCheckIns,
} from '../hooks/useData'
import { useAuthStore } from '../store/authStore'
import type { DailyCheckIn, GrowthEvent } from '../types'

const pageVariants = {
  initial: { opacity: 0, y: 8 },
  animate: { opacity: 1, y: 0, transition: { duration: 0.4, ease: [0.16, 1, 0.3, 1] } },
  exit: { opacity: 0, y: -8, transition: { duration: 0.2 } },
}

export default function DashboardPage() {
  const [panelOpen, setPanelOpen] = useState(false)
  const [settingsOpen, setSettingsOpen] = useState(false)
  const [selectedCheckIn, setSelectedCheckIn] = useState<DailyCheckIn | null>(null)
  const [chartRange, setChartRange] = useState<'1W' | '1M' | 'ALL'>('ALL')
  const [avatarKey, setAvatarKey] = useState(0)

  const { data: summary, isLoading: summaryLoading } = useStockSummary()
  const { data: chartPoints, isLoading: chartLoading } = useChartData(chartRange)
  const { data: ledgerEntries, isLoading: ledgerLoading } = useLedger()
  const { data: growthEvents } = useGrowthEvents()
  const { data: todayCheckIn, isLoading: todayLoading } = useTodayCheckIn()
  const { data: checkInHistory, isLoading: checkInsLoading } = useCheckIns()

  const displayName = useAuthStore((s) => s.displayName)
  const username = useAuthStore((s) => s.username)
  const bio = useAuthStore((s) => s.bio)
  const quotation = useAuthStore((s) => s.quotation)
  const captureButtonName = useAuthStore((s) => s.captureButtonName)
  const updateProfile = useAuthStore((s) => s.updateProfile)
  const nameToDisplay = displayName || username || 'User'

  useEffect(() => {
    const handleAvatarUpdate = () => setAvatarKey(Date.now())
    window.addEventListener('avatarUpdated', handleAvatarUpdate)
    return () => window.removeEventListener('avatarUpdated', handleAvatarUpdate)
  }, [])

  useEffect(() => {
    let cancelled = false
    authApi.getMe()
      .then((profile) => {
        if (cancelled) return
        updateProfile({
          displayName: profile.displayName || null,
          bio: profile.bio || null,
          quotation: profile.quotation || null,
          captureButtonName: profile.captureButtonName || null,
          customDisciplines: profile.customDisciplines || null,
          timezone: profile.timezone || 'UTC',
          aiAnalysisOptIn: Boolean(profile.aiAnalysisOptIn),
          milestonePenaltyOptIn: Boolean(profile.milestonePenaltyOptIn),
          demoAccount: Boolean(profile.demoAccount),
        })
      })
      .catch(() => {
        // Ignore transient background refresh failure
      })
    return () => { cancelled = true }
  }, [updateProfile])

  const openTodayWorkflow = () => {
    setSelectedCheckIn(null)
    setPanelOpen(true)
  }

  const openCheckInSnapshot = (checkIn: DailyCheckIn) => {
    setSelectedCheckIn(checkIn)
    setPanelOpen(true)
  }

  const handleClosePanel = () => {
    setPanelOpen(false)
    setSelectedCheckIn(null)
  }

  const { dailyEventByCheckInId, milestoneEventsByDate, recentFeedItems } = useMemo(() => {
    const byCheckIn = new Map<string, GrowthEvent>()
    const milestonesByDate = new Map<string, GrowthEvent[]>()
    const milestoneEvents: GrowthEvent[] = []

    for (const ev of growthEvents ?? []) {
      if (ev.eventType === 'DAILY_EVALUATION') {
        byCheckIn.set(ev.sourceId, ev)
      } else {
        milestoneEvents.push(ev)
        const existing = milestonesByDate.get(ev.effectiveDate) ?? []
        existing.push(ev)
        milestonesByDate.set(ev.effectiveDate, existing)
      }
    }

    type FeedItem =
      | { kind: 'checkin'; date: string; sortSeq: number; checkIn: DailyCheckIn }
      | { kind: 'milestone'; date: string; sortSeq: number; event: GrowthEvent }

    const items: FeedItem[] = [
      ...(checkInHistory ?? []).map((checkIn) => ({
        kind: 'checkin' as const,
        date: checkIn.localDate,
        sortSeq: byCheckIn.get(checkIn.id ?? '')?.sequenceNumber ?? Number.MAX_SAFE_INTEGER,
        checkIn,
      })),
      ...milestoneEvents.map((event) => ({
        kind: 'milestone' as const,
        date: event.effectiveDate,
        sortSeq: event.sequenceNumber,
        event,
      })),
    ]

    items.sort((a, b) => {
      const dateCmp = b.date.localeCompare(a.date)
      return dateCmp !== 0 ? dateCmp : b.sortSeq - a.sortSeq
    })

    return {
      dailyEventByCheckInId: byCheckIn,
      milestoneEventsByDate: milestonesByDate,
      recentFeedItems: items.slice(0, 6),
    }
  }, [checkInHistory, growthEvents])
  const recentLedger = useMemo(() => (ledgerEntries ? [...ledgerEntries].reverse().slice(0, 3) : []), [ledgerEntries])

  const quickActionMeta = (() => {
    if (todayLoading || !todayCheckIn) {
      return {
        badge: 'Loading today...',
        buttonLabel: captureButtonName || 'Daily Check-In',
        hint: 'Checking your local date and daily plan status.',
      }
    }
    if (todayCheckIn.status === 'PLAN_DRAFT') {
      const count = todayCheckIn.goals.length
      return {
        badge: `${todayCheckIn.localDate} · ${todayCheckIn.timezone}`,
        buttonLabel: captureButtonName || (count > 0 ? 'Edit Morning Plan' : 'Set Morning Plan'),
        hint: count > 0
          ? `${count} draft goal${count !== 1 ? 's' : ''} ready to commit.`
          : 'Commit your morning goals (or an empty plan) to start the day.',
      }
    }
    if (todayCheckIn.status === 'PLAN_COMMITTED') {
      const done = todayCheckIn.goals.filter((g) => g.completed).length
      const total = todayCheckIn.goals.length
      return {
        badge: `Plan Committed · ${todayCheckIn.localDate}`,
        buttonLabel: 'Evening Reflection',
        hint: total > 0
          ? `${done}/${total} goals checked · Complete your evening journal.`
          : 'Empty plan committed · Write your evening reflection when ready.',
      }
    }
    if (todayCheckIn.status === 'EVALUATED') {
      return {
        badge: `Evaluated · ${todayCheckIn.localDate}`,
        buttonLabel: "View Today's Snapshot",
        hint: 'Daily evaluation applied to your authoritative growth ledger.',
      }
    }
    if (todayCheckIn.status === 'ABANDONED') {
      return {
        badge: `Abandoned · ${todayCheckIn.localDate}`,
        buttonLabel: "View Today's Snapshot",
        hint: 'Abandoned without modifying the index.',
      }
    }
    const jobStatus = todayCheckIn.evaluationJob?.status
    if (jobStatus === 'FAILED') {
      return {
        badge: `Evaluation Failed · ${todayCheckIn.localDate}`,
        buttonLabel: 'Review & Retry',
        hint: todayCheckIn.evaluationJob?.errorMessage || 'Evaluation could not finish. Open to retry without losing your entry.',
      }
    }
    if (jobStatus === 'PROCESSING') {
      return {
        badge: `Evaluating · ${todayCheckIn.localDate}`,
        buttonLabel: 'Evaluating Reflection...',
        hint: 'Evaluation in progress. Your index updates only after ledger commit.',
      }
    }
    return {
      badge: `Queued · ${todayCheckIn.localDate}`,
      buttonLabel: "View Today's Snapshot",
      hint: 'Queued for evaluation. Your index remains unchanged until ledger commit.',
    }
  })()

  return (
    <motion.div
      className="min-h-screen bg-bg-base text-text-primary"
      variants={pageVariants}
      initial="initial"
      animate="animate"
      exit="exit"
    >
      <Navbar />

      <main className="pt-16 pb-20 relative z-10">
        <div className="max-w-[1400px] mx-auto px-6 pt-10">
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-6">

            {/* ── CARD 1: Greeting & Bio (Col 2, Row 1) ── */}
            <div className="lg:col-span-2 glass-card p-8 flex items-center gap-6 border border-bg-border shadow-glass group/bio relative overflow-hidden">
              <button
                onClick={() => setSettingsOpen(true)}
                className="absolute top-6 right-6 p-2 rounded-lg text-text-muted hover:text-text-primary hover:bg-bg-hover transition-colors z-20"
                title="Profile Settings"
              >
                <Settings size={20} />
              </button>

              <div className="relative flex-shrink-0 w-20 h-20 rounded-full overflow-hidden border-2 border-bg-border bg-bg-surface flex items-center justify-center shadow-inner">
                <img
                  src={`${apiClient.defaults.baseURL}/users/${username}/avatar?t=${avatarKey}`}
                  alt="Avatar"
                  className="w-full h-full object-cover"
                  onError={(e) => {
                    e.currentTarget.style.display = 'none'
                    const fallback = e.currentTarget.parentElement?.querySelector('.avatar-fallback') as HTMLElement
                    if (fallback) fallback.style.display = 'block'
                  }}
                />
                <span className="avatar-fallback absolute text-3xl font-bold text-text-muted -z-10" style={{ display: 'none' }}>
                  {nameToDisplay?.charAt(0).toUpperCase()}
                </span>
              </div>
              <div className="flex flex-col justify-center">
                <div className="group flex items-center gap-3">
                  <h1 className="text-4xl font-black tracking-tight text-text-primary flex items-center flex-wrap">
                    Welcome back,&nbsp;
                    <span className="text-text-secondary">
                      {nameToDisplay}.
                    </span>
                  </h1>
                </div>

                <div className="flex flex-col mt-2">
                  <span className="text-accent-bull text-base font-mono">
                    {bio || 'Add a subtitle (e.g. Systems Engineer)'}
                  </span>
                  {quotation && (
                    <span className="text-text-muted text-sm italic mt-1">
                      &quot;{quotation}&quot;
                    </span>
                  )}
                </div>
              </div>
            </div>

            {/* ── CARD 2: Progress Index (Col 1, Row 1) ── */}
            <div className="lg:col-span-1 glass-card p-8 border border-bg-border shadow-glass flex flex-col justify-center relative">
              <PriceHeader summary={summary} isLoading={summaryLoading} />
            </div>

            {/* ── CARD 3: Action Center (Col 1, Row 1) ── */}
            <div className="lg:col-span-1 glass-card p-8 border border-bg-border shadow-glass flex flex-col justify-center relative">
              <div className="flex items-center justify-between mb-3">
                <h3 className="text-xs font-bold text-text-muted uppercase tracking-widest">Quick Action</h3>
                {todayCheckIn?.status === 'PENDING_EVALUATION' && <Clock size={13} className="text-accent-bull" />}
                {todayCheckIn?.status === 'PLAN_COMMITTED' && <Lock size={13} className="text-accent-bull" />}
                {todayCheckIn?.status === 'PLAN_DRAFT' && <CheckCircle2 size={13} className="text-text-muted" />}
              </div>
              <p className="text-[11px] font-mono text-text-secondary mb-3 truncate">
                {quickActionMeta.badge}
              </p>
              <motion.button
                id="new-entry-btn"
                onClick={openTodayWorkflow}
                className="w-full flex items-center justify-center gap-2 px-4 py-4 rounded-xl bg-accent-bull text-bg-base font-bold tracking-wide transition-shadow"
                whileHover={{ scale: 1.02, boxShadow: '0 0 30px rgba(255,255,255,0.15)' }}
                whileTap={{ scale: 0.98 }}
              >
                <Plus size={20} />
                {quickActionMeta.buttonLabel}
              </motion.button>
              <p className="text-xs text-text-muted mt-3 leading-relaxed opacity-85">
                {quickActionMeta.hint}
              </p>
            </div>

            {/* ── CARD 4: Chart & Heatmap (Col 3, Row 2) ── */}
            <div className="lg:col-span-3 lg:row-span-2 glass-card p-8 border border-bg-border shadow-glass flex flex-col relative overflow-hidden h-[450px]">
              <div className="absolute inset-0 bg-gradient-to-br from-white/[0.01] to-transparent pointer-events-none" />

              <div className="flex items-center justify-between mb-6 relative z-10 flex-wrap gap-4">
                <h2 className="text-text-primary font-bold text-sm tracking-wide uppercase">Growth Chart</h2>
                <span className="text-[10px] font-mono uppercase tracking-wider text-text-muted">
                  Authoritative Ledger
                </span>
              </div>

              <div className="flex-1 relative z-10 overflow-hidden">
                <StockChart
                  chartPoints={chartPoints}
                  isLoading={chartLoading}
                  range={chartRange}
                  onRangeChange={setChartRange}
                />
              </div>
            </div>

            {/* ── CARD 5: Logbook (Col 1, Row 2) ── */}
            <div className="lg:col-span-1 lg:row-span-2 glass-card p-6 border border-bg-border shadow-glass flex flex-col relative overflow-hidden h-[450px]">
              <div className="flex items-center justify-between mb-4 relative z-10 px-2">
                <h2 className="text-text-primary font-bold text-sm tracking-wide uppercase">Logbook</h2>
                <Link to="/ledger" className="text-text-muted text-xs font-mono hover:text-text-primary transition-colors underline underline-offset-2">View all</Link>
              </div>
              <div className="flex-1 overflow-y-auto space-y-3 relative z-10 pr-2 custom-scrollbar">
                {ledgerLoading || checkInsLoading ? (
                  <div className="space-y-3">
                    {[...Array(3)].map((_, i) => <div key={i} className="glass-card h-16 animate-pulse" />)}
                  </div>
                ) : recentFeedItems.length === 0 && recentLedger.length === 0 ? (
                  <EmptyState onAdd={openTodayWorkflow} />
                ) : (
                  <>
                    {recentFeedItems.map((item) =>
                      item.kind === 'checkin' ? (
                        <CheckInCard
                          key={`ci-${item.checkIn.id ?? item.checkIn.localDate}`}
                          checkIn={item.checkIn}
                          growthEvent={item.checkIn.id ? dailyEventByCheckInId.get(item.checkIn.id) : undefined}
                          milestoneEventsOnDate={milestoneEventsByDate.get(item.checkIn.localDate) ?? []}
                          onOpen={openCheckInSnapshot}
                        />
                      ) : (
                        <GrowthEventCard key={`ms-${item.event.id}`} event={item.event} />
                      )
                    )}
                    {recentLedger.map((entry) => (
                      <LedgerCard key={entry.id} entry={entry} />
                    ))}
                  </>
                )}
              </div>
            </div>

            {/* ── ROW 3: Stats & Milestones ── */}
            <div className="lg:col-span-2 grid grid-cols-2 gap-6">
              <div className="glass-card p-6 border border-bg-border shadow-glass flex justify-center text-center">
                <StatBadge label="7-DAY AVG" value={summary?.sevenDaySma != null ? `${summary.sevenDaySma.toFixed(2)}` : '—'} delay={0.1} />
              </div>
              <div className="glass-card p-6 border border-bg-border shadow-glass flex justify-center text-center">
                <StatBadge label="PEAK SCORE" value={summary?.allTimeHigh != null ? `${summary.allTimeHigh.toFixed(2)}` : '—'} valueColor="bull" delay={0.15} />
              </div>
              <div className="glass-card p-6 border border-bg-border shadow-glass flex justify-center text-center">
                <StatBadge label="LOWEST SCORE" value={summary?.allTimeLow != null ? `${summary.allTimeLow.toFixed(2)}` : '—'} valueColor="bear" delay={0.2} />
              </div>
              <div className="glass-card p-6 border border-bg-border shadow-glass flex justify-center text-center">
                <StatBadge label="DAYS OF PROGRESS" value={summary?.totalEntries.toString() || '0'} delay={0.25} />
              </div>
            </div>

            <div className="lg:col-span-2">
              <ActiveMilestonesCard />
            </div>

          </div>
        </div>
      </main>

      {/* Morning/Evening Workflow Slide Panel */}
      <LogEntryPanel
        isOpen={panelOpen}
        onClose={handleClosePanel}
        selectedCheckIn={selectedCheckIn}
      />

      <SettingsModal
        isOpen={settingsOpen}
        onClose={() => setSettingsOpen(false)}
      />
    </motion.div>
  )
}

function EmptyState({ onAdd }: { onAdd: () => void }) {
  return (
    <motion.div
      className="glass-card flex flex-col items-center justify-center py-16 text-center px-4"
      initial={{ opacity: 0 }}
      animate={{ opacity: 1 }}
    >
      <div className="w-12 h-12 rounded-full bg-accent-bull/10 border border-accent-bull/20 flex items-center justify-center mb-4">
        <Plus size={20} className="text-accent-bull" />
      </div>
      <p className="text-text-primary font-semibold mb-1">No check-ins yet</p>
      <p className="text-text-muted text-sm mb-5">Start with today&apos;s morning commitment plan.</p>
      <motion.button
        onClick={onAdd}
        className="px-5 py-2.5 rounded-lg bg-accent-bull text-bg-base font-bold text-sm"
        whileHover={{ scale: 1.03 }}
        whileTap={{ scale: 0.97 }}
        transition={{ type: 'spring', stiffness: 400, damping: 25 }}
      >
        Start Morning Plan
      </motion.button>
    </motion.div>
  )
}
