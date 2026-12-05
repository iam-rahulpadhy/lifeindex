import { useState, useEffect, useMemo } from 'react'
import { motion, AnimatePresence } from 'framer-motion'
import {
  X, Plus, Calendar, FileText, Target, Tag, Lock, CheckCircle2,
  ShieldAlert, Trash2, Save, Send, Sparkles
} from 'lucide-react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { checkInsApi } from '../api/checkins'
import { useCheckIns, useTodayCheckIn, useAuthFeatures } from '../hooks/useData'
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
  const { data: features } = useAuthFeatures()

  // Resolve the active check-in from the latest query cache.
  const activeCheckIn =
    (selectedCheckIn
      ? checkInHistory?.find((c) => c.id === selectedCheckIn.id) ?? selectedCheckIn
      : todayCheckIn) ?? null
  const isHistoricalReadOnly = Boolean(
    selectedCheckIn && (!todayCheckIn || selectedCheckIn.localDate !== todayCheckIn.localDate)
  )
  const [draftGoals, setDraftGoals] = useState<DailyGoalDraftItem[]>([])
  const [newGoalText, setNewGoalText] = useState('')
  const [goalProgress, setGoalProgress] = useState<Record<string, number | null>>({})
  const [journalText, setJournalText] = useState('')
  const [restOrContext, setRestOrContext] = useState(false)
  const [contextNote, setContextNote] = useState('')
  const [tags, setTags] = useState('')
  const [newTag, setNewTag] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  useEffect(() => {
    if (!isOpen || !activeCheckIn) return
    setDraftGoals(
      activeCheckIn.goals.map((g) => ({ id: g.id, description: g.description }))
    )
    setGoalProgress(Object.fromEntries(activeCheckIn.goals.map((g) => [g.id,
      activeCheckIn.evaluationPreview ? activeCheckIn.evaluationPreview.goalProgress[g.id] ?? null
        : g.progressReported ? g.progressPercent : null])))
    setJournalText(activeCheckIn.journalText || '')
    setRestOrContext(Boolean(activeCheckIn.restOrContext))
    setContextNote(activeCheckIn.contextNote || '')
    setTags(activeCheckIn.tags || '')
    setNewGoalText('')
    setNewTag('')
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
    return Array.from(all)
  }, [checkInHistory])

  const syncCheckIn = (entry: DailyCheckIn) => {
    queryClient.setQueryData(['checkins', 'today'], entry)
    queryClient.setQueryData<DailyCheckIn[]>(['checkins', 'history'], (old) =>
      [entry, ...(old ?? []).filter((c) => c.id !== entry.id)])
    invalidateCheckIns()
  }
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
    onSuccess: (entry) => {
      syncCheckIn(entry)
      setNotice('Evening journal draft saved.')
      setError(null)
    },
    onError: (err) => setError(extractErr(err, 'Failed to save evening draft.')),
  })

  const previewReflectionMutation = useMutation({
    mutationFn: checkInsApi.previewReflection,
    onSuccess: (entry) => {
      syncCheckIn(entry)
      setNotice(null)
      setError(null)
    },
    onError: (err) => setError(extractErr(err, 'Evaluation failed. Retry your saved reflection.')),
  })

  const submitReflectionMutation = useMutation({
    mutationFn: checkInsApi.submitReflection,
    onSuccess: (entry) => {
      syncCheckIn(entry)
      queryClient.invalidateQueries({ queryKey: ['stock'] })
      setNotice(null)
      setError(null)
    },
    onError: (err) => setError(extractErr(err, 'Evaluation failed. Retry the reflection.')),
  })

  const isPending = saveDraftPlanMutation.isPending || commitPlanMutation.isPending || saveEveningDraftMutation.isPending || previewReflectionMutation.isPending || submitReflectionMutation.isPending

  const status = activeCheckIn?.status ?? 'PLAN_DRAFT'
  const preview = activeCheckIn?.evaluationPreview
  const isLocked =
    isHistoricalReadOnly ||
    status === 'EVALUATED'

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

  const updateGoalProgress = (goalId: string, percent: number | null) => {
    setNotice(null)
    setGoalProgress((prev) => ({ ...prev, [goalId]: percent }))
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
    goalProgress: Object.fromEntries((activeCheckIn?.goals ?? []).map((g) => [g.id, goalProgress[g.id] ?? null])),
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
      setError('Write a brief evening reflection before evaluating.')
      return
    }
    previewReflectionMutation.mutate(buildEveningPayload())
  }

  const handleConfirmEvaluation = () => {
    setError(null)
    if (!activeCheckIn?.id || !preview) return
    const confirmed: Record<string, number> = {}
    for (const g of activeCheckIn.goals) {
      const percent = goalProgress[g.id]
      if (percent == null || !Number.isInteger(percent) || percent < 0 || percent > 100) {
        setError('Confirm a completion percentage from 0 to 100 for every goal.')
        return
      }
      confirmed[g.id] = percent
    }
    submitReflectionMutation.mutate({ checkInId: activeCheckIn.id, previewRevision: preview.revision, goalProgress: confirmed })
  }

  const handleEditReflection = () => {
    setError(null)
    // Discard the preview; keep the original draft and any progress reported before evaluation.
    saveEveningDraftMutation.mutate({ ...buildEveningPayload(), goalProgress: Object.fromEntries(
      (activeCheckIn?.goals ?? []).map((g) => [g.id, g.progressReported ? g.progressPercent : null])) })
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
                  {status === 'PLAN_COMMITTED' && !isLocked && !preview && (
                    <fieldset disabled={isPending} className="contents">
                      {/* Committed goals: journal evidence is used unless the user explicitly reports progress. */}
                      <div className="glass-card px-4 py-3 space-y-3">
                        <div className="flex items-center gap-2 text-xs font-mono uppercase text-text-muted">
                          <Target size={12} className="text-accent-bull" /> Committed Goals
                        </div>
                        {activeCheckIn.goals.length === 0 ? <p className="text-xs text-text-muted">No goals planned today.</p> : (
                          <>
                            {activeCheckIn.goals.map((g) => (
                              <div key={g.id} className="flex items-center justify-between gap-3 text-sm">
                                <span className="min-w-0 break-words text-text-primary">{g.description}</span>
                                <span className="shrink-0 text-[10px] font-mono text-text-muted">{goalProgress[g.id] == null ? 'Not reported' : `${goalProgress[g.id]}% reported`}</span>
                              </div>
                            ))}
                            <p className="text-[11px] text-text-muted leading-relaxed">{features?.aiMode === 'gemini' ? 'Describe what you achieved in the journal. AI will suggest goal completion; you can correct it before saving.' : 'You will confirm goal completion on the review screen. Offline mode does not interpret your journal.'}</p>
                          </>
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
                        <p className="text-[11px] text-text-muted leading-relaxed">Context helps the evaluation account for recovery and circumstances; committed goals still count.</p>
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
                            ? 'Your journal and goals are sent to Google. Avoid sensitive personal information.'
                            : 'Offline demo uses goal completion only; no AI service is called.'}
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
                    </fieldset>
                  )}

                  {/* Review the persisted proposal before applying any index change. */}
                  {status === 'PLAN_COMMITTED' && !isLocked && preview && (
                    <>
                      <div className="glass-card p-4 space-y-3">
                        <div className="flex items-center justify-between gap-2 text-xs font-mono uppercase text-text-muted">
                          <span className="flex items-center gap-2"><Sparkles size={14} /> Evaluation preview</span>
                          <span>{preview.provider === 'synthetic' ? 'Offline' : 'Gemini'} · {preview.assessment > 0 ? '+' : ''}{preview.assessment}</span>
                        </div>
                        {preview.summary.map((point, i) => <p key={i} className="text-sm text-text-primary">• {point}</p>)}
                        <p className="text-xs leading-relaxed text-text-muted">{preview.explanation}</p>
                        <p className="text-[11px] text-text-muted font-mono">Your index has not changed yet.</p>
                      </div>
                      <div className="glass-card px-4 py-3 space-y-3">
                        <div className="text-xs font-mono uppercase text-text-muted">Confirm goal progress</div>
                        {activeCheckIn.goals.length === 0 && <p className="text-xs text-text-muted">No goals to confirm.</p>}
                        {activeCheckIn.goals.map((g) => (
                          <div key={g.id} className="border-b border-bg-border pb-3 last:border-0 last:pb-0 space-y-2">
                            <label htmlFor={`goal-review-${g.id}`} className="block text-sm text-text-primary break-words">{g.description}</label>
                            <div className="flex justify-between items-center gap-2">
                              <span className="text-[11px] text-text-muted">{preview.goalProgress[g.id] == null ? 'Needs your input' : `${g.progressReported ? 'Reported' : 'AI suggested'}: ${preview.goalProgress[g.id]}%`}</span>
                              <div className="flex items-center gap-1">
                                <input id={`goal-review-${g.id}`} type="number" min={0} max={100} step={1}
                                  placeholder="0–100" value={goalProgress[g.id] ?? ''} disabled={isPending}
                                  onChange={(e) => updateGoalProgress(g.id, e.target.value === '' ? null : Number(e.target.value))}
                                  className="w-24 bg-bg-base border border-bg-border rounded-lg px-2 py-2 text-sm font-mono text-text-primary" />
                                <span className="text-xs text-text-muted">%</span>
                              </div>
                            </div>
                            <div className="flex justify-between text-[11px] font-mono text-text-muted">
                              <button type="button" disabled={isPending} onClick={() => updateGoalProgress(g.id, 0)}>Set 0%</button>
                              <button type="button" disabled={isPending} onClick={() => updateGoalProgress(g.id, 100)}>Set 100%</button>
                            </div>
                          </div>
                        ))}
                        <p className="text-[11px] leading-relaxed text-text-muted">Check the estimates and correct any errors. Unmentioned goals are not assumed to be failures. Confirm every percentage to apply the index change.</p>
                      </div>
                      <div className="glass-card p-4 space-y-2">
                        <div className="text-xs font-mono uppercase text-text-muted">Saved reflection</div>
                        <p className="text-sm whitespace-pre-wrap break-words text-text-primary">{activeCheckIn.journalText}</p>
                      </div>
                    </>
                  )}

                  {/* ── STAGE 3: LOCKED SNAPSHOT ───────── */}
                  {isLocked && (
                    <>
                      <div className="glass-card p-4 border border-bg-border space-y-1.5">
                        <div className="flex items-center justify-between gap-2 text-xs font-mono font-semibold text-text-primary">
                          <span className="flex items-center gap-2">
                            <ShieldAlert size={14} className="text-accent-bull" />
                            <span>{activeCheckIn.evaluationStateLabel}</span>
                          </span>
                        </div>
                        <p className="text-xs text-text-muted leading-relaxed">
                          {status === 'EVALUATED' ? 'This check-in has been evaluated and saved to your growth history.' : 'Past check-ins are read-only.'}
                        </p>
                      </div>

                      {/* Locked Goals */}
                      <div className="glass-card p-4 space-y-2.5">
                        <div className="flex items-center justify-between">
                          <span className="text-xs font-mono uppercase tracking-wider text-text-muted">
                            Goals ({activeCheckIn.goals.length})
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
                                <span className="shrink-0 text-[10px] font-mono uppercase px-2 py-0.5 rounded border border-bg-border text-text-secondary">
                                  {g.progressReported || status === 'EVALUATED' ? `${g.progressPercent}% done` : 'Not reported'}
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
              ) : preview ? (
                <div className="flex gap-3">
                  <button type="button" disabled={isPending} onClick={handleEditReflection}
                    className="flex-1 py-3 rounded-lg border border-bg-border text-text-secondary text-sm font-semibold disabled:opacity-50">
                    Edit Reflection
                  </button>
                  <button id="confirm-evaluation-btn" type="button" disabled={isPending} onClick={handleConfirmEvaluation}
                    className="flex-1 py-3 rounded-lg bg-accent-bull text-bg-base text-sm font-bold flex items-center justify-center gap-2 disabled:opacity-50">
                    <CheckCircle2 size={14} /> {submitReflectionMutation.isPending ? 'Saving…' : 'Confirm & Save'}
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
                    {previewReflectionMutation.isPending ? 'Evaluating…' : 'Evaluate & Review'}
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
