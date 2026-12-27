export type SourceType = 'ORIGINAL_REQUEST' | 'CLIENT_RESPONSE' | 'FREELANCER_EDIT' | 'AI_SUGGESTION';
export type RequirementStatus = 'CONFIRMED' | 'UNCLEAR' | 'MISSING';
export type ReviewState = 'ACCEPTED' | 'NEEDS_REVIEW' | 'EDITED_BY_FREELANCER' | 'REJECTED';
export type Priority = 'HIGH' | 'MEDIUM' | 'LOW';
export type AnswerType = 'SINGLE_CHOICE' | 'MULTI_CHOICE' | 'DATE' | 'NUMBER' | 'YES_NO' | 'FREE_TEXT';

export type RequirementCategory =
  | 'OBJECTIVE'
  | 'DELIVERABLE'
  | 'FEATURE'
  | 'PAGE_COMPONENT'
  | 'CONTENT_ASSET'
  | 'CONSTRAINT'
  | 'DATE_MILESTONE'
  | 'RESPONSIBILITY'
  | 'ACCEPTANCE_CRITERIA';

export type MissingTopic =
  | 'PAGES'
  | 'FEATURES'
  | 'CONTENT_ASSETS'
  | 'DEADLINE'
  | 'DESIGN_REFERENCE'
  | 'ACCEPTANCE_CRITERIA'
  | 'CLIENT_RESPONSIBILITIES'
  | 'DEVELOPER_RESPONSIBILITIES';

export interface Evidence {
  quote: string;
  sourceType: SourceType;
  sourceId: string;
  verified: boolean;
  verificationNote: string;
}

export interface Requirement {
  id: string;
  category: RequirementCategory;
  text: string;
  status: RequirementStatus;
  evidence: Evidence;
  reviewState: ReviewState;
  reviewNote: string;
  duplicateOf: string | null;
  contradicts: string[];
}

export interface Ambiguity {
  id: string;
  term: string;
  quote: string;
  whyUnclear: string;
  relatedRequirementIds: string[];
  source: string;
}

export interface MissingDecision {
  id: string;
  topic: MissingTopic;
  description: string;
  relatedRequirementIds: string[];
}

export interface ClarificationQuestion {
  id: string;
  text: string;
  reason: string;
  priority: Priority;
  priorityReason: string;
  answerType: AnswerType;
  options: string[];
  allowOther: boolean;
  allowNotDecided: boolean;
  relatedRequirementIds: string[];
  approved: boolean;
  origin: string;
  order: number;
  /** Lineage fields for adaptive follow-up questions. */
  parentQuestionId?: string | null;
  lifecycleState?: string | null;
  whyAsked?: string | null;
  roundNumber?: number;
}

export interface AnalysisResult {
  summary: string;
  requirements: Requirement[];
  ambiguities: Ambiguity[];
  missingDecisions: MissingDecision[];
  questions: ClarificationQuestion[];
  model: string;
  generatedAt: string;
}

export type ResponseAnswerState =
  | 'FULLY_ANSWERED'
  | 'PARTIALLY_ANSWERED'
  | 'AMBIGUOUS'
  | 'CONFLICTING'
  | 'UNANSWERED';

export interface ResponseAnswer {
  id: string;
  questionId: string;
  questionText: string;
  answerText: string;
  state: ResponseAnswerState;
  suggestedState: ResponseAnswerState;
  interpretation: string;
  note: string;
  relatedRequirementIds: string[];
  appliedRequirementId: string | null;
  /** Reviewer decision lifecycle: DRAFT, APPROVED, REJECTED, CLARIFICATION_REQUESTED, SETTLED. */
  decisionState?: string;
  decisionReason?: string | null;
  decisionAt?: string | null;
}

export interface ClientResponse {
  id: string;
  round: number;
  receivedAt: string;
  rawText: string;
  engine: string;
  answers: ResponseAnswer[];
}

export interface AnswerReview {
  state: ResponseAnswerState;
  answerText: string;
  interpretation: string;
  applyToScope: boolean;
  action?: 'APPROVE' | 'REJECT' | 'REQUEST_CLARIFICATION' | 'SETTLE';
  reason?: string;
}

