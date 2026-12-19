import { http, HttpResponse } from 'msw/http';
import { setupServer } from 'msw/node';
import type { Me } from '../api/auth';
import type { Project } from '../api/projects';
import type { Execution, ExecutionEvent } from '../api/research';

/** A small in-memory backend with the same rules as the real one (owner scoping aside). */
interface BackendState {
  loggedIn: boolean;
  projects: Project[];
  csrfHeaders: (string | null)[];
  executions: Execution[];
  events: ExecutionEvent[];
}

export const backend: BackendState = { loggedIn: true, projects: [], csrfHeaders: [], executions: [], events: [] };

export const ME: Me = { id: 'u-1', displayName: 'Alice (dev)', email: 'alice@example.com' };

export function resetBackend() {
  backend.loggedIn = true;
  backend.projects = [];
  backend.csrfHeaders = [];
  backend.executions = [];
  backend.events = [];
}

export function addExecution(projectId: string, question: string): Execution {
  const researchId = `r-${backend.executions.length + 1}`;
  const execution: Execution = {
    researchId,
    projectId,
    questionId: `q-${backend.executions.length + 1}`,
    question,
    state: { researchId, status: 'PENDING', cancelRequested: false, version: 0 },
    createdAt: new Date(Date.UTC(2026, 11, 19)).toISOString(),
    inputTokens: 0,
    outputTokens: 0,
    estimatedCostUsd: 0,
  };
  backend.executions.unshift(execution);
  return execution;
}

export function addProject(title: string, description?: string): Project {
  const now = new Date(Date.UTC(2026, 11, 19, 12, backend.projects.length)).toISOString();
  const project: Project = { id: `p-${backend.projects.length + 1}`, title, description, createdAt: now, updatedAt: now };
  backend.projects.unshift(project);
  return project;
}

const problem = (status: number, detail: string, errors?: { field: string; message: string }[]) =>
  HttpResponse.json({ type: 'about:blank', title: 'Error', status, detail, errors }, {
    status,
    headers: { 'Content-Type': 'application/problem+json' },
  });

const unauthorized = () => problem(401, 'Authentication is required.');

export const handlers = [
  http.get('*/api/v1/auth/csrf', () => new HttpResponse(null, { status: 204 })),
  http.post('*/api/v1/auth/login', async ({ request }) => {
    backend.csrfHeaders.push(request.headers.get('X-XSRF-TOKEN'));
    const form = new URLSearchParams(await request.text());
    if (form.get('username') === 'alice' && form.get('password') === 'secret') {
      backend.loggedIn = true;
      return new HttpResponse(null, { status: 204 });
    }
    return problem(401, 'Invalid username or password.');
  }),
  http.post('*/api/v1/auth/logout', () => {
    backend.loggedIn = false;
    return new HttpResponse(null, { status: 204 });
  }),
  http.get('*/api/v1/me', () => (backend.loggedIn ? HttpResponse.json(ME) : unauthorized())),
  http.get('*/api/v1/projects/:id/research', ({ params }) => {
    const items = backend.executions.filter((e) => e.projectId === params.id);
    return HttpResponse.json({ items, page: 0, size: 20, totalItems: items.length, totalPages: items.length ? 1 : 0 });
  }),
  http.post('*/api/v1/projects/:id/research', async ({ params, request }) => {
    backend.csrfHeaders.push(request.headers.get('X-XSRF-TOKEN'));
    const body = (await request.json()) as { question: string };
    if (body.question === 'one too many') {
      return problem(429, 'You already have 2 research runs in progress.');
    }
    const execution = addExecution(String(params.id), body.question);
    return HttpResponse.json(
      { researchId: execution.researchId, questionId: execution.questionId, status: 'PENDING' },
      { status: 202 },
    );
  }),
  http.get('*/api/v1/research/:id', ({ params }) => {
    const execution = backend.executions.find((e) => e.researchId === params.id);
    return execution ? HttpResponse.json(execution) : problem(404, 'Research not found');
  }),
  http.get('*/api/v1/research/:id/status', ({ params }) => {
    const execution = backend.executions.find((e) => e.researchId === params.id);
    return execution ? HttpResponse.json(execution.state) : problem(404, 'Research not found');
  }),
  http.get('*/api/v1/research/:id/events', () => HttpResponse.json({ items: backend.events })),
  http.post('*/api/v1/research/:id/cancel', ({ params }) => {
    const execution = backend.executions.find((e) => e.researchId === params.id);
    if (!execution) return problem(404, 'Research not found');
    execution.state = { ...execution.state, status: 'CANCELLED', version: execution.state.version + 1 };
    return HttpResponse.json(execution, { status: 202 });
  }),
  http.get('*/api/v1/projects', ({ request }) => {
    if (!backend.loggedIn) return unauthorized();
    const url = new URL(request.url);
    const page = Number(url.searchParams.get('page') ?? 0);
    const size = Number(url.searchParams.get('size') ?? 20);
    const items = backend.projects.slice(page * size, page * size + size);
    return HttpResponse.json({
      items,
      page,
      size,
      totalItems: backend.projects.length,
      totalPages: Math.ceil(backend.projects.length / size),
    });
  }),
  http.post('*/api/v1/projects', async ({ request }) => {
    if (!backend.loggedIn) return unauthorized();
    backend.csrfHeaders.push(request.headers.get('X-XSRF-TOKEN'));
    const body = (await request.json()) as { title: string; description?: string };
    if (body.title === 'taken') {
      return problem(400, 'The request has invalid fields.', [{ field: 'title', message: 'server says no' }]);
    }
    return HttpResponse.json(addProject(body.title, body.description || undefined), { status: 201 });
  }),
  http.get('*/api/v1/projects/:id', ({ params }) => {
    if (!backend.loggedIn) return unauthorized();
    const project = backend.projects.find((p) => p.id === params.id);
    return project ? HttpResponse.json(project) : problem(404, 'Project not found');
  }),
  http.patch('*/api/v1/projects/:id', async ({ params, request }) => {
    const project = backend.projects.find((p) => p.id === params.id);
    if (!project) return problem(404, 'Project not found');
    const body = (await request.json()) as { title?: string; description?: string };
    project.title = body.title ?? project.title;
    project.description = body.description === '' ? undefined : (body.description ?? project.description);
    return HttpResponse.json(project);
  }),
  http.delete('*/api/v1/projects/:id', ({ params, request }) => {
    backend.csrfHeaders.push(request.headers.get('X-XSRF-TOKEN'));
    const before = backend.projects.length;
    backend.projects = backend.projects.filter((p) => p.id !== params.id);
    return before === backend.projects.length ? problem(404, 'Project not found') : new HttpResponse(null, { status: 204 });
  }),
];

export const server = setupServer(...handlers);
export { http, HttpResponse };
