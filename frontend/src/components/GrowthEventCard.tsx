import { useState } from 'react'
import { motion, AnimatePresence } from 'framer-motion'
import { ChevronDown, Target, TrendingUp, TrendingDown } from 'lucide-react'
import { format } from 'date-fns'
import clsx from 'clsx'
import type { GrowthEvent } from '../types'

interface GrowthEventCardProps {
  event: GrowthEvent
}

export default function GrowthEventCard({ event }: GrowthEventCardProps) {
  const [expanded, setExpanded] = useState(false)

  const pct = Number(event.appliedPercent ?? 0)
  const delta = Number(event.priceDelta ?? 0)
  const isPositive = pct >= 0
  const isCompleted = event.eventType === 'MILESTONE_COMPLETED'
  const title = event.sourceTitle || (isCompleted ? 'Milestone Completed' : 'Milestone Missed')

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
        <div className="min-w-[58px] shrink-0">
          <p className="text-text-primary font-mono text-sm font-semibold">
            {format(new Date(event.effectiveDate + 'T00:00:00'), 'MMM dd')}
          </p>
          <p className="text-text-muted font-mono text-[10px]">
            {format(new Date(event.effectiveDate + 'T00:00:00'), 'yyyy')}
          </p>
        </div>

        <div className="flex-1 min-w-0">
          <p className="font-mono text-xs text-text-primary truncate flex items-center gap-1.5">
            <Target size={11} className={isCompleted ? 'text-accent-bull shrink-0' : 'text-accent-bear shrink-0'} />
            <span className="truncate">{title}</span>
          </p>
          <p className="font-mono text-[10px] text-text-muted truncate">
            {isCompleted ? 'Milestone bonus' : 'Deadline missed'} · Index {Number(event.newPrice).toFixed(2)}
          </p>
        </div>

        <div className={clsx(
          'flex items-center gap-1 px-2.5 py-1 rounded-lg text-[11px] font-mono font-semibold whitespace-nowrap shrink-0',
          isPositive ? 'bull-bg' : 'bear-bg'
        )}>
          {isPositive ? <TrendingUp size={11} /> : <TrendingDown size={11} />}
          <span>{pct > 0 ? `+${pct.toFixed(2)}` : pct.toFixed(2)}%</span>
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
            <div className="px-4 pb-4 border-t border-bg-border pt-3 space-y-2.5">
              <div className="p-3 rounded-xl bg-bg-base/80 border border-bg-border space-y-2">
                <div className="flex items-center justify-between text-[11px] font-mono">
                  <span className="text-text-muted uppercase tracking-wider">
                    Milestone Impact
                  </span>
                  <span className="text-text-primary font-semibold">
                    {Number(event.oldPrice).toFixed(2)} → {Number(event.newPrice).toFixed(2)} ({delta > 0 ? `+${delta.toFixed(2)}` : delta.toFixed(2)})
                  </span>
                </div>

                <div className="grid grid-cols-2 gap-2">
                  <div className="p-2 rounded-lg bg-bg-surface border border-bg-border/60">
                    <p className="text-[10px] font-mono text-text-muted uppercase">Milestone Component</p>
                    <p className="text-xs font-mono font-bold text-text-primary">
                      {pct > 0 ? `+${pct.toFixed(2)}` : pct.toFixed(2)}%
                    </p>
                  </div>
                  <div className="p-2 rounded-lg bg-bg-surface border border-bg-border/60">
                    <p className="text-[10px] font-mono text-text-muted uppercase">Daily Scoring Impact</p>
                    <p className="text-xs font-mono font-bold text-text-muted">Isolated (0.00%)</p>
                  </div>
                </div>

                <p className="text-[10px] font-mono text-text-muted">
                  Seq #{event.sequenceNumber} · Effective deadline {event.effectiveDate} · Settled {format(new Date(event.appliedAt), 'MMM dd, HH:mm')}
                </p>
              </div>
            </div>
          </motion.div>
        )}
      </AnimatePresence>
    </motion.div>
  )
}
