import { screen } from '@testing-library/react';
import { backend } from '../../test/server';
import { renderApp } from '../../test/render';

describe('login', () => {
  it('redirects a logged-out user to the login page and back after login', async () => {
    backend.loggedIn = false;
    const { user, router } = renderApp('/projects');

    expect(await screen.findByText(/development login/i)).toBeInTheDocument();
    await user.type(screen.getByLabelText(/username/i), 'alice');
    await user.type(screen.getByLabelText(/password/i, { selector: 'input' }), 'secret');
    await user.click(screen.getByRole('button', { name: /log in/i }));

    expect(await screen.findByRole('heading', { name: 'Projects' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/projects');
    expect(backend.csrfHeaders).toEqual(['test-token']);
  });

  it('shows an error for wrong credentials', async () => {
    backend.loggedIn = false;
    const { user } = renderApp('/login');

    await user.type(await screen.findByLabelText(/username/i), 'alice');
    await user.type(screen.getByLabelText(/password/i, { selector: 'input' }), 'wrong');
    await user.click(screen.getByRole('button', { name: /log in/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid username or password.');
  });

  it('logs out', async () => {
    const { user, router } = renderApp('/projects');
    await user.click(await screen.findByRole('button', { name: /log out/i }));
    expect(await screen.findByText(/development login/i)).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/login');
  });
});
