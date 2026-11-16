import { useState } from 'react'
import { motion, AnimatePresence } from 'framer-motion'
import { ChevronDown, Clock, Lock, CheckCircle2, Eye, Ban, RefreshCw, AlertTriangle } from 'lucide-react'
import { format } from 'date-fns'
import clsx from 'clsx'
import type { DailyCheckIn } from '../types'

interface CheckInCardProps {
  checkIn: DailyCheckIn
  onOpen: (checkIn: DailyCheckIn) => void
}

export default function CheckInCard({ checkIn, onOpen }: CheckInCardProps) {
  const [expanded, setExpanded] = useState(false)

  const totalGoals = checkIn.goals.length
  const completedGoals = checkIn.goals.filter((g) => g.completed).length

  const jobStatus = checkIn.evaluationJob?.status
  const statusMeta =
    checkIn.status === 'EVALUATED'
      ? { label: 'Evaluated', icon: <CheckCircle2 size={11} />, cls: 'bull-bg' }
      : checkIn.status === 'ABANDONED'
      ? { label: 'Abandoned', icon: <Ban size={11} />, cls: 'bg-bg-surface text-text-muted border border-bg-border' }
      : checkIn.status === 'PENDING_EVALUATION' && jobStatus === 'FAILED'
      ? { label: 'Eval Failed', icon: <AlertTriangle size={11} />, cls: 'bear-bg' }
      : checkIn.status === 'PENDING_EVALUATION' && jobStatus === 'PROCESSING'
      ? { label: 'Evaluating', icon: <RefreshCw size={11} className="animate-spin" />, cls: 'bg-bg-card text-text-primary border border-bg-border' }
      : checkIn.status === 'PENDING_EVALUATION'
      ? { label: 'Queued', icon: <Clock size={11} />, cls: 'bg-bg-card text-text-primary border border-bg-border' }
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
        <div className="min-w-[64px] shrink-0">
          <p className="text-text-primary font-mono text-sm font-semibold">
            {format(new Date(checkIn.localDate + 'T00:00:00'), 'MMM dd')}
          </p>
          <p className="text-text-muted font-mono text-[10px]">
            {format(new Date(checkIn.localDate + 'T00:00:00'), 'yyyy')}
          </p>
        </div>

        {/* Goals summary */}
        <div className="flex-1 min-w-0">
          <p className="font-mono text-xs text-text-primary truncate">
            {totalGoals === 0 ? 'No goals planned' : `${completedGoals}/${totalGoals} goals`}
          </p>
          <p className="font-mono text-[10px] text-text-muted truncate">
            {checkIn.restOrContext ? 'Rest / context noted' : checkIn.timezone}
          </p>
        </div>

        {/* Status badge */}
        <div className={clsx(
          'flex items-center gap-1 px-2 py-1 rounded-lg text-[10px] font-mono font-semibold whitespace-nowrap shrink-0',
          statusMeta.cls
        )}>
          {statusMeta.icon}
          <span>{statusMeta.label}</span>
        </div>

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
              {checkIn.status === 'PENDING_EVALUATION' && (
                <p className={clsx(
                  'text-[11px] font-mono',
                  jobStatus === 'FAILED' ? 'text-accent-bear' : 'text-text-muted'
                )}>
                  {jobStatus === 'FAILED'
                    ? (checkIn.evaluationJob?.errorMessage || 'Evaluation failed. Open snapshot to retry.')
                    : jobStatus === 'PROCESSING'
                    ? 'Evaluating reflection · Index updates only after ledger commit.'
                    : 'Snapshot locked · Queued for evaluation (index unchanged).'}
                </p>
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
                {checkIn.status === 'PENDING_EVALUATION' || checkIn.status === 'EVALUATED' || checkIn.status === 'ABANDONED'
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
