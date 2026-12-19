export const queryKeys = {
  me: ['me'] as const,
  projectLists: ['projects', 'list'] as const,
  projectList: (page: number, size: number) => ['projects', 'list', { page, size }] as const,
  project: (id: string) => ['projects', 'detail', id] as const,
};
