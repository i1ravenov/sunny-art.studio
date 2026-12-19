import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { api } from '../../api/client';
import { call } from '../../api/errors';
import { queryKeys } from '../../api/queryKeys';
import type { components } from '../../api/schema';
import { type ExecutionEvent, type ExecutionStatus, isTerminal } from '../../api/research';

const EVENT_TYPES = [
  'EXECUTION_STARTED',
  'STAGE_CHANGED',
  'PLAN_CREATED',
  'SEARCH_STARTED',
  'SOURCES_COLLECTED',
  'SOURCES_PROCESSED',
  'EVIDENCE_ANALYSIS_STARTED',
  'ITERATION_STARTED',
  'REPORT_CREATED',
  'EXECUTION_COMPLETED',
  'EXECUTION_FAILED',
  'EXECUTION_CANCELLED',
];
const MAX_STREAM_ERRORS = 3;
const POLL_MS = 2000;

/**
 * Live status and timeline of one run. Uses the SSE stream, and falls back to polling when
 * the stream is unavailable or keeps failing. Render with key={researchId}.
 */
export function useExecutionEvents(researchId: string) {
  const [streamed, setStreamed] = useState<{ status?: ExecutionStatus; events: ExecutionEvent[] }>({ events: [] });
  const [polling, setPolling] = useState(typeof EventSource === 'undefined');

  useEffect(() => {
    if (polling) return;
    const source = new EventSource(`/api/v1/research/${encodeURIComponent(researchId)}/events`);
    let errors = 0;
    let finished = false;
    source.addEventListener('snapshot', (message) => {
      const status = JSON.parse((message as MessageEvent<string>).data) as ExecutionStatus;
      finished = isTerminal(status);
      errors = 0;
      setStreamed((current) => ({ ...current, status }));
    });
    const onEvent = (message: Event) => {
      const event = JSON.parse((message as MessageEvent<string>).data) as ExecutionEvent;
      setStreamed((current) =>
        current.events.some((e) => e.seq === event.seq)
          ? current
          : { ...current, events: [...current.events, event].sort((a, b) => a.seq - b.seq) },
      );
    };
    EVENT_TYPES.forEach((type) => source.addEventListener(type, onEvent));
    source.onerror = () => {
      // The server closes the stream after a terminal status; don't let EventSource reconnect.
      if (finished) {
        source.close();
      } else if (++errors >= MAX_STREAM_ERRORS || source.readyState === EventSource.CLOSED) {
        source.close();
        setPolling(true);
      }
    };
    return () => source.close();
  }, [researchId, polling]);

  const params = { path: { researchId } };
  const status = useQuery({
    queryKey: queryKeys.executionStatus(researchId),
    queryFn: () => call(api.GET('/api/v1/research/{researchId}/status', { params })),
    enabled: polling,
    refetchInterval: (query) => (isTerminal(query.state.data) ? false : POLL_MS),
  });
  const page = useQuery({
    queryKey: queryKeys.executionEvents(researchId),
    // The path also serves the stream, so the generated type is a union; JSON is requested here.
    queryFn: async () =>
      (await call(
        api.GET('/api/v1/research/{researchId}/events', { params, headers: { Accept: 'application/json' } }),
      )) as components['schemas']['EventPage'],
    enabled: polling,
    refetchInterval: isTerminal(status.data) ? false : POLL_MS,
  });

  // One more read once the run has ended, so the last events are not missed.
  const ended = polling && isTerminal(status.data);
  const refetchEvents = page.refetch;
  useEffect(() => {
    if (ended) void refetchEvents();
  }, [ended, refetchEvents]);

  return polling
    ? { status: status.data ?? streamed.status, events: page.data?.items ?? streamed.events }
    : streamed;
}
