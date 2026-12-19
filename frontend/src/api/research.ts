import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from './client';
import { call } from './errors';
import { queryKeys } from './queryKeys';
import type { components } from './schema';

export type Execution = components['schemas']['ExecutionResponse'];
export type ExecutionStatus = components['schemas']['StatusResponse'];
export type ExecutionEvent = components['schemas']['EventResponse'];

export const QUESTION_MAX = 4000;

const TERMINAL = new Set<ExecutionStatus['status']>(['COMPLETED', 'FAILED', 'CANCELLED']);

export const isTerminal = (status: ExecutionStatus | undefined) => !!status && TERMINAL.has(status.status);

export function useExecutions(projectId: string) {
  return useQuery({
    queryKey: queryKeys.executions(projectId),
    queryFn: () => call(api.GET('/api/v1/projects/{projectId}/research', { params: { path: { projectId } } })),
    // Keeps the list current while a run is in progress.
    refetchInterval: (query) => (query.state.data?.items.some((e) => !isTerminal(e.state)) ? 3000 : false),
  });
}

export function useExecution(researchId: string) {
  return useQuery({
    queryKey: queryKeys.execution(researchId),
    queryFn: () => call(api.GET('/api/v1/research/{researchId}', { params: { path: { researchId } } })),
  });
}

export function useStartResearch(projectId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (question: string) =>
      call(
        api.POST('/api/v1/projects/{projectId}/research', { params: { path: { projectId } }, body: { question } }),
      ),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: queryKeys.executions(projectId) }),
  });
}

export function useCancelResearch(researchId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () =>
      call(api.POST('/api/v1/research/{researchId}/cancel', { params: { path: { researchId } } })),
    onSuccess: (execution) => {
      queryClient.setQueryData(queryKeys.execution(researchId), execution);
      queryClient.setQueryData(queryKeys.executionStatus(researchId), execution.state);
    },
  });
}
