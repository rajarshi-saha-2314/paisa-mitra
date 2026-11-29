import { Card, SimpleGrid, Stack, Table, Text, Title } from '@mantine/core';
import { ledger } from '../../api/endpoints';
import { ProblemAlert } from '../../components/ProblemAlert';
import { useLoad } from '../../hooks/useLoad';
import { formatStamp } from '../../lib/dates';
import { formatPaise } from '../../lib/money';

export function Commissions() {
  const { data, problem } = useLoad(() => ledger.commission(100), [], 30_000);
  return (
    <Stack>
      <Title order={3}>Commissions</Title>
      <Text size="sm" c="dimmed">
        You earn commission on every successful bill payment. Accrued commission is paid into your float on the 1st of
        each month.
      </Text>
      <ProblemAlert problem={problem} />
      <SimpleGrid cols={{ base: 1, sm: 2 }}>
        <Card withBorder radius="md">
          <Text size="sm" c="dimmed">Accrued, not yet paid</Text>
          <Text fz={28} fw={700}>{data ? formatPaise(data.accruedPaise) : '…'}</Text>
        </Card>
        <Card withBorder radius="md">
          <Text size="sm" c="dimmed">Earned this month</Text>
          <Text fz={28} fw={700}>{data ? formatPaise(data.earnedThisMonthPaise) : '…'}</Text>
        </Card>
      </SimpleGrid>
      <Card withBorder radius="md">
        <Title order={5} mb="xs">Recent entries</Title>
        {data && data.recent.length === 0 ? <Text size="sm" c="dimmed">No commission yet.</Text> : (
          <Table.ScrollContainer minWidth={520}>
            <Table striped>
              <Table.Thead>
                <Table.Tr><Table.Th>When</Table.Th><Table.Th>Reference</Table.Th><Table.Th>For</Table.Th>
                  <Table.Th ta="right">Amount</Table.Th></Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {(data?.recent ?? []).map((e) => (
                  <Table.Tr key={`${e.reference}-${e.at}`}>
                    <Table.Td>{formatStamp(e.at)}</Table.Td>
                    <Table.Td>{e.reference}</Table.Td>
                    <Table.Td>{e.type === 'COMMISSION_PAYOUT' ? 'Paid into float' : `Bill pay · ${e.billerCode ?? ''}`}</Table.Td>
                    <Table.Td ta="right" c={e.amountPaise < 0 ? 'dimmed' : 'teal'}>{formatPaise(e.amountPaise)}</Table.Td>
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
