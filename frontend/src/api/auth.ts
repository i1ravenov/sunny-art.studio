import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from './client';
import { call } from './errors';
import { queryKeys } from './queryKeys';
import type { components } from './schema';

export type Me = components['schemas']['MeResponse'];

export function useMe() {
  return useQuery({
    queryKey: queryKeys.me,
    queryFn: () => call(api.GET('/api/v1/me')),
    retry: false,
    staleTime: 5 * 60_000,
  });
}

export function useLogin() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ username, password }: { username: string; password: string }) =>
      call(
        api.POST('/api/v1/auth/login', {
          body: { username, password },
          bodySerializer: (body) => new URLSearchParams(body).toString(),
          headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        }),
      ),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: queryKeys.me }),
  });
}

export function useLogout() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => call(api.POST('/api/v1/auth/logout')),
    onSettled: () => queryClient.clear(),
  });
}
