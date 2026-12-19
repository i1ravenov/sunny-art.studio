import { screen, within } from '@testing-library/react';
import { addProject, backend } from '../../test/server';
import { renderApp } from '../../test/render';

describe('project workspace', () => {
  it('shows the project with empty sections', async () => {
    const project = addProject('Climate models', 'Compare CMIP6 ensembles');
    renderApp(`/projects/${project.id}`);

    expect(await screen.findByRole('heading', { name: 'Climate models' })).toBeInTheDocument();
    expect(screen.getByText('Compare CMIP6 ensembles')).toBeInTheDocument();
    expect(screen.getByText('No research questions yet.')).toBeInTheDocument();
    expect(screen.getByText('No sources yet.')).toBeInTheDocument();
    expect(screen.getByText('No documents yet.')).toBeInTheDocument();
  });

  it('shows "not found" for a missing or foreign project', async () => {
    renderApp('/projects/does-not-exist');
    expect(await screen.findByText('Project not found')).toBeInTheDocument();
  });

  it('edits the project', async () => {
    const project = addProject('Old title', 'Old description');
    const { user } = renderApp(`/projects/${project.id}`);
    await user.click(await screen.findByRole('button', { name: 'Edit' }));

    const dialog = await screen.findByRole('dialog');
    const title = within(dialog).getByLabelText(/title/i);
    await user.clear(title);
    await user.type(title, 'New title');
    await user.click(within(dialog).getByRole('button', { name: 'Save' }));

    expect(await screen.findByRole('heading', { name: 'New title' })).toBeInTheDocument();
  });

  it('deletes the project after confirmation', async () => {
    const project = addProject('To delete');
    const { user, router } = renderApp(`/projects/${project.id}`);
    await user.click(await screen.findByRole('button', { name: 'Delete' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: /delete permanently/i }));

    expect(await screen.findByText('No projects yet')).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/projects');
    expect(backend.projects).toHaveLength(0);
    expect(backend.csrfHeaders).toEqual(['test-token']);
  });
});
