export interface User {
  id: string
  username: string
  displayName?: string
  bio?: string
  captureButtonName?: string
  customDisciplines?: string
  timezone?: string
  role: 'USER' | 'ADMIN'
  createdAt: string
}

export interface DailyLedger {
  id: string
  entryDate: string           // ISO date string, e.g. "2024-06-15"
  closingPrice: number
  percentageChange: number
  summaryText: string
  completedDisciplines: string // comma-separated
  tags?: string
  createdAt: string
}

export type DailyCheckInStatus =
  | 'PLAN_DRAFT'
  | 'PLAN_COMMITTED'
  | 'PENDING_EVALUATION'
  | 'EVALUATED'
  | 'ABANDONED'

export interface DailyGoal {
  id: string
  position: number
  description: string
  completed: boolean
}

export type EvaluationJobStatus =
  | 'PENDING'
  | 'PROCESSING'
  | 'COMPLETED'
  | 'FAILED'
  | 'CANCELLED'

export interface EvaluationJob {
  id: string
  checkInId: string
  localDate: string
  status: EvaluationJobStatus
  attempts: number
  maxAttempts: number
  availableAt: string
  errorCode: string | null
  errorMessage: string | null
  growthEventId: string | null
  createdAt: string
  startedAt: string | null
  completedAt: string | null
}

export interface DailyCheckIn {
  id: string | null
  localDate: string
  timezone: string
  status: DailyCheckInStatus
  persisted: boolean
  goals: DailyGoal[]
  journalText: string
  restOrContext: boolean
  contextNote: string
  tags: string
  planCommittedAt: string | null
  journalUpdatedAt: string | null
  submittedAt: string | null
  evaluationStateLabel: string
  evaluationJob?: EvaluationJob | null
}

export interface DailyGoalDraftItem {
  id?: string | null
  description: string
}

export interface MorningPlanRequest {
  goals: DailyGoalDraftItem[]
}

export interface EveningReflectionRequest {
  completedGoalIds: string[]
  journalText: string
  restOrContext: boolean
  contextNote: string
  tags: string
}

export interface AuthRequest {
  username: string
  password: string
  displayName?: string
  timezone?: string
}

export interface AuthResponse {
  token: string
  username: string
  displayName?: string
  bio?: string
  quotation?: string
  captureButtonName?: string
  customDisciplines?: string
  timezone?: string
  aiAnalysisOptIn?: boolean
  aiOptInAt?: string | null
  milestonePenaltyOptIn?: boolean
  demoAccount?: boolean
  role: string
}

export interface StockSummary {
  currentPrice: number
  dailyChange: number         // absolute change
  dailyChangePercent: number  // % change
  sevenDaySma: number | null
  allTimeHigh: number | null
  allTimeLow: number | null
  totalEntries: number
}

export interface StockChartPoint {
  entryDate: string
  closingPrice: number
  percentageChange: number
  eventCount: number
  latestSequence: number
  latestAppliedAt: string
}

export interface GrowthEvent {
  id: string
  sequenceNumber: number
  eventType: 'DAILY_EVALUATION' | 'MILESTONE_COMPLETED' | 'MILESTONE_MISSED'
  sourceId: string
  effectiveDate: string
  appliedAt: string
  scoringVersion: string
  progressAssessment?: number
  restOrContext: boolean
  ambiguousOrInsufficient: boolean
  goalsTotal?: number
  goalsCompleted?: number
  baseline?: number
  progressComponent?: number
  baselineComponent?: number
  goalComponent?: number
  milestoneComponent?: number
  appliedPercent: number
  oldPrice: number
  priceDelta: number
  newPrice: number
  summaryPoints: string[]
  evidenceExplanation?: string
  sourceTitle?: string | null
}

export interface ChartDataPoint {
  time: string   // YYYY-MM-DD
  value: number
}
