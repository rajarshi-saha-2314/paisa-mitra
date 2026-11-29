import { Anchor, Card, Group, Pagination, Stack, Table, Text, Timeline, Title } from '@mantine/core';
import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { ledger } from '../../api/endpoints';
import { ProblemAlert } from '../../components/ProblemAlert';
import { StateBadge } from '../../components/StateBadge';
import { useLoad } from '../../hooks/useLoad';
import { formatStamp } from '../../lib/dates';
import { formatPaise } from '../../lib/money';

const PAGE_SIZE = 20;

export function History() {
  const [page, setPage] = useState(1);
  const { data, problem } = useLoad(() => ledger.transactions(page - 1, PAGE_SIZE), [page], 20_000);
  const pages = data ? Math.max(1, Math.ceil(data.totalItems / PAGE_SIZE)) : 1;

  return (
    <Stack>
      <Title order={3}>History</Title>
      <ProblemAlert problem={problem} />
      <Card withBorder radius="md">
        <Table.ScrollContainer minWidth={640}>
          <Table striped highlightOnHover>
            <Table.Thead>
              <Table.Tr><Table.Th>When</Table.Th><Table.Th>Reference</Table.Th><Table.Th>Type</Table.Th>
                <Table.Th>State</Table.Th><Table.Th ta="right">Amount</Table.Th></Table.Tr>
            </Table.Thead>
            <Table.Tbody>
              {(data?.items ?? []).map((t) => (
                <Table.Tr key={t.reference}>
                  <Table.Td>{formatStamp(t.createdAt)}</Table.Td>
                  <Table.Td><Anchor component={Link} to={`/agent/history/${t.reference}`}>{t.reference}</Anchor></Table.Td>
                  <Table.Td>{t.type.replace(/_/g, ' ')}{t.billerCode ? ` · ${t.billerCode}` : ''}</Table.Td>
                  <Table.Td><StateBadge state={t.state} /></Table.Td>
                  <Table.Td ta="right">{formatPaise(t.amountPaise)}</Table.Td>
                </Table.Tr>
              ))}
            </Table.Tbody>
          </Table>
        </Table.ScrollContainer>
        <Group justify="space-between" mt="sm">
          <Text size="xs" c="dimmed">{data?.totalItems ?? 0} transactions</Text>
          <Pagination total={pages} value={page} onChange={setPage} size="sm" />
        </Group>
      </Card>
    </Stack>
  );
}

export function TxnDetailPage() {
  const { reference = '' } = useParams();
  const { data, problem } = useLoad(() => ledger.transaction(reference), [reference], 5_000);
  const t = data?.transaction;
  return (
    <Stack maw={560}>
      <Anchor component={Link} to="/agent/history" size="sm">← History</Anchor>
      <Title order={3}>{reference}</Title>
      <ProblemAlert problem={problem} />
      {t && (
        <Card withBorder radius="md">
          <Stack gap="xs">
            <Group justify="space-between">
              <Text fw={600}>{t.type.replace(/_/g, ' ')}{t.billerCode ? ` · ${t.billerCode} ${t.accountRef}` : ''}</Text>
              <StateBadge state={t.state} />
            </Group>
            <Text fz={24} fw={700}>{formatPaise(t.amountPaise)}</Text>
            <Text size="xs" c="dimmed">Created {formatStamp(t.createdAt)} · updated {formatStamp(t.updatedAt)}</Text>
            <Timeline active={data.history.length - 1} bulletSize={14} lineWidth={2} mt="sm">
              {data.history.map((h) => (
                <Timeline.Item key={`${h.to}-${h.at}`} title={h.to.replace(/_/g, ' ')}>
                  <Text size="xs" c="dimmed">{formatStamp(h.at)}{h.reason ? ` · ${h.reason}` : ''}</Text>
                </Timeline.Item>
              ))}
            </Timeline>
          </Stack>
        </Card>
      )}
    </Stack>
  );
}
