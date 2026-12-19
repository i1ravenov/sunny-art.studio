export const queryKeys = {
  me: ['me'] as const,
  projectLists: ['projects', 'list'] as const,
  projectList: (page: number, size: number) => ['projects', 'list', { page, size }] as const,
  project: (id: string) => ['projects', 'detail', id] as const,
  executions: (projectId: string) => ['research', 'list', projectId] as const,
  execution: (id: string) => ['research', 'detail', id] as const,
  executionStatus: (id: string) => ['research', 'status', id] as const,
  executionEvents: (id: string) => ['research', 'events', id] as const,
};
