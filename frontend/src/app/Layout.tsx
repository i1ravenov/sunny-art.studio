import { Anchor, AppShell, Button, Group, Text } from '@mantine/core';
import { Link, Outlet, useNavigate } from 'react-router';
import { useLogout, useMe } from '../api/auth';

export function Layout() {
  const me = useMe();
  const logout = useLogout();
  const navigate = useNavigate();

  return (
    <AppShell header={{ height: 56 }} padding="md">
      <AppShell.Header>
        <Group h="100%" px="md" justify="space-between">
          <Anchor component={Link} to="/projects" fw={700} underline="never">
            Sunny Art
          </Anchor>
          <Group gap="sm">
            {me.data && (
              <Text size="sm" c="dimmed">
                {me.data.displayName}
              </Text>
            )}
            <Button
              size="xs"
              variant="subtle"
              loading={logout.isPending}
              onClick={() => logout.mutate(undefined, { onSettled: () => void navigate('/login') })}
            >
              Log out
            </Button>
          </Group>
        </Group>
      </AppShell.Header>
      <AppShell.Main>
        <Outlet />
      </AppShell.Main>
    </AppShell>
  );
}
