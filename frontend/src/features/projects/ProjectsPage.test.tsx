import { screen, within } from '@testing-library/react';
import { addProject, backend, http, HttpResponse, server } from '../../test/server';
import { renderApp } from '../../test/render';

/** The header button (the empty state may show a second one). */
async function newProjectButton(): Promise<HTMLElement> {
  const [header] = await screen.findAllByRole('button', { name: /new project/i });
  return header as HTMLElement;
}

describe('projects list', () => {
  it('shows a loading state, then the projects', async () => {
    addProject('Quantum batteries', 'Survey of solid-state designs');
    renderApp('/projects');

    expect(screen.getByRole('status')).toHaveTextContent(/loading/i);
    const list = await screen.findByLabelText('Projects');
    expect(within(list).getByText('Quantum batteries')).toBeInTheDocument();
    expect(within(list).getByText('Survey of solid-state designs')).toBeInTheDocument();
  });

  it('shows the empty state for a new user', async () => {
    renderApp('/projects');
    expect(await screen.findByText('No projects yet')).toBeInTheDocument();
  });

  it('shows an error with a retry button', async () => {
    server.use(http.get('*/api/v1/projects', () => HttpResponse.json({ status: 503 }, { status: 503 })));
    const { user } = renderApp('/projects');

    expect(await screen.findByRole('alert')).toHaveTextContent('The server had a problem');
    server.resetHandlers();
    await user.click(screen.getByRole('button', { name: /try again/i }));
    expect(await screen.findByText('No projects yet')).toBeInTheDocument();
  });

  it('creates a project and opens its workspace', async () => {
    const { user, router } = renderApp('/projects');
    await user.click(await newProjectButton());

    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: /create/i }));
    expect(within(dialog).getByText('Title is required')).toBeInTheDocument();

    await user.type(within(dialog).getByLabelText(/title/i), 'Fusion timelines');
    await user.click(within(dialog).getByRole('button', { name: /create/i }));

    expect(await screen.findByRole('heading', { name: 'Fusion timelines' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/projects/p-1');
    expect(backend.csrfHeaders).toEqual(['test-token']);
  });

  it('shows server-side validation errors on the field', async () => {
    const { user } = renderApp('/projects');
    await user.click(await newProjectButton());
    const dialog = await screen.findByRole('dialog');
    await user.type(within(dialog).getByLabelText(/title/i), 'taken');
    await user.click(within(dialog).getByRole('button', { name: /create/i }));
    expect(await within(dialog).findByText('server says no')).toBeInTheDocument();
  });

  it('sends the user to login when the session has expired', async () => {
    addProject('Anything');
    server.use(
      http.get('*/api/v1/projects', () => {
        backend.loggedIn = false;
        return HttpResponse.json({ status: 401, detail: 'Authentication is required.' }, { status: 401 });
      }),
    );
    renderApp('/projects');
    expect(await screen.findByText(/development login/i)).toBeInTheDocument();
  });
});
