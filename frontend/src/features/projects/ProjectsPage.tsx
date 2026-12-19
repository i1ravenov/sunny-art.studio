import { Button, Card, Group, Pagination, Stack, Text, Title } from '@mantine/core';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { useCreateProject, useProjects } from '../../api/projects';
import { EmptyState, ErrorState, LoadingState } from '../../components/StateViews';
import { ProjectFormModal } from './ProjectFormModal';

const PAGE_SIZE = 20;

export function ProjectsPage() {
  const [page, setPage] = useState(0);
  const [creating, setCreating] = useState(false);
  const projects = useProjects(page, PAGE_SIZE);
  const create = useCreateProject();
  const navigate = useNavigate();

  const newProjectButton = <Button onClick={() => setCreating(true)}>New project</Button>;

  return (
    <Stack maw={900} mx="auto">
      <Group justify="space-between">
        <Title order={2}>Projects</Title>
        {newProjectButton}
      </Group>

      {projects.isPending && <LoadingState label="Loading projects…" />}
      {projects.isError && (
        <ErrorState title="Could not load projects" error={projects.error} onRetry={() => void projects.refetch()} />
      )}
      {projects.data && projects.data.totalItems === 0 && (
        <EmptyState
          title="No projects yet"
          description="A project keeps your research questions, sources and reports together."
          action={newProjectButton}
        />
      )}
      {projects.data && projects.data.items.length > 0 && (
        <Stack gap="sm" aria-label="Projects">
          {projects.data.items.map((project) => (
            <Card key={project.id} withBorder component={Link} to={`/projects/${project.id}`} padding="md">
              <Text fw={600}>{project.title}</Text>
              {project.description && (
                <Text size="sm" c="dimmed" lineClamp={2}>
                  {project.description}
                </Text>
              )}
              <Text size="xs" c="dimmed" mt={4}>
                Updated {new Date(project.updatedAt).toLocaleString()}
              </Text>
            </Card>
          ))}
          {projects.data.totalPages > 1 && (
            <Group justify="center">
              <Pagination
                total={projects.data.totalPages}
                value={page + 1}
                onChange={(value) => setPage(value - 1)}
              />
            </Group>
          )}
        </Stack>
      )}

      <ProjectFormModal
        opened={creating}
        title="New project"
        submitLabel="Create"
        onClose={() => setCreating(false)}
        onSubmit={async (values) => {
          const project = await create.mutateAsync(values);
          setCreating(false);
          void navigate(`/projects/${project.id}`);
        }}
      />
    </Stack>
  );
}
