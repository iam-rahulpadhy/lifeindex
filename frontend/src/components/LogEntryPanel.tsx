import { useState, useEffect, useMemo } from 'react'
import { motion, AnimatePresence } from 'framer-motion'
import {
  X, Plus, Calendar, FileText, Target, Tag, Lock, CheckCircle2,
  Clock, ShieldAlert, Trash2, Save, Send, Sparkles, RefreshCw, AlertTriangle
} from 'lucide-react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { checkInsApi } from '../api/checkins'
import { useCheckIns, useLedger, useTodayCheckIn, useAuthFeatures, useEvaluationJob } from '../hooks/useData'
import type { DailyCheckIn, DailyGoalDraftItem } from '../types'
import BooleanToggle from './BooleanToggle'
import { useAuthStore } from '../store/authStore'

interface LogEntryPanelProps {
  isOpen: boolean
  onClose: () => void
  selectedCheckIn?: DailyCheckIn | null
}

const MAX_GOALS = 10
const MAX_JOURNAL_LENGTH = 5000

export default function LogEntryPanel({ isOpen, onClose, selectedCheckIn }: LogEntryPanelProps) {
  const queryClient = useQueryClient()
  const { customDisciplines, aiAnalysisOptIn } = useAuthStore()

  const { data: todayCheckIn, isLoading: todayLoading } = useTodayCheckIn()
  const { data: checkInHistory } = useCheckIns()
  const { data: ledgerEntries } = useLedger()
  const { data: features } = useAuthFeatures()

  // Active check-in being viewed/edited: resolve from live query caches so polling updates reflect immediately
  const activeCheckIn =
    (selectedCheckIn
      ? checkInHistory?.find((c) => c.id === selectedCheckIn.id) ?? selectedCheckIn
      : todayCheckIn) ?? null
  const isHistoricalReadOnly = Boolean(
    activeCheckIn && todayCheckIn && activeCheckIn.localDate !== todayCheckIn.localDate
  )
  const trackedJobId =
    isOpen && activeCheckIn?.status === 'PENDING_EVALUATION'
      ? activeCheckIn.evaluationJob?.id
      : null
  const { data: polledJob } = useEvaluationJob(trackedJobId)
  const liveJob = polledJob ?? activeCheckIn?.evaluationJob ?? null

  const [draftGoals, setDraftGoals] = useState<DailyGoalDraftItem[]>([])
  const [newGoalText, setNewGoalText] = useState('')
  const [completedGoalIds, setCompletedGoalIds] = useState<string[]>([])
  const [journalText, setJournalText] = useState('')
  const [restOrContext, setRestOrContext] = useState(false)
  const [contextNote, setContextNote] = useState('')
  const [tags, setTags] = useState('')
  const [newTag, setNewTag] = useState('')
  const [confirmAbandon, setConfirmAbandon] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  useEffect(() => {
    if (!isOpen || !activeCheckIn) return
    setDraftGoals(
      activeCheckIn.goals.map((g) => ({ id: g.id, description: g.description }))
    )
    setCompletedGoalIds(
      activeCheckIn.goals.filter((g) => g.completed).map((g) => g.id)
    )
    setJournalText(activeCheckIn.journalText || '')
    setRestOrContext(Boolean(activeCheckIn.restOrContext))
    setContextNote(activeCheckIn.contextNote || '')
    setTags(activeCheckIn.tags || '')
    setNewGoalText('')
    setNewTag('')
    setConfirmAbandon(false)
    setError(null)
    setNotice(null)
  }, [isOpen, activeCheckIn])

  const templateDisciplines = useMemo(
    () =>
      customDisciplines
        ? customDisciplines.split(',').map((d) => d.trim()).filter(Boolean)
        : [],
    [customDisciplines]
  )

  const availableTags = useMemo(() => {
    const all = new Set<string>()
    ;(checkInHistory ?? []).forEach((c) => {
      if (c.tags) c.tags.split(',').map((t) => t.trim()).filter(Boolean).forEach((t) => all.add(t))
    })
    ;(ledgerEntries ?? []).forEach((e) => {
      if (e.tags) e.tags.split(',').map((t) => t.trim()).filter(Boolean).forEach((t) => all.add(t))
    })
    return Array.from(all)
  }, [checkInHistory, ledgerEntries])

  const invalidateCheckIns = () => {
    queryClient.invalidateQueries({ queryKey: ['checkins'] })
  }

  const extractErr = (err: unknown, fallback: string) =>
    (err as { response?: { data?: { message?: string } } })?.response?.data?.message ?? fallback

  const saveDraftPlanMutation = useMutation({
    mutationFn: checkInsApi.savePlanDraft,
    onSuccess: () => {
      invalidateCheckIns()
      setNotice('Morning draft saved.')
      setError(null)
    },
    onError: (err) => setError(extractErr(err, 'Failed to save morning plan draft.')),
  })

  const commitPlanMutation = useMutation({
    mutationFn: checkInsApi.commitPlan,
    onSuccess: () => {
      invalidateCheckIns()
      setNotice('Morning plan committed and frozen for today.')
      setError(null)
    },
    onError: (err) => setError(extractErr(err, 'Failed to commit morning plan.')),
  })

  const saveEveningDraftMutation = useMutation({
    mutationFn: checkInsApi.saveEveningDraft,
    onSuccess: () => {
      invalidateCheckIns()
      setNotice('Evening journal draft saved.')
      setError(null)
    },
    onError: (err) => setError(extractErr(err, 'Failed to save evening draft.')),
  })

  const submitReflectionMutation = useMutation({
    mutationFn: checkInsApi.submitReflection,
    onSuccess: () => {
      invalidateCheckIns()
      setNotice(null)
      setError(null)
    },
    onError: (err) => setError(extractErr(err, 'Failed to submit evening reflection.')),
  })

  const abandonMutation = useMutation({
    mutationFn: checkInsApi.abandon,
    onSuccess: () => {
      invalidateCheckIns()
      setConfirmAbandon(false)
      setNotice('Pending check-in abandoned without altering your index.')
      setError(null)
    },
    onError: (err) => setError(extractErr(err, 'Failed to abandon pending check-in.')),
  })

  const retryMutation = useMutation({
    mutationFn: checkInsApi.retryEvaluationJob,
    onSuccess: () => {
      invalidateCheckIns()
      queryClient.invalidateQueries({ queryKey: ['evaluation-job'] })
      setNotice('Evaluation re-queued. Index updates once finished.')
      setError(null)
    },
    onError: (err) => setError(extractErr(err, 'Failed to retry evaluation.')),
  })

  const isPending =
    saveDraftPlanMutation.isPending ||
    commitPlanMutation.isPending ||
    saveEveningDraftMutation.isPending ||
    submitReflectionMutation.isPending ||
    abandonMutation.isPending ||
    retryMutation.isPending

  const status = activeCheckIn?.status ?? 'PLAN_DRAFT'
  const isLocked =
    isHistoricalReadOnly ||
    status === 'PENDING_EVALUATION' ||
    status === 'EVALUATED' ||
    status === 'ABANDONED'

  const addDraftGoal = (descriptionRaw: string) => {
    const desc = descriptionRaw.trim()
    if (!desc) return
    if (desc.length > 200) {
      setError('Goal description cannot exceed 200 characters.')
      return
    }
    if (draftGoals.length >= MAX_GOALS) {
      setError(`You can plan at most ${MAX_GOALS} goals per day.`)
      return
    }
    setError(null)
    setNotice(null)
    setDraftGoals((prev) => [...prev, { id: null, description: desc }])
    setNewGoalText('')
  }

  const updateDraftGoal = (index: number, description: string) => {
    setNotice(null)
    setDraftGoals((prev) => prev.map((g, i) => (i === index ? { ...g, description } : g)))
  }

  const removeDraftGoal = (index: number) => {
    setNotice(null)
    setDraftGoals((prev) => prev.filter((_, i) => i !== index))
  }

  const sanitizedDraftGoals = (): DailyGoalDraftItem[] | null => {
    const cleaned: DailyGoalDraftItem[] = []
    for (const g of draftGoals) {
      const desc = g.description.trim()
      if (!desc) {
        setError('Goal descriptions cannot be blank. Remove empty goals or fill them in.')
        return null
      }
      if (desc.length > 200) {
        setError('Each goal description must be 200 characters or less.')
        return null
      }
      cleaned.push({ id: g.id ?? null, description: desc })
    }
    return cleaned
  }

  const toggleCompletedGoal = (goalId: string, checked: boolean) => {
    setNotice(null)
    setCompletedGoalIds((prev) =>
      checked ? (prev.includes(goalId) ? prev : [...prev, goalId]) : prev.filter((id) => id !== goalId)
    )
  }

  const toggleTag = (tag: string) => {
    setNotice(null)
    let tagList = tags ? tags.split(',').map((t) => t.trim()).filter(Boolean) : []
    if (tagList.includes(tag)) {
      tagList = tagList.filter((t) => t !== tag)
    } else {
      tagList.push(tag)
    }
    setTags(tagList.join(','))
  }

  const handleNewTagSubmit = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Enter') {
      e.preventDefault()
      const tag = newTag.trim()
      if (tag) {
        toggleTag(tag)
        setNewTag('')
      }
    }
  }

  const handleSaveMorningDraft = () => {
    setError(null)
    const goals = sanitizedDraftGoals()
    if (!goals) return
    saveDraftPlanMutation.mutate({ goals })
  }

  const handleCommitMorningPlan = () => {
    setError(null)
    const goals = sanitizedDraftGoals()
    if (!goals) return
    commitPlanMutation.mutate({ goals })
  }

  const buildEveningPayload = () => ({
    completedGoalIds,
    journalText,
    restOrContext,
    contextNote,
    tags,
  })

  const handleSaveEveningDraft = () => {
    setError(null)
    saveEveningDraftMutation.mutate(buildEveningPayload())
  }

  const handleSubmitEvening = () => {
    setError(null)
    if (!journalText.trim()) {
      setError('Write a brief evening reflection before submitting and locking today.')
      return
    }
    submitReflectionMutation.mutate(buildEveningPayload())
  }

  const panelVariants = {
    hidden: { x: '100%', opacity: 0 },
    visible: {
      x: 0,
      opacity: 1,
      transition: { type: 'spring', stiffness: 300, damping: 30 },
    },
    exit: {
      x: '100%',
      opacity: 0,
      transition: { duration: 0.25, ease: 'easeIn' },
    },
  }

  return (
    <AnimatePresence>
      {isOpen && (
        <>
          <motion.div
            className="fixed inset-0 z-40 bg-black/60 backdrop-blur-sm"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            onClick={onClose}
          />

          <motion.div
            className="fixed top-0 right-0 bottom-0 z-50 w-full max-w-md glass border-l border-bg-border flex flex-col"
            variants={panelVariants}
            initial="hidden"
            animate="visible"
            exit="exit"
          >
            {/* Panel Header */}
            <div className="flex items-center justify-between px-6 py-5 border-b border-bg-border">
              <div>
                <h2 className="text-text-primary font-bold text-base flex items-center gap-2">
                  {status === 'PLAN_DRAFT' && !isLocked
                    ? 'Morning Plan'
                    : status === 'PLAN_COMMITTED' && !isLocked
                    ? 'Evening Reflection'
                    : 'Daily Snapshot'}
                </h2>
                <p className="text-text-muted text-xs mt-0.5 font-mono">
                  {activeCheckIn
                    ? `${activeCheckIn.localDate} · ${activeCheckIn.timezone}`
                    : 'Loading date...'}
                </p>
              </div>
              <motion.button
                onClick={onClose}
                className="p-2 rounded-lg text-text-muted hover:text-text-primary hover:bg-bg-hover transition-colors"
                whileHover={{ scale: 1.1, rotate: 90 }}
                whileTap={{ scale: 0.9 }}
                transition={{ type: 'spring', stiffness: 400, damping: 20 }}
              >
                <X size={18} />
              </motion.button>
            </div>

            {/* Body */}
            <div className="flex-1 overflow-y-auto px-6 py-6 space-y-6 custom-scrollbar">
              {!selectedCheckIn && todayLoading ? (
                <div className="space-y-4 animate-pulse">
                  <div className="h-12 rounded-xl bg-bg-surface" />
                  <div className="h-32 rounded-xl bg-bg-surface" />
                  <div className="h-24 rounded-xl bg-bg-surface" />
                </div>
              ) : !activeCheckIn ? (
                <div className="glass-card p-6 text-center text-sm text-text-muted font-mono">
                  Unable to load today&apos;s check-in.
                </div>
              ) : (
                <>
                  {/* Server Date & Policy Banner */}
                  <div className="glass-card px-4 py-3 flex items-center justify-between gap-3">
                    <div className="flex items-center gap-2 text-xs font-mono text-text-secondary">
                      <Calendar size={13} className="text-accent-bull" />
                      <span>{activeCheckIn.localDate}</span>
                    </div>
                    <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-[10px] font-mono font-semibold uppercase tracking-wider bg-bg-surface border border-bg-border text-text-primary">
                      {status === 'EVALUATED' ? (
                        <><CheckCircle2 size={11} /> Evaluated</>
                      ) : status === 'ABANDONED' ? (
                        <>Abandoned</>
                      ) : status === 'PENDING_EVALUATION' ? (
                        <><Clock size={11} /> Pending Evaluation</>
                      ) : status === 'PLAN_COMMITTED' ? (
                        <><Lock size={11} /> Plan Frozen</>
                      ) : (
                        <>Draft Plan</>
                      )}
                    </span>
                  </div>

                  {/* ── STAGE 1: MORNING PLAN DRAFT ─────────────────────────── */}
                  {status === 'PLAN_DRAFT' && !isLocked && (
                    <>
                      <div className="space-y-3">
                        <div className="flex items-center justify-between">
                          <label className="flex items-center gap-2 text-xs text-text-muted uppercase tracking-wider font-mono">
                            <Target size={12} />
                            Today&apos;s Goals ({draftGoals.length}/{MAX_GOALS})
                          </label>
                        </div>

                        <div className="flex gap-2">
                          <input
                            id="new-goal-input"
                            type="text"
                            value={newGoalText}
                            maxLength={200}
                            onChange={(e) => setNewGoalText(e.target.value)}
                            onKeyDown={(e) => {
                              if (e.key === 'Enter') {
                                e.preventDefault()
                                addDraftGoal(newGoalText)
                              }
                            }}
                            placeholder="Add a concrete goal for today..."
                            className="flex-1 bg-bg-base border border-bg-border rounded-lg px-3.5 py-2.5 text-text-primary text-sm focus:outline-none focus:border-accent-bull/50 transition-colors"
                          />
                          <button
                            id="add-goal-btn"
                            type="button"
                            onClick={() => addDraftGoal(newGoalText)}
                            disabled={!newGoalText.trim() || draftGoals.length >= MAX_GOALS}
                            className="px-3.5 py-2.5 rounded-lg bg-bg-surface border border-bg-border text-text-primary text-xs font-mono font-semibold hover:bg-bg-hover transition-colors disabled:opacity-40 flex items-center gap-1"
                          >
                            <Plus size={14} /> Add
                          </button>
                        </div>

                        {draftGoals.length === 0 ? (
                          <div className="glass-card p-4 text-xs font-mono text-text-muted leading-relaxed">
                            No goals added yet. You may add up to {MAX_GOALS} goals, or commit an empty plan with no penalty.
                          </div>
                        ) : (
                          <div className="space-y-2">
                            {draftGoals.map((goal, idx) => (
                              <div
                                key={goal.id ?? `draft-${idx}`}
                                className="flex items-center gap-2 bg-bg-base border border-bg-border rounded-lg px-3 py-2"
                              >
                                <span className="text-[10px] font-mono text-text-muted w-4">
                                  {idx + 1}.
                                </span>
                                <input
                                  type="text"
                                  value={goal.description}
                                  maxLength={200}
                                  onChange={(e) => updateDraftGoal(idx, e.target.value)}
                                  className="flex-1 bg-transparent text-sm text-text-primary focus:outline-none"
                                  aria-label={`Goal ${idx + 1}`}
                                />
                                <button
                                  type="button"
                                  onClick={() => removeDraftGoal(idx)}
                                  className="p-1 text-text-muted hover:text-text-primary transition-colors"
                                  title="Remove goal"
                                >
                                  <Trash2 size={14} />
                                </button>
                              </div>
                            ))}
                          </div>
                        )}
                      </div>

                      {/* Optional templates from profile disciplines */}
                      {templateDisciplines.length > 0 && (
                        <div className="glass-card px-4 py-3 space-y-2.5">
                          <div className="flex items-center gap-2 text-[11px] font-mono uppercase tracking-wider text-text-muted">
                            <Sparkles size={12} className="text-accent-bull" />
                            <span>Discipline Templates (optional)</span>
                          </div>
                          <div className="flex flex-wrap gap-2">
                            {templateDisciplines.map((tpl) => (
                              <button
                                key={tpl}
                                type="button"
                                onClick={() => addDraftGoal(tpl)}
                                disabled={draftGoals.length >= MAX_GOALS}
                                className="px-2.5 py-1 rounded-full text-xs font-mono border border-bg-border text-text-secondary hover:text-text-primary hover:border-text-muted transition-colors disabled:opacity-40"
                              >
                                + {tpl}
                              </button>
                            ))}
                          </div>
                        </div>
                      )}

                      <p className="text-[11px] font-mono text-text-muted leading-relaxed">
                        Once you commit your morning plan, goal descriptions and membership lock for {activeCheckIn.localDate}.
                      </p>
                    </>
                  )}

                  {/* ── STAGE 2: EVENING REFLECTION (PLAN COMMITTED) ────────── */}
                  {status === 'PLAN_COMMITTED' && !isLocked && (
                    <>
                      {/* Frozen Goals Checklist */}
                      <div className="glass-card px-4 py-3">
                        <div className="flex items-center justify-between mb-2">
                          <div className="flex items-center gap-2">
                            <Target size={12} className="text-accent-bull" />
                            <span className="text-xs text-text-muted uppercase tracking-wider font-mono">
                              Committed Goals
                            </span>
                          </div>
                          <span className="text-[10px] font-mono text-text-muted">
                            {completedGoalIds.length}/{activeCheckIn.goals.length} done
                          </span>
                        </div>
                        {activeCheckIn.goals.length === 0 ? (
                          <p className="text-xs font-mono text-text-muted py-2">
                            Empty plan committed for today (neutral — no artificial penalty).
                          </p>
                        ) : (
                          <div className="divide-y divide-bg-border">
                            {activeCheckIn.goals.map((goal) => (
                              <BooleanToggle
                                key={goal.id}
                                id={`goal-toggle-${goal.id}`}
                                label={goal.description}
                                value={completedGoalIds.includes(goal.id)}
                                onChange={(checked) => toggleCompletedGoal(goal.id, checked)}
                              />
                            ))}
                          </div>
                        )}
                      </div>

                      {/* Necessary Rest / Uncontrollable Context */}
                      <div className="glass-card px-4 py-3 space-y-3">
                        <BooleanToggle
                          id="rest-context-toggle"
                          label="Rest, illness, or external context"
                          value={restOrContext}
                          onChange={(v) => {
                            setNotice(null)
                            setRestOrContext(v)
                          }}
                        />
                        {(restOrContext || contextNote.trim().length > 0) && (
                          <div>
                            <input
                              id="context-note-input"
                              type="text"
                              value={contextNote}
                              maxLength={500}
                              onChange={(e) => {
                                setNotice(null)
                                setContextNote(e.target.value)
                              }}
                              placeholder="Optional note (e.g., sick day, travel, recovery)..."
                              className="w-full bg-bg-base border border-bg-border rounded-lg px-3 py-2 text-text-primary text-xs font-mono focus:outline-none focus:border-accent-bull/50 transition-colors"
                            />
                          </div>
                        )}
                      </div>

                      {/* Journal Reflection */}
                      <div>
                        <div className="flex items-center justify-between mb-2">
                          <label className="flex items-center gap-2 text-xs text-text-muted uppercase tracking-wider font-mono">
                            <FileText size={12} />
                            Evening Journal
                          </label>
                          <span className="text-[10px] font-mono text-text-muted">
                            {journalText.length}/{MAX_JOURNAL_LENGTH}
                          </span>
                        </div>
                        <textarea
                          id="evening-journal-text"
                          value={journalText}
                          maxLength={MAX_JOURNAL_LENGTH}
                          onChange={(e) => {
                            setNotice(null)
                            setJournalText(e.target.value)
                          }}
                          placeholder="What happened today? Be honest, concrete, and grounded in what you actually did or experienced..."
                          className="w-full bg-bg-base border border-bg-border rounded-lg px-4 py-3 text-text-primary text-sm focus:outline-none focus:border-accent-bull/50 transition-colors resize-none h-40 font-sans leading-relaxed"
                        />
                      </div>

                      {/* AI Mode & Privacy Indicator */}
                      <div className="glass-card px-4 py-3 text-[11px] font-mono text-text-muted leading-relaxed space-y-1">
                        <div className="flex items-center justify-between text-text-secondary">
                          <span>Evaluation Mode</span>
                          <span className="px-2 py-0.5 rounded border border-bg-border text-[10px]">
                            {features?.aiMode === 'gemini'
                              ? aiAnalysisOptIn
                                ? 'External AI (Opted In)'
                                : 'Opt-In Required'
                              : 'Synthetic Demo (Offline)'}
                          </span>
                        </div>
                        <p>
                          {features?.aiMode === 'gemini' && !aiAnalysisOptIn
                            ? 'External AI is configured on the server, but your account has not opted in (configure in Profile Settings).'
                            : features?.aiMode === 'gemini'
                            ? 'Only bounded daily reflection data (no identity or history) is shared on evaluation.'
                            : 'Synthetic demo mode evaluates deterministically offline without external API calls.'}
                        </p>
                      </div>

                      {/* Focus Tags */}
                      <div className="glass-card px-4 py-3">
                        <label className="flex items-center gap-2 text-xs text-text-muted uppercase tracking-wider font-mono mb-3">
                          <Tag size={12} className="text-accent-bull" />
                          Focus Tags
                        </label>
                        <div className="flex flex-wrap gap-2">
                          {availableTags.map((tag) => {
                            const isSelected = tags
                              ? tags.split(',').map((t) => t.trim()).includes(tag)
                              : false
                            return (
                              <button
                                key={tag}
                                type="button"
                                onClick={() => toggleTag(tag)}
                                className={`px-3 py-1.5 rounded-full text-xs font-mono transition-all duration-200 border ${
                                  isSelected
                                    ? 'bg-text-primary text-bg-base border-text-primary'
                                    : 'bg-transparent text-text-muted border-bg-border hover:border-text-muted'
                                }`}
                              >
                                #{tag}
                              </button>
                            )
                          })}
                          <input
                            type="text"
                            placeholder="+ New Tag"
                            value={newTag}
                            onChange={(e) => setNewTag(e.target.value)}
                            onKeyDown={handleNewTagSubmit}
                            className="px-3 py-1.5 bg-transparent border border-bg-border rounded-full text-xs font-mono text-text-primary focus:outline-none focus:border-text-muted w-24 transition-all focus:w-32 placeholder:text-text-muted"
                          />
                        </div>
                      </div>
                    </>
                  )}

                  {/* ── STAGE 3: LOCKED / PENDING EVALUATION SNAPSHOT ───────── */}
                  {isLocked && (
                    <>
                      <div className="glass-card p-4 border border-bg-border space-y-1.5">
                        <div className="flex items-center justify-between gap-2 text-xs font-mono font-semibold text-text-primary">
                          <span className="flex items-center gap-2">
                            {status === 'PENDING_EVALUATION' && liveJob?.status === 'FAILED' ? (
                              <AlertTriangle size={14} className="text-accent-bear" />
                            ) : status === 'PENDING_EVALUATION' && liveJob?.status === 'PROCESSING' ? (
                              <RefreshCw size={14} className="text-accent-bull animate-spin" />
                            ) : (
                              <ShieldAlert size={14} className="text-accent-bull" />
                            )}
                            <span>{activeCheckIn.evaluationStateLabel}</span>
                          </span>
                          {liveJob && (
                            <span className="text-[10px] font-mono text-text-muted">
                              {liveJob.status} · {liveJob.attempts}/{liveJob.maxAttempts}
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-text-muted leading-relaxed">
                          {status === 'PENDING_EVALUATION' && liveJob?.status === 'FAILED'
                            ? (liveJob.errorMessage || 'Evaluation could not finish. Retry without creating duplicate events, or abandon if needed.')
                            : status === 'PENDING_EVALUATION' && liveJob?.status === 'PROCESSING'
                            ? 'Worker is evaluating your locked snapshot. Index changes apply atomically only after ledger commit.'
                            : status === 'PENDING_EVALUATION'
                            ? 'Snapshot locked and queued in PostgreSQL. Polling automatically until evaluation completes; you may also abandon without changing your index.'
                            : status === 'EVALUATED'
                            ? 'This check-in has been evaluated and applied to the immutable growth ledger.'
                            : status === 'ABANDONED'
                            ? 'This check-in was abandoned without changing the index.'
                            : 'Past check-ins are read-only under v1 policy.'}
                        </p>
                      </div>

                      {/* Locked Goals */}
                      <div className="glass-card p-4 space-y-2.5">
                        <div className="flex items-center justify-between">
                          <span className="text-xs font-mono uppercase tracking-wider text-text-muted">
                            Goals ({activeCheckIn.goals.filter((g) => g.completed).length}/{activeCheckIn.goals.length})
                          </span>
                        </div>
                        {activeCheckIn.goals.length === 0 ? (
                          <p className="text-xs font-mono text-text-muted">
                            No goals were planned for this day.
                          </p>
                        ) : (
                          <div className="space-y-2">
                            {activeCheckIn.goals.map((g) => (
                              <div
                                key={g.id}
                                className="flex items-center justify-between gap-2 text-sm py-1 border-b border-bg-border/50 last:border-b-0"
                              >
                                <span className={g.completed ? 'text-text-primary' : 'text-text-muted'}>
                                  {g.description}
                                </span>
                                <span className="text-[10px] font-mono uppercase px-2 py-0.5 rounded border border-bg-border text-text-secondary">
                                  {g.completed ? 'Done' : 'Missed'}
                                </span>
                              </div>
                            ))}
                          </div>
                        )}
                      </div>

                      {activeCheckIn.restOrContext && (
                        <div className="glass-card p-4 space-y-1">
                          <span className="text-[10px] font-mono uppercase tracking-wider text-text-muted">
                            Rest / Context Note
                          </span>
                          <p className="text-xs text-text-primary">
                            {activeCheckIn.contextNote || 'Recorded rest or uncontrollable circumstance.'}
                          </p>
                        </div>
                      )}

                      <div className="glass-card p-4 space-y-2">
                        <span className="text-[10px] font-mono uppercase tracking-wider text-text-muted">
                          Locked Journal
                        </span>
                        <p className="text-sm text-text-primary/90 whitespace-pre-wrap leading-relaxed">
                          {activeCheckIn.journalText || 'No journal text recorded.'}
                        </p>
                      </div>

                      {activeCheckIn.tags && (
                        <div className="flex flex-wrap gap-1.5">
                          {activeCheckIn.tags.split(',').map((t) => t.trim()).filter(Boolean).map((tag) => (
                            <span
                              key={tag}
                              className="px-2.5 py-1 rounded-full text-[10px] font-mono border border-bg-border text-text-muted bg-bg-surface"
                            >
                              #{tag}
                            </span>
                          ))}
                        </div>
                      )}
                    </>
                  )}

                  {notice && (
                    <div className="flex items-center gap-2 text-xs font-mono text-text-primary bg-bg-surface border border-bg-border rounded-lg px-3 py-2">
                      <CheckCircle2 size={14} />
                      <span>{notice}</span>
                    </div>
                  )}

                  {error && (
                    <p className="text-red-500 text-xs font-mono bg-red-500/10 border border-red-500/20 rounded-lg px-3 py-2">
                      {error}
                    </p>
                  )}
                </>
              )}
            </div>

            {/* Panel Footer */}
            <div className="px-6 py-5 border-t border-bg-border">
              {isLocked || !activeCheckIn ? (
                <div className="flex flex-wrap gap-3">
                  {activeCheckIn?.id && status === 'PENDING_EVALUATION' && liveJob?.id && liveJob.status === 'FAILED' && (
                    <button
                      type="button"
                      disabled={isPending}
                      onClick={() => retryMutation.mutate(liveJob.id)}
                      className="flex-1 py-3 px-4 rounded-lg bg-accent-bull text-bg-base text-xs font-mono font-bold hover:opacity-90 transition-opacity disabled:opacity-50 flex items-center justify-center gap-1.5"
                    >
                      <RefreshCw size={13} />
                      {retryMutation.isPending ? 'Re-queuing...' : 'Retry Evaluation'}
                    </button>
                  )}
                  {activeCheckIn?.id && status === 'PENDING_EVALUATION' && (
                    <button
                      type="button"
                      disabled={isPending}
                      onClick={() => {
                        if (confirmAbandon) {
                          abandonMutation.mutate(activeCheckIn.id!)
                        } else {
                          setConfirmAbandon(true)
                        }
                      }}
                      className="flex-1 py-3 px-4 rounded-lg border border-accent-bear/30 text-accent-bear text-xs font-mono font-semibold hover:bg-accent-bear/10 transition-colors disabled:opacity-50"
                    >
                      {confirmAbandon ? 'Confirm Abandon?' : 'Abandon Pending'}
                    </button>
                  )}
                  <button
                    type="button"
                    onClick={onClose}
                    className="flex-1 py-3 px-4 rounded-lg border border-bg-border text-text-primary text-sm font-semibold hover:bg-bg-hover transition-colors"
                  >
                    Close
                  </button>
                </div>
              ) : status === 'PLAN_DRAFT' ? (
                <div className="flex gap-3">
                  <button
                    id="save-plan-draft-btn"
                    type="button"
                    disabled={isPending}
                    onClick={handleSaveMorningDraft}
                    className="flex-1 py-3 rounded-lg border border-bg-border text-text-secondary text-sm font-semibold hover:bg-bg-hover transition-colors disabled:opacity-50 flex items-center justify-center gap-2"
                  >
                    <Save size={14} />
                    Save Draft
                  </button>
                  <button
                    id="commit-plan-btn"
                    type="button"
                    disabled={isPending}
                    onClick={handleCommitMorningPlan}
                    className="flex-1 py-3 rounded-lg bg-accent-bull text-bg-base text-sm font-bold flex items-center justify-center gap-2 disabled:opacity-50"
                  >
                    <Lock size={14} />
                    {commitPlanMutation.isPending ? 'Committing...' : 'Commit Plan'}
                  </button>
                </div>
              ) : (
                <div className="flex gap-3">
                  <button
                    id="save-evening-draft-btn"
                    type="button"
                    disabled={isPending}
                    onClick={handleSaveEveningDraft}
                    className="flex-1 py-3 rounded-lg border border-bg-border text-text-secondary text-sm font-semibold hover:bg-bg-hover transition-colors disabled:opacity-50 flex items-center justify-center gap-2"
                  >
                    <Save size={14} />
                    Save Draft
                  </button>
                  <button
                    id="submit-reflection-btn"
                    type="button"
                    disabled={isPending}
                    onClick={handleSubmitEvening}
                    className="flex-1 py-3 rounded-lg bg-accent-bull text-bg-base text-sm font-bold flex items-center justify-center gap-2 disabled:opacity-50"
                  >
                    <Send size={14} />
                    {submitReflectionMutation.isPending ? 'Submitting...' : 'Submit & Lock'}
                  </button>
                </div>
              )}
            </div>
          </motion.div>
        </>
      )}
    </AnimatePresence>
  )
}
