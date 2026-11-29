import { Badge, Card, SegmentedControl, Stack, Table, Text, Title } from '@mantine/core';
import { useState } from 'react';
import { billers } from '../../api/endpoints';
import { ProblemAlert } from '../../components/ProblemAlert';
import { StateBadge } from '../../components/StateBadge';
import { useLoad } from '../../hooks/useLoad';
import { formatStamp } from '../../lib/dates';
import { formatPaise } from '../../lib/money';

type View = 'UNKNOWN' | 'STUCK' | 'FAILED';

export function StuckPayments() {
  const [view, setView] = useState<View>('UNKNOWN');
  const { data, problem } = useLoad(
    () => billers.payments(view === 'STUCK' ? { stuck: true } : { status: view }),
    [view],
    5_000,
  );

  return (
    <Stack>
      <Title order={3}>Biller payments needing attention</Title>
      <Text size="sm" c="dimmed">
        UNKNOWN: the biller&apos;s answer never arrived; the poller keeps asking for the status until it is definite.
        Stuck: dead-lettered after all retries or unresolved for 24 h. These heal themselves when the biller answers.
      </Text>
      <SegmentedControl value={view} onChange={(v) => setView(v as View)} w="fit-content"
        data={[{ value: 'UNKNOWN', label: 'UNKNOWN' }, { value: 'STUCK', label: 'Stuck / DLQ' }, { value: 'FAILED', label: 'Failed' }]} />
      <ProblemAlert problem={problem} />
      <Card withBorder radius="md">
        {data && data.length === 0 ? <Text size="sm" c="dimmed">Nothing here. All clear.</Text> : (
          <Table.ScrollContainer minWidth={820}>
            <Table striped>
              <Table.Thead>
                <Table.Tr><Table.Th>Created</Table.Th><Table.Th>Reference</Table.Th><Table.Th>Biller</Table.Th>
                  <Table.Th ta="right">Amount</Table.Th><Table.Th>Status</Table.Th><Table.Th>Attempts / polls</Table.Th>
                  <Table.Th>Next poll</Table.Th><Table.Th>Reason</Table.Th></Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {(data ?? []).map((p) => (
                  <Table.Tr key={p.txnId}>
                    <Table.Td>{formatStamp(p.createdAt)}</Table.Td>
                    <Table.Td>{p.reference}</Table.Td>
                    <Table.Td>{p.billerCode}</Table.Td>
                    <Table.Td ta="right">{formatPaise(p.amountPaise)}</Table.Td>
                    <Table.Td><StateBadge state={p.status} /> {p.stuck && <Badge color="red" variant="filled">stuck</Badge>}</Table.Td>
                    <Table.Td>{p.attempts} / {p.pollCount}</Table.Td>
                    <Table.Td>{formatStamp(p.nextPollAt)}</Table.Td>
                    <Table.Td><Text size="xs">{p.failureReason ?? '—'}</Text></Table.Td>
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