export interface ResponseAnswerInput {
  questionId: string;
  answerText: string;
}

export interface CreateAnalysisResponse {
  session: SessionView;
  accessToken: string;
}

export type RequirementReviewDecision = 'ACCEPT' | 'REJECT';

export interface RequirementUpdate {
  text: string;
  status?: RequirementStatus;
  category?: RequirementCategory;
}

export interface SessionView {
  sessionId: string;
  createdAt: string;
  updatedAt: string;
  originalRequest: string;
  analysis: AnalysisResult;
  responses: ClientResponse[];
}

export interface ChecklistItem {
  id: string;
  label: string;
  requirementId: string;
}

export interface HistoryEntry {
  round: string;
  source: string;
  question: string;
  answer: string;
  state: string;
  note: string;
}

export interface ScopeBrief {
  projectTitle: string;
  objective: string;
  deliverables: string[];
  features: string[];
  constraints: string[];
  datesAndMilestones: string[];
  clientResponsibilities: string[];
  developerResponsibilities: string[];
  acceptanceCriteria: string[];
  unresolvedDecisions: string[];
  toBeConfirmed: string[];
  /** Brief fields the freelancer edited by hand (for example "projectTitle", "deliverables"). */
  manualSections: string[];
  confirmedChecklist: ChecklistItem[];
  clarificationHistory: HistoryEntry[];
  disclaimer: string;
  exportedAt: string | null;
}

export type BriefUpdate = Pick<
  ScopeBrief,
  | 'projectTitle'
  | 'objective'
  | 'deliverables'
  | 'features'
  | 'constraints'
  | 'datesAndMilestones'
  | 'clientResponsibilities'
  | 'developerResponsibilities'
  | 'acceptanceCriteria'
  | 'unresolvedDecisions'
  | 'toBeConfirmed'
>;

/** BriefUpdate without a session id; kept as an alias for existing imports. */
export type BriefUpdateFields = BriefUpdate;

export type InvitationStatus = 'ACTIVE' | 'COMPLETED' | 'EXPIRED' | 'REVOKED';

export interface InvitationView {
  id: string;
  status: InvitationStatus;
  createdAt: string;
  expiresAt: string;
  respondedAt: string | null;
  feedbackRequested: boolean;
  feedbackSubmitted: boolean;
  briefPublished: boolean;
  currentRound?: number;
  totalRounds?: number;
  openRound?: boolean;
  draftSaved?: boolean;
}

export interface CreatedInvitation {
  invitation: InvitationView;
  token: string;
}

export interface ClientQuestion {
  id: string;
  text: string;
  priority: Priority;
  answerType: AnswerType;
  options: string[];
  allowOther: boolean;
  allowNotDecided: boolean;
  order: number;
  whyAsked?: string | null;
}

export interface ClientBrief {
  projectTitle: string;
  objective: string;
  deliverables: string[];
  features: string[];
  constraints: string[];
  datesAndMilestones: string[];
  clientResponsibilities: string[];
  developerResponsibilities: string[];
  acceptanceCriteria: string[];
  unresolvedDecisions: string[];
  toBeConfirmed: string[];
  disclaimer: string;
}

export interface ClientRoundView {
  roundNumber: number;
  status: 'OPEN' | 'ANSWERED' | 'CLOSED';
  answeredCount: number;
  questionCount: number;
  questions: ClientQuestion[];
  answers: Record<string, string>;
  publishedAt?: string | null;
  submittedAt?: string | null;
}

export interface ClientPortalView {
  status: InvitationStatus;
  expiresAt: string;
  introduction: string;
  projectTitle: string;
  questions: ClientQuestion[];
  alreadyResponded: boolean;
  brief: ClientBrief | null;
  feedbackRequested: boolean;
  feedbackSubmitted: boolean;
  privacyNotice: string;
  currentRound?: number;
  totalRounds?: number;
  rounds?: ClientRoundView[];
  draftAnswers?: Record<string, string>;
  draftVersion?: number;
  answeredCount?: number;
  totalQuestions?: number;
  draftRestored?: boolean;
}

