import { Badge, Card, Group, SegmentedControl, Stack, Table, Tabs, Text, TextInput, Title } from '@mantine/core';
import { useDebouncedValue } from '@mantine/hooks';
import { useState } from 'react';
import { notifications } from '../../api/endpoints';
import { ProblemAlert } from '../../components/ProblemAlert';
import { useLoad } from '../../hooks/useLoad';
import { formatStamp } from '../../lib/dates';
import { formatPaise } from '../../lib/money';

export function Notifications() {
  return (
    <Stack>
      <Title order={3}>Notification log</Title>
      <Text size="sm" c="dimmed">
        What notification-service sent from the SNS → SQS fan-out (mock SMS/push providers), plus ops alerts.
      </Text>
      <Tabs defaultValue="sent" keepMounted={false}>
        <Tabs.List>
          <Tabs.Tab value="sent">Sent messages</Tabs.Tab>
          <Tabs.Tab value="alerts">Low-float alerts</Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="sent" pt="md"><Sent /></Tabs.Panel>
        <Tabs.Panel value="alerts" pt="md"><Alerts /></Tabs.Panel>
      </Tabs>
    </Stack>
  );
}

function Sent() {
  const [channel, setChannel] = useState('ALL');
  const [recipient, setRecipient] = useState('');
  const [debounced] = useDebouncedValue(recipient.trim(), 400);
  const { data, problem } = useLoad(
    () => notifications.sent({ channel: channel === 'ALL' ? undefined : channel, recipient: debounced || undefined, limit: 100 }),
    [channel, debounced],
    5_000,
  );
  return (
    <Stack>
      <Group align="flex-end">
        <SegmentedControl value={channel} onChange={setChannel}
          data={[{ value: 'ALL', label: 'All' }, { value: 'SMS', label: 'SMS' }, { value: 'PUSH', label: 'Push' }]} />
        <TextInput placeholder="Recipient (phone or agent id)" value={recipient}
          onChange={(e) => setRecipient(e.currentTarget.value)} w={280} />
      </Group>
      <ProblemAlert problem={problem} />
      <Card withBorder radius="md">
        <Table.ScrollContainer minWidth={760}>
          <Table striped>
            <Table.Thead>
              <Table.Tr><Table.Th>When</Table.Th><Table.Th>Channel</Table.Th><Table.Th>Recipient</Table.Th>
                <Table.Th>Lang</Table.Th><Table.Th>Message</Table.Th><Table.Th>Txn</Table.Th></Table.Tr>
            </Table.Thead>
            <Table.Tbody>
              {(data ?? []).map((n) => (
                <Table.Tr key={`${n.event_id}-${n.channel}-${n.recipient}`}>
                  <Table.Td>{formatStamp(n.created_at)}</Table.Td>
                  <Table.Td><Badge variant="light" color={n.channel === 'SMS' ? 'blue' : 'grape'}>{n.channel}</Badge></Table.Td>
                  <Table.Td><Text size="xs" ff="monospace">{n.recipient}</Text></Table.Td>
                  <Table.Td>{n.language}</Table.Td>
                  <Table.Td><Text size="sm">{n.body}</Text></Table.Td>
                  <Table.Td><Text size="xs">{n.txn_reference ?? '—'}</Text></Table.Td>
                </Table.Tr>
              ))}
            </Table.Tbody>
          </Table>
        </Table.ScrollContainer>
      </Card>
    </Stack>
  );
}

function Alerts() {
  const { data, problem } = useLoad(() => notifications.alerts(100), [], 10_000);
  return (
    <Stack>
      <ProblemAlert problem={problem} />
      <Card withBorder radius="md">
        {data && data.length === 0 ? <Text size="sm" c="dimmed">No alerts.</Text> : (
          <Table.ScrollContainer minWidth={600}>
            <Table striped>
              <Table.Thead>
                <Table.Tr><Table.Th>When</Table.Th><Table.Th>Alert</Table.Th><Table.Th>Agent</Table.Th>
                  <Table.Th ta="right">Balance</Table.Th><Table.Th ta="right">Threshold</Table.Th></Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {(data ?? []).map((a) => (
                  <Table.Tr key={a.event_id}>
                    <Table.Td>{formatStamp(a.created_at)}</Table.Td>
                    <Table.Td><Badge color="orange" variant="light">{a.alert_type}</Badge></Table.Td>
                    <Table.Td><Text size="xs" ff="monospace">{a.agent_id}</Text></Table.Td>
                    <Table.Td ta="right">{formatPaise(a.balance_paise)}</Table.Td>
                    <Table.Td ta="right">{formatPaise(a.threshold_paise)}</Table.Td>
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
