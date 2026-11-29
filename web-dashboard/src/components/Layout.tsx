import { AppShell, Badge, Burger, Button, Group, NavLink as MantineNavLink, Text, Title } from '@mantine/core';
import { useDisclosure } from '@mantine/hooks';
import { NavLink, Outlet, useNavigate } from 'react-router';
import { useAuth } from '../auth/AuthContext';

const AGENT_LINKS = [
  { to: '/agent', label: 'Dashboard', end: true },
  { to: '/agent/cash-in', label: 'Cash-in' },
  { to: '/agent/cash-out', label: 'Cash-out' },
  { to: '/agent/bill-pay', label: 'Bill pay' },
  { to: '/agent/commissions', label: 'Commissions' },
  { to: '/agent/history', label: 'History' },
];

const OPS_LINKS = [
  { to: '/ops', label: 'Recon & settlement', end: true },
  { to: '/ops/payments', label: 'Stuck / UNKNOWN payments' },
  { to: '/ops/notifications', label: 'Notification log' },
  { to: '/ops/chaos', label: 'Chaos panel' },
];

export function Layout() {
  const { user, logout } = useAuth();
  const [opened, { toggle, close }] = useDisclosure();
  const navigate = useNavigate();
  const links = user?.role === 'AGENT' ? AGENT_LINKS : OPS_LINKS;

  return (
    <AppShell header={{ height: 56 }} navbar={{ width: 240, breakpoint: 'sm', collapsed: { mobile: !opened } }}
      padding="md">
      <AppShell.Header>
        <Group h="100%" px="md" justify="space-between" wrap="nowrap">
          <Group gap="sm" wrap="nowrap">
            <Burger opened={opened} onClick={toggle} hiddenFrom="sm" size="sm" aria-label="Toggle navigation" />
            <Title order={4}>PaisaMitra</Title>
          </Group>
          <Group gap="sm" wrap="nowrap">
            <Text size="sm" visibleFrom="xs" truncate maw={180}>{user?.fullName}</Text>
            <Badge variant="outline">{user?.role}</Badge>
            <Button size="xs" variant="subtle" onClick={async () => { await logout(); navigate('/login'); }}>
              Log out
            </Button>
          </Group>
        </Group>
      </AppShell.Header>
      <AppShell.Navbar p="xs">
        {links.map((l) => (
          <MantineNavLink key={l.to} component={NavLink} to={l.to} end={l.end} label={l.label} onClick={close} />
        ))}
      </AppShell.Navbar>
      <AppShell.Main>
        <Outlet />
      </AppShell.Main>
    </AppShell>
  );
}
