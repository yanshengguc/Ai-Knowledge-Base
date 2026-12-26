import request from '@/api/request'
import type { Result } from '@/types/api'

/** The server supplies real, owned chunk IDs; the model cannot choose sources. */
export interface LearningSource {
  fileId: number
  chunkId: number
  chunkIndex?: number | null
  fileName?: string | null
  content: string
}

export interface LearningSelfCheck {
  nodeId: number
  fileId: number
  title: string
  question: string
  referenceAnswer: string
  sources: LearningSource[]
}

export function generateChapterSelfCheck(nodeId: number) {
  return request.post<unknown, Result<LearningSelfCheck>>('/learning/self-check', { nodeId })
}

export interface LearningRecordSource extends LearningSource {
  hash: string
}

export type LearningCriteriaState = 'hidden' | 'available' | 'legacy' | 'unavailable'

export interface LearningCriterion {
  point: string
  chunkId: number
  quote: string
}

export interface LearningRecord {
  id: number
  userId: number
  nodeId: number
  fileId: number
  title: string
  question: string
  answer: string | null
  referenceRevealed: boolean
  answeredAfterReveal: boolean | null
  referenceAnswer: string | null
  sources: LearningRecordSource[]
  sourceState: 'current' | 'changed'
  createdAt: string
  answeredAt: string | null
  criteriaState?: LearningCriteriaState
  criteria?: LearningCriterion[]
}

export type ReviewRating = 'again' | 'hard' | 'good' | 'easy'

export interface LearningReviewSchedule {
  recordId: number
  easeFactor: number
  intervalDays: number
  repetitions: number
  lastRating: ReviewRating | string | null
  nextReviewAt: string
  updatedAt: string
}

export interface LearningReviewItem {
  recordId: number
  knowledgeId: number
  fileId: number
  fileName: string
  title: string
  question: string
  lastAnsweredAt: string
  dueAt: string
  intervalDays?: number | null
  repetitions?: number | null
  lastRating?: string | null
  scheduleAvailable?: boolean
}

export function listDueLearningReviews(signal?: AbortSignal) {
  return request.get<unknown, Result<LearningReviewItem[]>>('/learning/review', { signal })
}

export function rateLearningReview(recordId: number, rating: ReviewRating) {
  return request.post<unknown, Result<LearningReviewSchedule>>(`/learning/review/${recordId}/rate`, { rating })
}

export function getLearningRecordsStatus(signal?: AbortSignal) {
  return request.get<unknown, Result<{ enabled: boolean; available: boolean }>>('/learning/records/status', { signal })
}

export function createLearningRecord(nodeId: number) {
  return request.post<unknown, Result<LearningRecord>>('/learning/records', { nodeId })
}

export function listLearningRecords(fileId: number, signal?: AbortSignal) {
  return request.get<unknown, Result<LearningRecord[]>>('/learning/records', { params: { fileId }, signal })
}

export function getLearningRecord(id: number, signal?: AbortSignal) {
  return request.get<unknown, Result<LearningRecord>>(`/learning/records/${id}`, { signal })
}

export function saveLearningRecordAnswer(id: number, answer: string) {
  return request.put<unknown, Result<LearningRecord>>(`/learning/records/${id}/answer`, { answer })
}

export function revealLearningRecordReference(id: number) {
  return request.post<unknown, Result<LearningRecord>>(`/learning/records/${id}/reveal`)
}

export function deleteLearningRecord(id: number) {
  return request.delete<unknown, Result<null>>(`/learning/records/${id}`)
}

export interface LearningAnswerAttempt {
  id: number
  recordId: number
  requestId: string
  answer: string
  answeredAfterReveal: boolean
  answeredAt: string
}

export type LearningFeedbackOverall =
  | 'acceptable'
  | 'partial'
  | 'conflict'
  | 'insufficient_material'
  | 'criterion_unsupported'
  | 'criterion_out_of_scope'
  | 'needs_review'

export type LearningFeedbackItemStatus =
  | 'supported'
  | 'partial'
  | 'conflict'
  | 'not_addressed'
  | 'criterion_unsupported'
  | 'criterion_out_of_scope'
  | 'needs_review'

