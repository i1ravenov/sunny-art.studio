import type { ExecutionEvent, ExecutionStatus } from '../../api/research';

export const STATUS_COLORS: Record<ExecutionStatus['status'], string> = {
  PENDING: 'gray',
  QUEUED: 'gray',
  RUNNING: 'blue',
  COMPLETED: 'green',
  FAILED: 'red',
  CANCELLED: 'orange',
};

const STAGES: Record<string, string> = {
  PLANNING: 'Planning',
  RETRIEVING: 'Retrieving sources',
  PROCESSING_SOURCES: 'Processing sources',
  EXTRACTING_CLAIMS: 'Extracting claims',
  ANALYZING_EVIDENCE: 'Analyzing evidence',
  ANALYZING_GAPS: 'Analyzing gaps',
  REPORTING: 'Writing the report',
  FINALIZING: 'Finishing',
};

const REASONS: Record<string, string> = {
  CRITERIA_MET: 'the completion criteria were met',
  ITERATION_LIMIT: 'the iteration limit was reached',
  NO_NEW_EVIDENCE: 'no new evidence was found',
  BUDGET_EXHAUSTED: 'the budget was used up',
  TIME_LIMIT: 'the time limit was reached',
  NO_SOURCES: 'no sources were collected',
};

export const stageLabel = (stage: string) => STAGES[stage] ?? stage;

export function resultText(status: ExecutionStatus): string | undefined {
  if (status.status === 'COMPLETED') {
    const reason = REASONS[status.completionReason ?? ''] ?? status.completionReason;
    return `${status.outcome === 'COMPLETE' ? 'Complete' : 'Incomplete'}: ${reason}.`;
  }
  return status.status === 'FAILED' ? status.failureMessage : undefined;
}

export function eventLabel(event: ExecutionEvent): string {
  switch (event.type) {
    case 'EXECUTION_STARTED':
      return event.resumed ? 'Resumed by a new worker' : 'Started';
    case 'STAGE_CHANGED':
      return stageLabel(event.stage ?? '');
    case 'EXECUTION_COMPLETED':
      return 'Completed';
    case 'EXECUTION_FAILED':
      return 'Failed';
    case 'EXECUTION_CANCELLED':
      return 'Cancelled';
    default:
      return event.type.toLowerCase().replaceAll('_', ' ');
  }
}
