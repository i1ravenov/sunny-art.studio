import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from './client';
import { call } from './errors';
import { queryKeys } from './queryKeys';
import type { components } from './schema';

export type Project = components['schemas']['ProjectResponse'];
export type ProjectPage = components['schemas']['PageResponseProjectResponse'];
export type ProjectInput = { title: string; description: string };

export const PROJECT_TITLE_MAX = 200;
export const PROJECT_DESCRIPTION_MAX = 5000;

export function useProjects(page: number, size = 20) {
  return useQuery({
    queryKey: queryKeys.projectList(page, size),
    queryFn: () => call(api.GET('/api/v1/projects', { params: { query: { page, size } } })),
    placeholderData: keepPreviousData,
  });
}

/** Pass {@code enabled: false} while the project is being deleted, so it is not fetched again. */
export function useProject(projectId: string, { enabled = true }: { enabled?: boolean } = {}) {
  return useQuery({
    queryKey: queryKeys.project(projectId),
    queryFn: () => call(api.GET('/api/v1/projects/{projectId}', { params: { path: { projectId } } })),
    enabled,
  });
}

export function useCreateProject() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: ProjectInput) => call(api.POST('/api/v1/projects', { body: input })),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: queryKeys.projectLists }),
  });
}

export function useUpdateProject(projectId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (input: ProjectInput) =>
      call(api.PATCH('/api/v1/projects/{projectId}', { params: { path: { projectId } }, body: input })),
    onSuccess: (project) => {
      queryClient.setQueryData(queryKeys.project(projectId), project);
      return queryClient.invalidateQueries({ queryKey: queryKeys.projectLists });
    },
  });
}

export function useDeleteProject(projectId: string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => call(api.DELETE('/api/v1/projects/{projectId}', { params: { path: { projectId } } })),
    onSuccess: () => {
      queryClient.removeQueries({ queryKey: queryKeys.project(projectId) });
      return queryClient.invalidateQueries({ queryKey: queryKeys.projectLists });
    },
  });
}

