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

export type DailyCheckInStatus =
  | 'PLAN_DRAFT'
  | 'PLAN_COMMITTED'
  | 'EVALUATED'

export interface DailyGoal {
  id: string
  position: number
  description: string
  completed: boolean
  progressPercent: number
  progressReported: boolean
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
  evaluationPreview?: EvaluationPreview | null
}

export interface DailyGoalDraftItem {
  id?: string | null
  description: string
}

export interface MorningPlanRequest {
  goals: DailyGoalDraftItem[]
}

export interface EvaluationPreview {
  revision: string
  assessment: number
  summary: string[]
  explanation: string
  provider: string
  goalProgress: Record<string, number | null>
}

export interface ConfirmReflectionRequest {
  checkInId: string
  previewRevision: string
  goalProgress: Record<string, number>
}

export interface EveningReflectionRequest {
  goalProgress: Record<string, number | null>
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
  eventType: 'DAILY_EVALUATION'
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
  appliedPercent: number
  oldPrice: number
  priceDelta: number
  newPrice: number
  summaryPoints: string[]
  evidenceExplanation?: string
  provider: string
}

export interface ChartDataPoint {
  time: string   // YYYY-MM-DD
  value: number
}
