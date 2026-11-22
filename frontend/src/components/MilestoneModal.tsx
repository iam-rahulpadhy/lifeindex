import React, { useState, useEffect } from 'react';
import { motion, AnimatePresence } from 'framer-motion';
import { X, Target, Trash2, Lock, ShieldCheck, Ban } from 'lucide-react';
import { Milestone, MilestoneRequest } from '../api/milestones';

interface MilestoneModalProps {
  isOpen: boolean;
  onClose: () => void;
  onSave: (data: MilestoneRequest, id?: string) => Promise<void>;
  onExcuse?: (id: string, reason?: string) => Promise<void>;
  onCancelMilestone?: (id: string) => Promise<void>;
  onDelete?: (id: string) => Promise<void>;
  initialData?: Milestone;
}

export default function MilestoneModal({
  isOpen,
  onClose,
  onSave,
  onExcuse,
  onCancelMilestone,
  onDelete,
  initialData,
}: MilestoneModalProps) {
  const [title, setTitle] = useState('');
  const [targetDate, setTargetDate] = useState('');
  const [isCompleted, setIsCompleted] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [confirmCancelGoal, setConfirmCancelGoal] = useState(false);
  const [excuseMode, setExcuseMode] = useState(false);
  const [excuseReason, setExcuseReason] = useState('');
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (isOpen) {
      if (initialData) {
        setTitle(initialData.title);
        setTargetDate(initialData.targetDate);
        setIsCompleted(initialData.isCompleted);
      } else {
        setTitle('');
        setTargetDate('');
        setIsCompleted(false);
      }
      setConfirmDelete(false);
      setConfirmCancelGoal(false);
      setExcuseMode(false);
      setExcuseReason('');
      setError(null);
    }
  }, [isOpen, initialData]);

  if (!isOpen) return null;

  const isLocked = Boolean(initialData?.locked);
  const canDeleteUnsettled = Boolean(
    initialData &&
      onDelete &&
      !initialData.appliedEventId &&
      initialData.status !== 'MISSED' &&
      !(initialData.status === 'COMPLETED' && initialData.settledAt)
  );

  const extractErr = (err: unknown, fallback: string) =>
    (err as { response?: { data?: { message?: string } } })?.response?.data?.message ?? fallback;

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!title || !targetDate || isLocked) return;

    setIsSubmitting(true);
    setError(null);
    try {
      await onSave({ title, targetDate, isCompleted }, initialData?.id);
      onClose();
    } catch (err) {
      setError(extractErr(err, 'Failed to save milestone.'));
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleExcuseConfirm = async () => {
    if (!initialData || !onExcuse) return;
    setIsSubmitting(true);
    setError(null);
    try {
      await onExcuse(initialData.id, excuseReason.trim() || undefined);
      onClose();
    } catch (err) {
      setError(extractErr(err, 'Failed to excuse milestone.'));
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleCancelGoal = async () => {
    if (!initialData || !onCancelMilestone) return;
    if (!confirmCancelGoal) {
      setConfirmCancelGoal(true);
      setTimeout(() => setConfirmCancelGoal(false), 3000);
      return;
    }
    setIsSubmitting(true);
    setError(null);
    try {
      await onCancelMilestone(initialData.id);
      onClose();
    } catch (err) {
      setError(extractErr(err, 'Failed to cancel milestone.'));
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <AnimatePresence>
      <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/60 backdrop-blur-sm">
        <motion.div
          initial={{ opacity: 0, scale: 0.95, y: 20 }}
          animate={{ opacity: 1, scale: 1, y: 0 }}
          exit={{ opacity: 0, scale: 0.95, y: 20 }}
          className="w-full max-w-md bg-bg-surface border border-bg-border rounded-2xl shadow-2xl overflow-hidden"
        >
          <div className="flex items-center justify-between p-6 border-b border-bg-border/50">
            <h2 className="text-lg font-bold text-text-primary flex items-center gap-2 font-mono uppercase tracking-wider">
              <Target size={20} className="text-accent-bull" />
              {isLocked ? 'Milestone Snapshot' : initialData ? 'Edit Milestone' : 'New Milestone'}
            </h2>
            <button
              onClick={onClose}
              className="p-2 text-text-muted hover:text-text-primary rounded-lg hover:bg-bg-hover transition-colors"
            >
              <X size={20} />
            </button>
          </div>

          <form onSubmit={handleSubmit} className="p-6 space-y-5 max-h-[75vh] overflow-y-auto custom-scrollbar">
            {isLocked && initialData && (
              <div className="p-3.5 rounded-xl bg-bg-base border border-bg-border space-y-1">
                <div className="flex items-center gap-2 text-xs font-mono font-bold text-text-primary">
                  <Lock size={13} className="text-accent-bull" />
                  <span>Locked · {initialData.status}</span>
                  {initialData.appliedPercent != null && (
                    <span className="ml-auto text-xs font-mono">
                      {Number(initialData.appliedPercent) > 0 ? '+' : ''}
                      {Number(initialData.appliedPercent).toFixed(2)}%
                    </span>
                  )}
                </div>
                <p className="text-xs text-text-muted leading-relaxed">
                  {initialData.appliedEventId
                    ? 'Settled after target date and committed to your immutable growth ledger.'
                    : initialData.status === 'EXCUSED'
                    ? `Excused before deadline${initialData.excuseNote ? `: ${initialData.excuseNote}` : ''} (no penalty).`
                    : initialData.status === 'CANCELLED'
                    ? 'Cancelled before deadline without penalty.'
                    : 'Settled past deadline with no index penalty.'}
                </p>
              </div>
            )}

            <div className="space-y-2">
              <label className="text-xs font-bold tracking-widest text-text-secondary uppercase">
                Milestone Title
              </label>
              <input
                type="text"
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                disabled={isLocked || isSubmitting}
                placeholder="e.g. Ship v1 Release"
                className="w-full bg-bg-base border border-bg-border rounded-xl px-4 py-3 text-text-primary focus:outline-none focus:border-text-primary transition-colors font-mono disabled:opacity-60"
                required
              />
            </div>

            <div className="space-y-2">
              <label className="text-xs font-bold tracking-widest text-text-secondary uppercase">
                Target Date
              </label>
              <input
                type="date"
                value={targetDate}
                onChange={(e) => setTargetDate(e.target.value)}
                disabled={isLocked || isSubmitting}
                className="w-full bg-bg-base border border-bg-border rounded-xl px-4 py-3 text-text-primary focus:outline-none focus:border-text-primary transition-colors font-mono disabled:opacity-60"
                required
              />
              {!isLocked && (
                <p className="text-[11px] text-text-muted font-mono">
                  Settles after target date ends in your timezone (+2% if completed on time).
                </p>
              )}
            </div>

            {initialData && !isLocked && (
              <div className="flex items-center justify-between p-4 bg-bg-base border border-bg-border rounded-xl">
                <div>
                  <div className="font-medium text-text-primary">Mark as Completed</div>
                  <div className="text-xs text-text-muted mt-1">
                    Earns +2% one-time event after deadline ends
                  </div>
                </div>
                <button
                  type="button"
                  disabled={isSubmitting}
                  onClick={() => setIsCompleted(!isCompleted)}
                  className={`w-12 h-6 rounded-full transition-colors relative ${
                    isCompleted ? 'bg-text-primary' : 'bg-bg-border'
                  }`}
                >
                  <motion.div
                    className="w-4 h-4 bg-bg-base rounded-full absolute top-1 shadow-sm"
                    animate={{ left: isCompleted ? 'calc(100% - 20px)' : '4px' }}
                    transition={{ type: 'spring', stiffness: 500, damping: 30 }}
                  />
                </button>
              </div>
            )}

            {initialData && !isLocked && initialData.status === 'ACTIVE' && (onExcuse || onCancelMilestone) && (
              <div className="p-3.5 rounded-xl bg-bg-base border border-bg-border/70 space-y-3">
                <p className="text-[11px] font-mono uppercase tracking-wider text-text-muted">
                  Deadline Adjustments (No Penalty)
                </p>
                {excuseMode ? (
                  <div className="space-y-2">
                    <input
                      type="text"
                      maxLength={300}
                      value={excuseReason}
                      onChange={(e) => setExcuseReason(e.target.value)}
                      placeholder="Optional context (e.g. Illness, travel, reprioritized)"
                      className="w-full bg-bg-surface border border-bg-border rounded-lg px-3 py-2 text-xs font-mono text-text-primary focus:outline-none focus:border-accent-bull"
                    />
                    <div className="flex gap-2">
                      <button
                        type="button"
                        disabled={isSubmitting}
                        onClick={handleExcuseConfirm}
                        className="flex-1 py-2 px-3 rounded-lg border border-bg-border bg-bg-surface text-xs font-mono font-semibold text-text-primary hover:bg-bg-hover"
                      >
                        Confirm Excuse
                      </button>
                      <button
                        type="button"
                        disabled={isSubmitting}
                        onClick={() => setExcuseMode(false)}
                        className="py-2 px-3 rounded-lg text-xs font-mono text-text-muted hover:text-text-primary"
                      >
                        Back
                      </button>
                    </div>
                  </div>
                ) : (
                  <div className="flex gap-2">
                    {onExcuse && (
                      <button
                        type="button"
                        disabled={isSubmitting}
                        onClick={() => setExcuseMode(true)}
                        className="flex-1 flex items-center justify-center gap-1.5 py-2 px-3 rounded-lg border border-bg-border text-xs font-mono text-text-secondary hover:text-text-primary hover:bg-bg-hover transition-colors"
                      >
                        <ShieldCheck size={13} />
                        Excuse
                      </button>
                    )}
                    {onCancelMilestone && (
                      <button
                        type="button"
                        disabled={isSubmitting}
                        onClick={handleCancelGoal}
                        className="flex-1 flex items-center justify-center gap-1.5 py-2 px-3 rounded-lg border border-bg-border text-xs font-mono text-text-secondary hover:text-text-primary hover:bg-bg-hover transition-colors"
                      >
                        <Ban size={13} />
                        {confirmCancelGoal ? 'Confirm Cancel?' : 'Cancel Goal'}
                      </button>
                    )}
                  </div>
                )}
              </div>
            )}

            {error && (
              <p className="text-xs font-mono text-accent-bear bg-accent-bear/10 border border-accent-bear/25 rounded-lg px-3 py-2">
                {error}
              </p>
            )}

            <div className="flex items-center justify-between pt-4 border-t border-bg-border/50">
              {canDeleteUnsettled && initialData && onDelete ? (
                <motion.button
                  type="button"
                  disabled={isSubmitting}
                  onClick={async () => {
                    if (confirmDelete) {
                      setIsSubmitting(true);
                      setError(null);
                      try {
                        await onDelete(initialData.id);
                        onClose();
                      } catch (err) {
                        setError(extractErr(err, 'Failed to delete milestone.'));
                      } finally {
                        setIsSubmitting(false);
                      }
                    } else {
                      setConfirmDelete(true);
                      setTimeout(() => setConfirmDelete(false), 3000);
                    }
                  }}
                  className={`flex items-center gap-1.5 px-3 py-2 rounded-lg text-xs font-mono transition-all ${
                    confirmDelete
                      ? 'bg-accent-bear/10 border border-accent-bear/30 text-accent-bear font-semibold'
                      : 'text-text-muted hover:text-accent-bear/70 border border-transparent hover:border-accent-bear/20'
                  }`}
                  whileTap={{ scale: 0.97 }}
                >
                  <Trash2 size={12} />
                  {confirmDelete ? 'Confirm delete?' : 'Delete'}
                </motion.button>
              ) : <div />}

              <div className="flex gap-3">
                <button
                  type="button"
                  onClick={onClose}
                  className="px-5 py-2.5 text-sm font-bold text-text-muted hover:text-text-primary transition-colors"
                  disabled={isSubmitting}
                >
                  {isLocked ? 'Close' : 'Cancel'}
                </button>
                {!isLocked && (
                  <button
                    type="submit"
                    disabled={isSubmitting || !title || !targetDate}
                    className="px-5 py-2.5 bg-text-primary text-bg-base text-sm font-bold rounded-lg hover:bg-white transition-all disabled:opacity-50 disabled:cursor-not-allowed flex items-center gap-2"
                  >
                    {isSubmitting ? 'Saving...' : 'Save Milestone'}
                  </button>
                )}
              </div>
            </div>
          </form>
        </motion.div>
      </div>
    </AnimatePresence>
  );
}
