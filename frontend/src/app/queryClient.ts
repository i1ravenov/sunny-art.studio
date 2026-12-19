import { QueryCache, QueryClient } from '@tanstack/react-query';
import { isApiError } from '../api/errors';
import { queryKeys } from '../api/queryKeys';

export function createQueryClient(): QueryClient {
  const queryClient: QueryClient = new QueryClient({
    queryCache: new QueryCache({
      // An expired session shows up as 401 on any query: re-check the user so the guard redirects.
      onError: (error, query) => {
        if (isApiError(error, 401) && query.queryKey[0] !== queryKeys.me[0]) {
          void queryClient.invalidateQueries({ queryKey: queryKeys.me });
        }
      },
    }),
    defaultOptions: {
      queries: {
        // Client errors (4xx) will not change on retry; server and network errors might.
        retry: (failureCount, error) => !(isApiError(error) && error.status < 500) && failureCount < 2,
        refetchOnWindowFocus: false,
      },
    },
  });
  return queryClient;
}
