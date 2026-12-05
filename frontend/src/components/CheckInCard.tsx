import { useState } from 'react'
import { motion, AnimatePresence } from 'framer-motion'
import {
  ChevronDown, Lock, CheckCircle2, Eye, TrendingUp, TrendingDown
} from 'lucide-react'
import { format } from 'date-fns'
import clsx from 'clsx'
import type { DailyCheckIn, GrowthEvent } from '../types'

interface CheckInCardProps {
  checkIn: DailyCheckIn
  onOpen: (checkIn: DailyCheckIn) => void
  growthEvent?: GrowthEvent
}

function formatSignedPercent(val?: number | null): string {
  const num = Number(val ?? 0)
  return `${num > 0 ? '+' : ''}${num.toFixed(2)}%`
}

function formatSignedDelta(val?: number | null): string {
  const num = Number(val ?? 0)
  return `${num > 0 ? '+' : ''}${num.toFixed(2)}`
}

export default function CheckInCard({
  checkIn,
  onOpen,
  growthEvent,
}: CheckInCardProps) {
  const [expanded, setExpanded] = useState(false)

  const totalGoals = checkIn.goals.length
  const averageProgress = totalGoals === 0 ? 0 : Math.round(checkIn.goals.reduce((sum, g) => sum + (g.progressPercent ?? (g.completed ? 100 : 0)), 0) / totalGoals)
  const hasEvent = Boolean(growthEvent)
  const goalProgressLabel = totalGoals === 0 ? 'No daily goals' : checkIn.status !== 'EVALUATED' ? `${totalGoals} committed goals` : `${averageProgress}% goal progress`
  const pct = Number(growthEvent?.appliedPercent ?? 0)
  const isNeutral = Math.abs(pct) < 0.0001
  const isPositive = pct >= 0

  const compactSummary =
    growthEvent?.summaryPoints?.[0] ||
    goalProgressLabel

  const statusMeta =
    checkIn.status === 'EVALUATED'
      ? { label: 'Evaluated', icon: <CheckCircle2 size={11} />, cls: 'bull-bg' }
      : checkIn.status === 'PLAN_COMMITTED'
      ? { label: 'Committed', icon: <Lock size={11} />, cls: 'bg-bg-surface text-text-secondary border border-bg-border' }
      : { label: 'Draft', icon: <CheckCircle2 size={11} />, cls: 'bg-bg-surface text-text-muted border border-bg-border' }

  return (
    <motion.div
      layout
      className="glass-card overflow-hidden"
      initial={{ opacity: 0, y: 8 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: -8 }}
    >
      <button
        className="w-full flex items-center gap-3 px-4 py-4 text-left hover:bg-bg-hover/30 transition-colors"
        onClick={() => setExpanded((v) => !v)}
      >
        {/* Date */}
        <div className="min-w-[58px] shrink-0">
          <p className="text-text-primary font-mono text-sm font-semibold">
            {format(new Date(checkIn.localDate + 'T00:00:00'), 'MMM dd')}
          </p>
          <p className="text-text-muted font-mono text-[10px]">
            {format(new Date(checkIn.localDate + 'T00:00:00'), 'yyyy')}
          </p>
        </div>

        {/* Compact summary + goals */}
        <div className="flex-1 min-w-0">
          <p className="font-mono text-xs text-text-primary truncate">
            {compactSummary}
          </p>
          <p className="font-mono text-[10px] text-text-muted truncate">
            {goalProgressLabel}
            {hasEvent ? ` · Index ${Number(growthEvent!.newPrice).toFixed(2)}` : ''}
            {checkIn.restOrContext ? ' · Rest noted' : ''}
          </p>
        </div>

        {/* Price movement pill (for evaluated days) or workflow status badge */}
        {hasEvent ? (
          <div className={clsx(
            'flex items-center gap-1 px-2.5 py-1 rounded-lg text-[11px] font-mono font-semibold whitespace-nowrap shrink-0',
            isNeutral ? 'bg-bg-card text-text-secondary border border-bg-border' :
            isPositive ? 'bull-bg' : 'bear-bg'
          )}>
            {!isNeutral && (isPositive ? <TrendingUp size={11} /> : <TrendingDown size={11} />)}
            <span>{formatSignedPercent(growthEvent?.appliedPercent)}</span>
          </div>
        ) : (
          <div className={clsx(
            'flex items-center gap-1 px-2 py-1 rounded-lg text-[10px] font-mono font-semibold whitespace-nowrap shrink-0',
            statusMeta.cls
          )}>
            {statusMeta.icon}
            <span>{statusMeta.label}</span>
          </div>
        )}

        <motion.div
          animate={{ rotate: expanded ? 180 : 0 }}
          transition={{ duration: 0.2 }}
          className="text-text-muted shrink-0"
        >
          <ChevronDown size={16} />
        </motion.div>
      </button>

      <AnimatePresence>
        {expanded && (
          <motion.div
            key="content"
            initial={{ height: 0, opacity: 0 }}
            animate={{ height: 'auto', opacity: 1 }}
            exit={{ height: 0, opacity: 0 }}
            transition={{ duration: 0.25, ease: [0.16, 1, 0.3, 1] }}
            className="overflow-hidden"
          >
            <div className="px-4 pb-4 border-t border-bg-border pt-3 space-y-3">
              {/* Explainable Index Movement Breakdown (shown only after ledger commit) */}
              {growthEvent && (
                <div className="p-3 rounded-xl bg-bg-base/80 border border-bg-border space-y-2.5">
                  <div className="flex items-center justify-between gap-2 text-[11px] font-mono">
                    <span className="text-text-muted uppercase tracking-wider">
                      Movement Explanation
                    </span>
                    <span className="text-text-primary font-semibold">
                      {Number(growthEvent.oldPrice).toFixed(2)} → {Number(growthEvent.newPrice).toFixed(2)} ({formatSignedDelta(growthEvent.priceDelta)})
                    </span>
                  </div>

                  {growthEvent.summaryPoints && growthEvent.summaryPoints.length > 0 && (
                    <ul className="space-y-1 text-xs text-text-primary/90 list-disc list-inside">
                      {growthEvent.summaryPoints.map((pt, idx) => (
                        <li key={idx}>{pt}</li>
                      ))}
                    </ul>
                  )}

                  {growthEvent.evidenceExplanation && (
                    <p className="text-[11px] text-text-muted leading-relaxed">
                      {growthEvent.evidenceExplanation}
                    </p>
                  )}

                  <div className="grid grid-cols-2 gap-2 pt-1">
                    <div className="p-2 rounded-lg bg-bg-surface border border-bg-border/60">
                      <p className="text-[10px] font-mono text-text-muted uppercase">Progress</p>
                      <p className="text-xs font-mono font-bold text-text-primary">
                        {formatSignedPercent(growthEvent.progressComponent)}
                      </p>
                      <p className="text-[10px] font-mono text-text-muted truncate">
                        {growthEvent.restOrContext && growthEvent.scoringVersion === 'simple-v1'
                          ? 'Rest protected (v1)'
                          : growthEvent.ambiguousOrInsufficient
                          ? 'Neutral input'
                          : `Score ${growthEvent.progressAssessment != null && growthEvent.progressAssessment > 0 ? `+${growthEvent.progressAssessment}` : growthEvent.progressAssessment ?? 0}`}
                      </p>
                    </div>

                    <div className="p-2 rounded-lg bg-bg-surface border border-bg-border/60">
                      <p className="text-[10px] font-mono text-text-muted uppercase">Baseline</p>
                      <p className="text-xs font-mono font-bold text-text-primary">
                        {formatSignedPercent(growthEvent.baselineComponent)}
                      </p>
                      <p className="text-[10px] font-mono text-text-muted truncate">
                        Mean {Number(growthEvent.baseline ?? 0).toFixed(2)}
                      </p>
                    </div>

                    <div className="col-span-2 p-2 rounded-lg bg-bg-surface border border-bg-border/60">
                      <p className="text-[10px] font-mono text-text-muted uppercase">Goals</p>
                      <p className="text-xs font-mono font-bold text-text-primary">
                        {formatSignedPercent(growthEvent.goalComponent)}
                      </p>
                      <p className="text-[10px] font-mono text-text-muted truncate">
                        {(growthEvent.goalsTotal ?? 0) === 0
                          ? 'No goals'
                          : ['simple-v3', 'simple-v4'].includes(growthEvent.scoringVersion)
                          ? `${averageProgress}% average progress`
                          : `${growthEvent.goalsCompleted ?? 0}/${growthEvent.goalsTotal} done`}
                      </p>
                    </div>

                  </div>

                  <p className="text-[10px] font-mono text-text-muted">
                    {growthEvent.provider === 'synthetic' ? 'Offline demo' : growthEvent.provider} · #{growthEvent.sequenceNumber} · Effective {growthEvent.effectiveDate} · Applied {format(new Date(growthEvent.appliedAt), 'MMM dd, HH:mm')}
                  </p>
                </div>
              )}

              {checkIn.journalText && (
                <div>
                  <p className="text-text-muted text-[10px] uppercase tracking-widest font-mono mb-1">
                    Reflection
                  </p>
                  <p className="text-text-primary/90 text-xs leading-relaxed whitespace-pre-wrap line-clamp-4">
                    {checkIn.journalText}
                  </p>
                </div>
              )}

              {checkIn.tags && checkIn.tags.trim() && (
                <div className="flex flex-wrap gap-1.5">
                  {checkIn.tags.split(',').map((t) => t.trim()).filter(Boolean).map((tag) => (
                    <span
                      key={tag}
                      className="px-2 py-0.5 rounded-full text-[10px] font-mono border border-bg-border text-text-muted bg-bg-surface"
                    >
                      #{tag}
                    </span>
                  ))}
                </div>
              )}

              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation()
                  onOpen(checkIn)
                }}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-bg-border text-text-secondary text-xs font-mono hover:text-text-primary hover:bg-bg-hover transition-colors"
              >
                <Eye size={12} />
                {checkIn.status === 'EVALUATED'
                  ? 'View Snapshot'
                  : 'Open Check-In'}
              </button>
            </div>
          </motion.div>
        )}
      </AnimatePresence>
    </motion.div>
  )
}
