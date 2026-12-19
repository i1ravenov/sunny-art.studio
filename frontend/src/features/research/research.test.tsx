import { act, screen } from '@testing-library/react';
import { addExecution, addProject, backend } from '../../test/server';
import { renderApp } from '../../test/render';

/** The browser's EventSource, driven by the test. jsdom has none, so without it the UI polls. */
class FakeEventSource {
  static readonly CLOSED = 2;
  static instances: FakeEventSource[] = [];
  readyState = 1;
  closed = false;
  onerror: (() => void) | null = null;
  private listeners = new Map<string, (event: Event) => void>();

  constructor(readonly url: string) {
    FakeEventSource.instances.push(this);
  }

  addEventListener(type: string, listener: (event: Event) => void) {
    this.listeners.set(type, listener);
  }

  emit(type: string, data: unknown) {
    act(() => this.listeners.get(type)?.(new MessageEvent(type, { data: JSON.stringify(data) })));
  }

  close() {
    this.closed = true;
  }
}

function openStream(): FakeEventSource {
  const [stream] = FakeEventSource.instances;
  if (!stream) throw new Error('no stream was opened');
  return stream;
}

const occurredAt = '2026-12-19T12:00:00Z';

describe('research', () => {
  afterEach(() => {
    FakeEventSource.instances = [];
    vi.unstubAllGlobals();
  });

  it('starts research and opens its progress page', async () => {
    const project = addProject('P');
    const { user, router } = renderApp(`/projects/${project.id}`);
    await user.type(await screen.findByLabelText('Research question'), 'Why is the sky blue?');
    await user.click(screen.getByRole('button', { name: 'Start research' }));

    expect(await screen.findByRole('heading', { name: 'Why is the sky blue?' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe(`/projects/${project.id}/research/r-1`);
    expect(await screen.findByText('PENDING')).toBeInTheDocument();
    expect(screen.getByText('Placeholder workflow')).toBeInTheDocument();
    expect(backend.csrfHeaders).toEqual(['test-token']);
  });

  it('explains why research could not start', async () => {
    const project = addProject('P');
    const { user } = renderApp(`/projects/${project.id}`);
    await user.type(await screen.findByLabelText('Research question'), 'one too many');
    await user.click(screen.getByRole('button', { name: 'Start research' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('2 research runs in progress');
  });

  it('follows the live stream and closes it after the run ends', async () => {
    vi.stubGlobal('EventSource', FakeEventSource);
    const project = addProject('P');
    const execution = addExecution(project.id, 'Q');
    renderApp(`/projects/${project.id}/research/${execution.researchId}`);
    await screen.findByRole('heading', { name: 'Q' });
    const stream = openStream();
    expect(stream.url).toBe(`/api/v1/research/${execution.researchId}/events`);

    stream.emit('snapshot', { ...execution.state, status: 'RUNNING', currentStage: 'PLANNING', version: 2 });
    stream.emit('STAGE_CHANGED', { seq: 2, type: 'STAGE_CHANGED', stage: 'PLANNING', occurredAt });
    stream.emit('EXECUTION_STARTED', { seq: 1, type: 'EXECUTION_STARTED', occurredAt });
    stream.emit('STAGE_CHANGED', { seq: 2, type: 'STAGE_CHANGED', stage: 'PLANNING', occurredAt });
    expect(screen.getByText('RUNNING')).toBeInTheDocument();
    expect(screen.getByText('Started')).toBeInTheDocument();
    expect(screen.getAllByText('Planning')).toHaveLength(2); // current stage and one timeline entry

    stream.emit('snapshot', {
      ...execution.state,
      status: 'COMPLETED',
      outcome: 'INCOMPLETE',
      completionReason: 'NO_SOURCES',
      version: 3,
    });
    expect(screen.getByText('Incomplete: no sources were collected.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cancel' })).not.toBeInTheDocument();
    act(() => stream.onerror?.());
    expect(stream.closed).toBe(true);
    expect(FakeEventSource.instances).toHaveLength(1);
  });

  it('falls back to polling when the stream keeps failing', async () => {
    vi.stubGlobal('EventSource', FakeEventSource);
    const project = addProject('P');
    const execution = addExecution(project.id, 'Q');
    renderApp(`/projects/${project.id}/research/${execution.researchId}`);
    await screen.findByRole('heading', { name: 'Q' });
    execution.state = { ...execution.state, status: 'FAILED', failureMessage: 'No worker.', version: 5 };
    backend.events = [{ seq: 1, type: 'EXECUTION_FAILED', occurredAt }];

    act(() => {
      for (let i = 0; i < 3; i++) openStream().onerror?.();
    });
    expect(await screen.findByText('No worker.')).toBeInTheDocument();
    expect(await screen.findByText('Failed')).toBeInTheDocument();
  });

  it('cancels a run', async () => {
    const project = addProject('P');
    const execution = addExecution(project.id, 'Q');
    const { user } = renderApp(`/projects/${project.id}/research/${execution.researchId}`);
    await user.click(await screen.findByRole('button', { name: 'Cancel' }));
    expect(await screen.findByText('CANCELLED')).toBeInTheDocument();
  });

  it('shows "not found" for a missing or foreign run', async () => {
    const project = addProject('P');
    renderApp(`/projects/${project.id}/research/nope`);
    expect(await screen.findByText('Research not found')).toBeInTheDocument();
  });
});