export interface LearningFeedbackItem {
  criterionIndex: number
  point: string
  chunkId: number
  status: LearningFeedbackItemStatus
  answerQuote: string
  sourceQuote: string
  reason: string
}

export interface LearningFeedback {
  recordId: number
  userId: number
  promptVersion: string
  model: string
  sourceState: 'current' | 'changed'
  overall: LearningFeedbackOverall
  summary: string
  followUp: string
  items: LearningFeedbackItem[]
}

export function getLearningFeedbackStatus(signal?: AbortSignal) {
  return request.get<unknown, Result<boolean>>('/learning/feedback/status', { signal })
}

export function createLearningFeedback(recordId: number) {
  return request.post<unknown, Result<LearningFeedback>>(`/learning/records/${recordId}/feedback`)
}

export interface SavedLearningFeedback {
  recordId: number
  userId: number
  requestId: string
  state: 'PENDING' | 'SUCCEEDED' | 'FAILED' | 'UNKNOWN'
  questioned: boolean
  createdAt: string
  completedAt: string | null
  feedback: LearningFeedback | null
}
export function getFeedbackHistoryStatus(signal?: AbortSignal) {
  return request.get<unknown, Result<{ enabled: boolean; available: boolean }>>('/learning/feedback/history/status', { signal })
}
export function getSavedFeedback(recordId: number, signal?: AbortSignal) {
  return request.get<unknown, Result<SavedLearningFeedback | null>>(`/learning/records/${recordId}/feedback/saved`, { signal })
}
export function generateSavedFeedback(recordId: number, requestId: string) {
  return request.post<unknown, Result<SavedLearningFeedback>>(`/learning/records/${recordId}/feedback/saved`, { requestId })
}
export function saveFeedbackQuestioned(recordId: number, questioned: boolean) {
  return request.put<unknown, Result<SavedLearningFeedback>>(`/learning/records/${recordId}/feedback/saved/questioned`, { questioned })
}

export function getLearningAttemptsStatus(signal?: AbortSignal) {
  return request.get<unknown, Result<boolean>>('/learning/records/attempts/status', { signal })
}

export function listLearningAttempts(id: number, signal?: AbortSignal) {
  return request.get<unknown, Result<LearningAnswerAttempt[]>>(`/learning/records/${id}/attempts`, { signal })
}

export function saveLearningAttempt(id: number, submission: { requestId: string; answer: string }) {
  return request.post<unknown, Result<LearningAnswerAttempt>>(`/learning/records/${id}/attempts`, submission)
}

export type WeakChapterReason = 'due' | 'rating_again' | 'rating_hard' | 'low_ease' | 'after_reveal'

export interface LearningProfileBookVO {
  knowledgeId: number
  title: string
  category?: string | null
  recordCount: number
  answeredCount: number
  masteredCount: number
  dueCount: number
  weakCount: number
  masteryRate: number
}

export interface LearningProfileCategoryVO {
  category: string
  bookCount: number
  recordCount: number
  masteredCount: number
  dueCount: number
  weakCount: number
  masteryRate: number
}

export interface LearningProfileWeakChapterVO {
  recordId: number
  knowledgeId: number
  knowledgeTitle: string
  fileId: number | null
  fileName?: string | null
  nodeId?: number | null
  chapterTitle: string
  question: string
  reason: WeakChapterReason
  easeFactor?: number | null
  intervalDays?: number | null
  lastRating?: string | null
  dueAt?: string | null
}

export interface LearningProfileVO {
  recordsAvailable: boolean
  scheduleEnabled: boolean
  totalBooks: number
  totalRecords: number
  answeredCount: number
  masteredCount: number
  dueCount: number
  weakCount: number
  overallMasteryRate: number
  books: LearningProfileBookVO[]
  categories: LearningProfileCategoryVO[]
  weakChapters: LearningProfileWeakChapterVO[]
}

export function getLearningProfile(signal?: AbortSignal) {
  return request.get<unknown, Result<LearningProfileVO>>('/learning/profile', { signal })
}
