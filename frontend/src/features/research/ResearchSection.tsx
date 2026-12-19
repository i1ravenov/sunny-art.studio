import { Anchor, Badge, Button, Card, Group, Stack, Text, Textarea, Title } from '@mantine/core';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { errorMessage } from '../../api/errors';
import { QUESTION_MAX, useExecutions, useStartResearch } from '../../api/research';
import { ErrorState, LoadingState } from '../../components/StateViews';
import { STATUS_COLORS } from './labels';

export function ResearchSection({ projectId }: { projectId: string }) {
  const [question, setQuestion] = useState('');
  const start = useStartResearch(projectId);
  const executions = useExecutions(projectId);
  const navigate = useNavigate();

  return (
    <Card withBorder>
      <Stack>
        <Title order={4}>Research</Title>
        <form
          onSubmit={(event) => {
            event.preventDefault();
            start.mutate(question.trim(), {
              onSuccess: (started) => void navigate(`/projects/${projectId}/research/${started.researchId}`),
            });
          }}
        >
          <Stack gap="xs" align="flex-start">
            <Textarea
              label="Research question"
              value={question}
              onChange={(event) => setQuestion(event.currentTarget.value)}
              maxLength={QUESTION_MAX}
              autosize
              minRows={2}
              w="100%"
            />
            {start.isError && (
              <Text size="sm" c="red" role="alert">
                {errorMessage(start.error)}
              </Text>
            )}
            <Button type="submit" loading={start.isPending} disabled={!question.trim()}>
              Start research
            </Button>
          </Stack>
        </form>

        {executions.isPending && <LoadingState label="Loading research…" />}
        {executions.isError && (
          <ErrorState title="Could not load research" error={executions.error} onRetry={() => void executions.refetch()} />
        )}
        {executions.data?.items.length === 0 && (
          <Text size="sm" c="dimmed">
            No research yet.
          </Text>
        )}
        {executions.data?.items.map((execution) => (
          <Group key={execution.researchId} justify="space-between" wrap="nowrap">
            <Anchor component={Link} to={`/projects/${projectId}/research/${execution.researchId}`} size="sm" lineClamp={1}>
              {execution.question}
            </Anchor>
            <Badge color={STATUS_COLORS[execution.state.status]} variant="light">
              {execution.state.status}
            </Badge>
          </Group>
        ))}
      </Stack>
    </Card>
  );
}
