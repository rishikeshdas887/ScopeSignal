import type { ClientResponse, ScopeBrief, SessionView } from '../api/types';

export const SESSION_ID = '0b0c9a7e-0000-4000-8000-000000000001';

export function sampleBrief(): ScopeBrief {
  return {
    projectTitle: 'Scope brief: Hi, we need a modern five-page website',
    objective: 'To be confirmed',
    deliverables: ['The website must contain five pages.'],
    features: [],
    constraints: [],
    datesAndMilestones: [],
    clientResponsibilities: ['The client will provide the content.'],
    developerResponsibilities: [],
    acceptanceCriteria: [],
    unresolvedDecisions: [
      "The request asks for 'modern', but does not define what that means here.",
      'The expected delivery deadline is not specified.',
    ],
    toBeConfirmed: ['Deadline: To be confirmed'],
    manualSections: [],
    confirmedChecklist: [
      { id: 'chk-req-1', label: 'The website must contain five pages.', requirementId: 'req-1' },
    ],
    clarificationHistory: [
      {
        round: '1',
        source: 'Freelancer question list',
        question: 'What is the target delivery date?',
        answer: '',
        state: 'DRAFT',
        note: 'Not approved yet.',
      },
    ],
    disclaimer: 'This is a project scope clarification record, not a legal contract.',
    exportedAt: null,
  };
}

export function sampleSession(): SessionView {
  return {
    sessionId: SESSION_ID,
    createdAt: '2026-12-20T00:00:00Z',
    updatedAt: '2026-12-20T00:00:00Z',
    originalRequest:
      'Hi, we need a modern five-page website built quickly for our small consulting business. The client will provide the content.',
    analysis: {
      summary: 'The client wants a modern five-page website and will supply the content.',
      requirements: [
        {
          id: 'req-1',
          category: 'DELIVERABLE',
          text: 'The website must contain five pages.',
          status: 'CONFIRMED',
          evidence: {
            quote: 'five-page website',
            sourceType: 'ORIGINAL_REQUEST',
            sourceId: 'original',
            verified: true,
            verificationNote: 'Quotation found in the original request.',
          },
          reviewState: 'ACCEPTED',
          reviewNote: '',
          duplicateOf: null,
          contradicts: [],
        },
        {
          id: 'req-2',
          category: 'DELIVERABLE',
          text: "The request asks for 'modern', but does not define what that means here.",
          status: 'UNCLEAR',
          evidence: {
            quote: 'modern',
            sourceType: 'ORIGINAL_REQUEST',
            sourceId: 'original',
            verified: true,
            verificationNote: 'Quotation found in the original request.',
          },
          reviewState: 'ACCEPTED',
          reviewNote: '',
          duplicateOf: null,
          contradicts: [],
        },
        {
          id: 'req-3',
          category: 'PAGE_COMPONENT',
          text: 'The names of the pages are not specified.',
          status: 'MISSING',
          evidence: {
            quote: '',
            sourceType: 'AI_SUGGESTION',
            sourceId: 'ai-suggestion-req-3',
            verified: false,
            verificationNote: 'No quotation: this item describes information that is missing.',
          },
          reviewState: 'ACCEPTED',
          reviewNote: '',
          duplicateOf: null,
          contradicts: [],
        },
        {
          id: 'req-4',
          category: 'FEATURE',
          text: 'The site must have a booking form.',
          status: 'CONFIRMED',
          evidence: {
            quote: 'booking form',
            sourceType: 'AI_SUGGESTION',
            sourceId: 'ai-suggestion-req-4',
            verified: false,
            verificationNote: 'Quotation not found in the original request.',
          },
          reviewState: 'NEEDS_REVIEW',
          reviewNote: 'Quotation not found in the original request.',
          duplicateOf: null,
          contradicts: [],
        },
      ],
      ambiguities: [
        {
          id: 'amb-1',
          term: 'modern',
          quote: 'modern',
          whyUnclear: 'Design direction is a matter of taste. Ask for a reference or concrete style choices.',
          relatedRequirementIds: ['req-2'],
          source: 'AI',
        },
      ],
      missingDecisions: [
        {
          id: 'md-1',
          topic: 'PAGES',
          description: 'The names of the pages are not specified.',
          relatedRequirementIds: [],
        },
      ],
      questions: [
        {
          id: 'q-1',
          text: 'What is the target delivery date?',
          reason: 'The request asks for quick delivery but gives no date.',
          priority: 'HIGH',
          priorityReason: 'An answer here blocks planning, pricing or the start of work.',
          answerType: 'DATE',
          options: [],
          allowOther: false,
          allowNotDecided: true,
          relatedRequirementIds: ['req-1'],
          approved: false,
          origin: 'RULE',
          order: 0,
        },
        {
          id: 'q-2',
          text: "What does 'modern' mean for this project?",
          reason: 'Design direction is a matter of taste. Ask for a reference or concrete style choices.',
          priority: 'MEDIUM',
          priorityReason: 'This affects effort and expectations, but does not block the start of work.',
          answerType: 'FREE_TEXT',
          options: [],
          allowOther: false,
          allowNotDecided: true,
          relatedRequirementIds: ['req-2'],
          approved: false,
          origin: 'RULE',
          order: 1,
        },
      ],
      model: 'mock-heuristic-v1',
      generatedAt: '2026-12-20T00:00:00Z',
    },
    responses: [],
  };
}

export function sampleApprovedSession(): SessionView {
  const session = sampleSession();
  return {
    ...session,
    analysis: {
      ...session.analysis,
      questions: session.analysis.questions.map((q) => ({ ...q, approved: true })),
    },
  };
}

export function sampleResponses(): ClientResponse[] {
  return [
    {
      id: 'resp-1',
      round: 1,
      receivedAt: '2026-12-20T01:00:00Z',
      rawText:
        '1. The target delivery date is 15 March 2027.\n\n2. We like a clean, modern look, similar to stripe.com.',
      engine: 'rule-reconciler-v2',
      answers: [
        {
          id: 'a-1-1',
          questionId: 'q-1',
          questionText: 'What is the target delivery date?',
          answerText: 'The target delivery date is 15 March 2027.',
          state: 'FULLY_ANSWERED',
          suggestedState: 'FULLY_ANSWERED',
          interpretation: 'Client answered: The target delivery date is 15 March 2027.',
          note: 'The answer gives a date or time frame.',
          relatedRequirementIds: ['req-1'],
          appliedRequirementId: null,
        },
        {
          id: 'a-1-2',
          questionId: 'q-2',
          questionText: "What does 'modern' mean for this project?",
          answerText: 'We like a clean, modern look, similar to stripe.com.',
          state: 'AMBIGUOUS',
          suggestedState: 'AMBIGUOUS',
          interpretation:
            'Unclear answer: We like a clean, modern look, similar to stripe.com. Ask a more specific follow-up.',
          note: 'The answer contains vague wording ("modern", "clean"). Ask for a specific answer.',
          relatedRequirementIds: ['req-2'],
          appliedRequirementId: null,
        },
      ],
    },
  ];
}
