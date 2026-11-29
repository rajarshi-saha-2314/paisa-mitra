import { Alert, Button, Card, Group, SimpleGrid, Stack, Table, Text, Title } from '@mantine/core';
import { Link } from 'react-router';
import { ledger } from '../../api/endpoints';
import { ProblemAlert } from '../../components/ProblemAlert';
import { StateBadge } from '../../components/StateBadge';
import { useLoad } from '../../hooks/useLoad';
import { formatStamp, isTodayIst } from '../../lib/dates';
import { formatPaise } from '../../lib/money';

/** Same threshold the ledger uses for the low-float ops alert (Rs 2,000). */
const LOW_FLOAT_PAISE = 200_000;

export function AgentDashboard() {
  const float = useLoad(ledger.float, [], 15_000);
  const commission = useLoad(() => ledger.commission(1), [], 60_000);
  const txns = useLoad(() => ledger.transactions(0, 50), [], 15_000);
  const today = (txns.data?.items ?? []).filter((t) => isTodayIst(t.createdAt));
  const todayDone = today.filter((t) => t.state === 'COMPLETED');

  return (
    <Stack>
      <Title order={3}>Dashboard</Title>
      <ProblemAlert problem={float.problem ?? txns.problem} />
      {float.data !== null && float.data < LOW_FLOAT_PAISE && (
        <Alert color="orange" title="Low float">
          Your float is below {formatPaise(LOW_FLOAT_PAISE)}. Ops has been alerted; request a top-up before large
          cash-outs or bill payments.
        </Alert>
      )}
      <SimpleGrid cols={{ base: 1, sm: 3 }}>
        <Card withBorder radius="md">
          <Text size="sm" c="dimmed">Float balance</Text>
          <Text fz={28} fw={700} data-testid="float">{float.data === null ? '…' : formatPaise(float.data)}</Text>
        </Card>
        <Card withBorder radius="md">
          <Text size="sm" c="dimmed">Commission accrued (unpaid)</Text>
          <Text fz={28} fw={700}>{commission.data ? formatPaise(commission.data.accruedPaise) : '…'}</Text>
        </Card>
        <Card withBorder radius="md">
          <Text size="sm" c="dimmed">Today</Text>
          <Text fz={28} fw={700}>{todayDone.length} done</Text>
          <Text size="xs" c="dimmed">{today.length - todayDone.length} pending or failed</Text>
        </Card>
      </SimpleGrid>
      <Group>
        <Button component={Link} to="/agent/cash-in">Cash-in</Button>
        <Button component={Link} to="/agent/cash-out" variant="light">Cash-out</Button>
        <Button component={Link} to="/agent/bill-pay" variant="light">Bill pay</Button>
      </Group>
      <Card withBorder radius="md">
        <Title order={5} mb="xs">Today&apos;s transactions</Title>
        {today.length === 0 ? <Text c="dimmed" size="sm">Nothing yet today.</Text> : (
          <Table.ScrollContainer minWidth={560}>
            <Table striped highlightOnHover>
              <Table.Thead>
                <Table.Tr><Table.Th>Time</Table.Th><Table.Th>Reference</Table.Th><Table.Th>Type</Table.Th>
                  <Table.Th>State</Table.Th><Table.Th ta="right">Amount</Table.Th></Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {today.map((t) => (
                  <Table.Tr key={t.reference}>
                    <Table.Td>{formatStamp(t.createdAt)}</Table.Td>
                    <Table.Td><Link to={`/agent/history/${t.reference}`}>{t.reference}</Link></Table.Td>
                    <Table.Td>{t.type.replace(/_/g, ' ')}{t.billerCode ? ` · ${t.billerCode}` : ''}</Table.Td>
                    <Table.Td><StateBadge state={t.state} /></Table.Td>
                    <Table.Td ta="right">{formatPaise(t.amountPaise)}</Table.Td>
                  </Table.Tr>
                ))}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        )}
      </Card>
    </Stack>
  );
}
