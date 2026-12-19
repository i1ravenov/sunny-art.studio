import { Navigate, Outlet, useLocation } from 'react-router';
import { useMe } from '../api/auth';
import { isApiError } from '../api/errors';
import { ErrorState, LoadingState } from '../components/StateViews';

/** Renders the protected routes for a logged-in user; sends everyone else to the login page. */
export function AuthGuard() {
  const me = useMe();
  const location = useLocation();

  if (me.isPending) {
    return <LoadingState />;
  }
  if (isApiError(me.error, 401)) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }
  if (me.isError) {
    return <ErrorState error={me.error} onRetry={() => void me.refetch()} />;
  }
  return <Outlet />;
}
