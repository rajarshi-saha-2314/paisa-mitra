import { Badge, Button, Card, Group, Modal, SegmentedControl, Stack, Table, Text, Textarea, TextInput, Title } from '@mantine/core';
import { notifications as toast } from '@mantine/notifications';
import { useState } from 'react';
import { settlement } from '../../api/endpoints';
import { describe, toProblem } from '../../api/problem';
import type { JobRun, ReconException } from '../../api/types';
import { ProblemAlert } from '../../components/ProblemAlert';
import { StateBadge } from '../../components/StateBadge';
import { useLoad } from '../../hooks/useLoad';
import { formatStamp, monthIst, todayIst } from '../../lib/dates';
import { formatPaise } from '../../lib/money';

const TYPE_HELP: Record<ReconException['type'], string> = {
  MISSING_THEIRS: 'We charged it; the biller has no record',
  MISSING_OURS: 'Biller reports a payment we never made',
  AMOUNT_MISMATCH: 'Both have it, amounts differ',
};

const amount = (p: number | null) => (p === null ? '—' : formatPaise(p));

export function ReconExceptions() {
  const [date, setDate] = useState(todayIst());
  const [period, setPeriod] = useState(monthIst());
  const [status, setStatus] = useState<'OPEN' | 'RESOLVED'>('OPEN');
  const [running, setRunning] = useState<string | null>(null);
  const [resolving, setResolving] = useState<ReconException | null>(null);
  const { data, problem, reload } = useLoad(() => settlement.exceptions(status, date), [status, date]);

  const run = async (name: string, job: () => Promise<JobRun | JobRun[]>) => {
    setRunning(name);
    try {
      const runs = await job();
      const list = Array.isArray(runs) ? runs : [runs];
      const failed = list.filter((r) => r.status !== 'COMPLETED');
      toast.show({
        color: failed.length ? 'red' : 'teal',
        title: `${name}: ${failed.length ? 'problems' : 'done'}`,
        message: list.map((r) => `${r.params} → ${r.status}`).join('\n') || 'Nothing to run',
      });
      await reload();
    } catch (e) {
      toast.show({ color: 'red', title: `${name} failed`, message: describe(toProblem(e)) });
    } finally {
      setRunning(null);
    }
  };

  return (
    <Stack>
      <Title order={3}>Reconciliation &amp; settlement</Title>
      <Card withBorder radius="md">
        <Stack gap="sm">
          <Text size="sm" c="dimmed">
            Nightly jobs run automatically (recon 01:00, settlement 03:00, payout on the 1st, IST). Run them by hand
            for a demo; reruns are safe and never pay twice.
          </Text>
          <Group align="flex-end">
            <TextInput type="date" label="Business date" value={date} onChange={(e) => setDate(e.currentTarget.value)} />
            <Button loading={running === 'Reconcile'} disabled={running !== null}
              onClick={() => run('Reconcile', () => settlement.runRecon(date))}>Run reconciliation</Button>
            <Button variant="light" loading={running === 'Settle'} disabled={running !== null}
              onClick={() => run('Settle', () => settlement.runSettlement(date))}>Settle matched</Button>
          </Group>
          <Group align="flex-end">
            <TextInput type="month" label="Payout period" value={period} onChange={(e) => setPeriod(e.currentTarget.value)} />
            <Button variant="light" loading={running === 'Payout'} disabled={running !== null}
              onClick={() => run('Payout', () => settlement.runPayout(period))}>Pay commissions</Button>
          </Group>
        </Stack>
      </Card>

      <Group justify="space-between">
        <Title order={5}>Exceptions for {date}</Title>
        <SegmentedControl value={status} onChange={(v) => setStatus(v as 'OPEN' | 'RESOLVED')}
          data={[{ value: 'OPEN', label: 'Open' }, { value: 'RESOLVED', label: 'Resolved' }]} />
      </Group>
      <ProblemAlert problem={problem} />
      <Card withBorder radius="md">
        {data && data.length === 0 ? <Text size="sm" c="dimmed">No {status.toLowerCase()} exceptions for this date.</Text> : (
          <Table.ScrollContainer minWidth={760}>
            <Table striped>
              <Table.Thead>
                <Table.Tr><Table.Th>Biller</Table.Th><Table.Th>Reference</Table.Th><Table.Th>Type</Table.Th>
                  <Table.Th ta="right">Ours</Table.Th><Table.Th ta="right">Theirs</Table.Th><Table.Th>Status</Table.Th>
                  <Table.Th /></Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {(data ?? []).map((x) => (
                  <Table.Tr key={x.id}>
                    <Table.Td>{x.biller_code}</Table.Td>
                    <Table.Td>{x.reference}</Table.Td>
                    <Table.Td>
                      <Badge variant="light" color={x.type === 'AMOUNT_MISMATCH' ? 'yellow' : 'orange'}>
                        {x.type.replace(/_/g, ' ')}
                      </Badge>
                      <Text size="xs" c="dimmed">{TYPE_HELP[x.type]}</Text>
                    </Table.Td>
                    <Table.Td ta="right">{amount(x.our_amount_paise)}</Table.Td>
                    <Table.Td ta="right">{amount(x.their_amount_paise)}</Table.Td>
                    <Table.Td>
                      <StateBadge state={x.status} />
                      {x.resolution_note && <Text size="xs" c="dimmed">{x.resolution_note}</Text>}
                      {x.resolved_at && <Text size="xs" c="dimmed">{formatStamp(x.resolved_at)}</Text>}
                    </Table.Td>
                    <Table.Td>
                      {x.status === 'OPEN' && <Button size="xs" variant="light" onClick={() => setResolving(x)}>Resolve</Button>}
                    </Table.Td>
                  </Table.Tr>
                ))}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        )}
      </Card>
      <ResolveModal item={resolving} onClose={() => setResolving(null)} onResolved={reload} />
    </Stack>
  );
}

function ResolveModal({ item, onClose, onResolved }: {
  item: ReconException | null;
  onClose: () => void;
  onResolved: () => Promise<void>;
}) {
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<ReturnType<typeof toProblem> | null>(null);

  const save = async () => {
    if (!item) {
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      await settlement.resolve(item.id, note.trim());
      setNote('');
      onClose();
      await onResolved();
    } catch (e) {
      setProblem(toProblem(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal opened={item !== null} onClose={onClose} title={`Resolve ${item?.reference ?? ''}`}>
      <Stack>
        <Text size="sm">{item && TYPE_HELP[item.type]}. Record what was done (e.g. biller confirmed, refund raised).</Text>
        <Textarea label="Resolution note" value={note} onChange={(e) => setNote(e.currentTarget.value)} maxLength={500}
          autosize minRows={3} required />
        <ProblemAlert problem={problem} />
        <Button onClick={save} loading={busy} disabled={note.trim() === ''}>Mark resolved</Button>
      </Stack>
    </Modal>
  );
}
