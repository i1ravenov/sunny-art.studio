import { Anchor, Button, Card, Group, Modal, SimpleGrid, Stack, Text, Title } from '@mantine/core';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { errorMessage, isApiError } from '../../api/errors';
import { useDeleteProject, useProject, useUpdateProject } from '../../api/projects';
import { EmptyState, ErrorState, LoadingState } from '../../components/StateViews';
import { ResearchSection } from '../research/ResearchSection';
import { ProjectFormModal } from './ProjectFormModal';

const SECTIONS = [
  { title: 'Sources', empty: 'No sources yet.' },
  { title: 'Documents', empty: 'No documents yet.' },
];

export function ProjectWorkspacePage() {
  const { projectId = '' } = useParams();
  const remove = useDeleteProject(projectId);
  // Stop fetching the project once its deletion starts; otherwise it is requested again (404).
  const project = useProject(projectId, { enabled: remove.isIdle || remove.isError });
  const update = useUpdateProject(projectId);
  const navigate = useNavigate();
  const [editing, setEditing] = useState(false);
  const [confirmingDelete, setConfirmingDelete] = useState(false);

  const back = (
    <Anchor component={Link} to="/projects" size="sm">
      ← All projects
    </Anchor>
  );

  if (project.isPending) {
    return <LoadingState label="Loading project…" />;
  }
  if (isApiError(project.error, 404)) {
    return (
      <Stack maw={900} mx="auto">
        {back}
        <EmptyState title="Project not found" description="It may have been deleted, or the link is wrong." />
      </Stack>
    );
  }
  if (project.isError) {
    return (
      <Stack maw={900} mx="auto">
        {back}
        <ErrorState title="Could not load the project" error={project.error} onRetry={() => void project.refetch()} />
      </Stack>
    );
  }

  const data = project.data;
  return (
    <Stack maw={900} mx="auto">
      {back}
      <Group justify="space-between" align="flex-start">
        <div>
          <Title order={2}>{data.title}</Title>
          {data.description && (
            <Text c="dimmed" style={{ whiteSpace: 'pre-wrap' }}>
              {data.description}
            </Text>
          )}
        </div>
        <Group gap="xs">
          <Button variant="default" onClick={() => setEditing(true)}>
            Edit
          </Button>
          <Button color="red" variant="light" onClick={() => setConfirmingDelete(true)}>
            Delete
          </Button>
        </Group>
      </Group>

      <ResearchSection projectId={projectId} />

      <SimpleGrid cols={{ base: 1, sm: 2 }}>
        {SECTIONS.map((section) => (
          <Card key={section.title} withBorder>
            <Title order={4}>{section.title}</Title>
            <Text size="sm" c="dimmed" mt="xs">
              {section.empty}
            </Text>
          </Card>
        ))}
      </SimpleGrid>

      <ProjectFormModal
        opened={editing}
        title="Edit project"
        submitLabel="Save"
        initial={{ title: data.title, description: data.description ?? '' }}
        onClose={() => setEditing(false)}
        onSubmit={async (values) => {
          await update.mutateAsync(values);
          setEditing(false);
        }}
      />

      <Modal opened={confirmingDelete} onClose={() => setConfirmingDelete(false)} title="Delete project?" centered>
        <Stack>
          <Text size="sm">
            “{data.title}” and everything in it will be deleted permanently. This cannot be undone.
          </Text>
          {remove.isError && (
            <Text size="sm" c="red" role="alert">
              {errorMessage(remove.error)}
            </Text>
          )}
          <Group justify="flex-end">
            <Button variant="default" onClick={() => setConfirmingDelete(false)} disabled={remove.isPending}>
              Cancel
            </Button>
            <Button
              color="red"
              loading={remove.isPending}
              onClick={() =>
                remove.mutate(undefined, {
                  onSuccess: () => void navigate('/projects', { replace: true }),
                })
              }
            >
              Delete permanently
            </Button>
          </Group>
        </Stack>
      </Modal>
    </Stack>
  );
}