export interface ClientDraftView {
  status: string;
  roundNumber: number;
  answers: Record<string, string>;
  version: number;
  updatedAt: string;
}

export interface InvitationHistoryEvent {
  id: string;
  invitationId: string;
  type: string;
  roundNumber: number | null;
  actor: string;
  detail: string;
  createdAt: string;
}

export interface ClientAnswerInput {
  questionId: string;
  answerText: string;
}

export interface FeedbackInput {
  clarity: number;
  usefulness: number;
  accuracy: number;
  overall: number;
  comment?: string;
  consentPublic?: boolean;
}

export interface TrendPoint {
  date: string;
  averageOverall: number;
  count: number;
}

export interface ReviewSummary {
  comment: string;
  overallRating: number;
  createdAt: string;
}

export interface SatisfactionSummary {
  sufficient: boolean;
  submissionCount: number;
  threshold: number;
  message: string;
  label: string;
  overallAverage: number | null;
  averages: Record<string, number>;
  distribution: Record<string, number>;
  trend: TrendPoint[];
  comments: string[];
  reviews: ReviewSummary[];
}

export interface ScopeEvent {
  id: string;
  type: string;
  timestamp: string;
  sourceCategory: string;
  requirementId: string | null;
  questionId: string | null;
  previousValue: string | null;
  newValue: string | null;
  description: string;
}

export interface ScopeVersionItem {
  id: string;
  text: string;
  status?: string | null;
  category?: string | null;
  reviewState?: string | null;
}

export interface ScopeChange {
  type: string;
  requirementId: string | null;
  before: string | null;
  after: string | null;
  explanation: string;
  origin: string | null;
  sourceId: string | null;
  affectedDeliverable: string | null;
}

export interface ScopeVersion {
  id: string;
  label: string;
  timestamp: string;
  items: ScopeVersionItem[];
  number?: number;
  origin?: string | null;
  reason?: string | null;
  sourceId?: string | null;
  changes?: ScopeChange[];
  unresolvedDecisions?: string[];
  /** SHA-256 of immutable snapshot contents. */
  snapshotHash?: string;
  hashValid?: boolean;
}

export interface ScopeImpact {
  affectedDeliverables: string[];
  checklistChanges: string[];
  deadlineChanges: string[];
  briefSectionsAffected: string[];
  resolvedDecisions: string[];
  openDecisions: string[];
  dependencyChanges: string[];
  priorityChanges: string[];
  budgetCalculable: boolean;
  budgetNote: string;
  checklistNote: string;
  dependencyNote: string;
  priorityNote: string;
  disclaimer: string;
}

export interface ScopeVersionComparison {
  from: ScopeVersion;
  to: ScopeVersion;
  changes: ScopeChange[];
  added: number;
  removed: number;
  modified: number;
  impact?: ScopeImpact;
  fromHashValid?: boolean;
  toHashValid?: boolean;
}

export interface ScopeSignOff {
  id: string;
  sessionId: string;
  versionId: string;
  previousVersionId: string | null;
  proposedChange: string;
  reviewer: string;
  decision: 'APPROVED' | 'REJECTED' | 'CHANGES_REQUESTED';
  reason: string;
  sourceEvidence: string | null;
  clientResponseId: string | null;
  affectedRequirements: string[];
  affectedDeliverables: string[];
  createdAt: string;
}

export interface ScopeSignOffInput {
  requestId: string;
  previousVersionId?: string | null;
  proposedChange: string;
  reviewer: string;
  decision: ScopeSignOff['decision'];
  reason: string;
  sourceEvidence?: string;
  clientResponseId?: string;
  affectedRequirements?: string[];
  affectedDeliverables?: string[];
}

export interface SessionInsights {
  totalApprovedQuestions: number;
  fullyAnswered: number;
  partiallyAnswered: number;
  ambiguous: number;
  conflicting: number;
  unanswered: number;
  remainingUnresolvedDecisions: number;
  resolutionRate: number;
  label: string;
  remainingDecisions: string[];
  timeline: ScopeEvent[];
  versions: ScopeVersion[];
}
