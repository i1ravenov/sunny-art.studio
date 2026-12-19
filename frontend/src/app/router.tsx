import { Navigate, type RouteObject } from 'react-router';
import { LoginPage } from '../features/auth/LoginPage';
import { ProjectWorkspacePage } from '../features/projects/ProjectWorkspacePage';
import { ProjectsPage } from '../features/projects/ProjectsPage';
import { ExecutionPage } from '../features/research/ExecutionView';
import { AuthGuard } from './AuthGuard';
import { Layout } from './Layout';

export const routes: RouteObject[] = [
  { path: '/login', element: <LoginPage /> },
  {
    element: <AuthGuard />,
    children: [
      {
        element: <Layout />,
        children: [
          { index: true, element: <Navigate to="/projects" replace /> },
          { path: '/projects', element: <ProjectsPage /> },
          { path: '/projects/:projectId', element: <ProjectWorkspacePage /> },
          { path: '/projects/:projectId/research/:researchId', element: <ExecutionPage /> },
        ],
      },
    ],
  },
  { path: '*', element: <Navigate to="/projects" replace /> },
];
