import { Alert, Anchor, Badge, Button, Group, Stack, Text, Timeline, Title } from '@mantine/core';
import { useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { Link, useParams } from 'react-router';
import { errorMessage, isApiError } from '../../api/errors';
import { queryKeys } from '../../api/queryKeys';
import { type Execution, isTerminal, useCancelResearch, useExecution } from '../../api/research';
import { EmptyState, ErrorState, LoadingState } from '../../components/StateViews';
import { eventLabel, resultText, stageLabel, STATUS_COLORS } from './labels';
import { useExecutionEvents } from './useExecutionEvents';

export function ExecutionPage() {
  const { projectId = '', researchId = '' } = useParams();
  const execution = useExecution(researchId);
  const back = (
    <Anchor component={Link} to={`/projects/${projectId}`} size="sm">
      ← Back to the project
    </Anchor>
  );

  let content;
  if (execution.isPending) {
    content = <LoadingState label="Loading research…" />;
  } else if (isApiError(execution.error, 404)) {
    content = <EmptyState title="Research not found" description="It may have been deleted, or the link is wrong." />;
  } else if (execution.isError) {
    content = (
      <ErrorState title="Could not load the research" error={execution.error} onRetry={() => void execution.refetch()} />
    );
  } else {
    content = <Progress key={researchId} execution={execution.data} />;
  }
  return (
    <Stack maw={900} mx="auto">
      {back}
      {content}
    </Stack>
  );
}

function Progress({ execution }: { execution: Execution }) {
  const { status: live, events } = useExecutionEvents(execution.researchId);
  const status = live && live.version >= execution.state.version ? live : execution.state;
  const cancel = useCancelResearch(execution.researchId);
  const queryClient = useQueryClient();
  const done = isTerminal(status);

  useEffect(() => {
    if (done) void queryClient.invalidateQueries({ queryKey: queryKeys.executions(execution.projectId) });
  }, [done, execution.projectId, queryClient]);

  const result = resultText(status);
  return (
    <Stack>
      <Group justify="space-between" align="flex-start" wrap="nowrap">
        <Title order={3} style={{ whiteSpace: 'pre-wrap' }}>
          {execution.question}
        </Title>
        {!done && (
          <Button
            variant="light"
            color="red"
            onClick={() => cancel.mutate()}
            loading={cancel.isPending}
            disabled={status.cancelRequested}
          >
            {status.cancelRequested ? 'Cancelling…' : 'Cancel'}
          </Button>
        )}
      </Group>
      <Group gap="xs" role="status" aria-live="polite">
        <Badge color={STATUS_COLORS[status.status]}>{status.status}</Badge>
        {!done && status.currentStage && <Text size="sm">{stageLabel(status.currentStage)}</Text>}
        {result && <Text size="sm">{result}</Text>}
      </Group>
      {cancel.isError && (
        <Text size="sm" c="red" role="alert">
          {errorMessage(cancel.error)}
        </Text>
      )}
      <Alert color="yellow" title="Placeholder workflow">
        This version only tests progress, cancellation and recovery. Nothing is searched or analyzed, and no report is
        written.
      </Alert>
      {events.length > 0 && (
        <Timeline active={events.length - 1} bulletSize={14} lineWidth={2}>
          {events.map((event) => (
            <Timeline.Item key={event.seq} title={eventLabel(event)}>
              <Text size="xs" c="dimmed">
                {new Date(event.occurredAt).toLocaleTimeString()}
              </Text>
            </Timeline.Item>
          ))}
        </Timeline>
      )}
    </Stack>
  );
}
