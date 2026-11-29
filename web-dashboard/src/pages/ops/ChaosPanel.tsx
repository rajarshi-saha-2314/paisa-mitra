import { Button, Card, Group, NumberInput, SimpleGrid, Slider, Stack, Text, Title } from '@mantine/core';
import { notifications as toast } from '@mantine/notifications';
import { useEffect, useState } from 'react';
import { chaos as chaosApi } from '../../api/endpoints';
import { describe, toProblem } from '../../api/problem';
import type { Chaos, ReportConfig } from '../../api/types';
import { ProblemAlert } from '../../components/ProblemAlert';
import { useLoad } from '../../hooks/useLoad';

const PRESETS: Record<string, Chaos> = {
  Calm: { latencyMs: 0, failureRate: 0, unavailableRate: 0, timeoutRate: 0, slowResponseMs: 8_000, pendingMs: 15_000 },
  'Rejecting biller': { latencyMs: 0, failureRate: 1, unavailableRate: 0, timeoutRate: 0, slowResponseMs: 8_000, pendingMs: 15_000 },
  'Outage (503s)': { latencyMs: 0, failureRate: 0, unavailableRate: 1, timeoutRate: 0, slowResponseMs: 8_000, pendingMs: 15_000 },
  'Timeouts → UNKNOWN': { latencyMs: 0, failureRate: 0, unavailableRate: 0, timeoutRate: 1, slowResponseMs: 8_000, pendingMs: 15_000 },
  Flaky: { latencyMs: 300, failureRate: 0.2, unavailableRate: 0.2, timeoutRate: 0.2, slowResponseMs: 8_000, pendingMs: 15_000 },
};

const RATES: { key: 'failureRate' | 'unavailableRate' | 'timeoutRate'; label: string; help: string }[] = [
  { key: 'failureRate', label: 'Reject rate', help: 'Biller definitively rejects → FAILED, money returned' },
  { key: 'unavailableRate', label: 'Unavailable (503) rate', help: 'Never reached → retried with backoff, then DLQ' },
  { key: 'timeoutRate', label: 'Timeout rate', help: 'Biller takes the money but answers late → UNKNOWN → poller' },
];

const pct = (v: number) => `${Math.round(v * 100)}%`;

export function ChaosPanel() {
  const chaos = useLoad(chaosApi.get, []);
  const report = useLoad(chaosApi.getReport, []);
  const [c, setC] = useState<Chaos | null>(null);
  const [r, setR] = useState<ReportConfig | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => { if (chaos.data) setC(chaos.data); }, [chaos.data]);
  useEffect(() => { if (report.data) setR(report.data); }, [report.data]);

  const save = async (what: 'biller' | 'report', next?: Chaos) => {
    setSaving(true);
    try {
      if (what === 'biller') {
        const saved = await chaosApi.set(next ?? c!);
        setC(saved);
      } else {
        setR(await chaosApi.setReport(r!));
      }
      toast.show({ color: 'teal', title: 'Applied', message: 'mock-billers picks this up on the next request.' });
    } catch (e) {
      toast.show({ color: 'red', title: 'Not applied', message: describe(toProblem(e)) });
    } finally {
      setSaving(false);
    }
  };

  return (
    <Stack>
      <Title order={3}>Chaos panel</Title>
      <Text size="sm" c="dimmed">
        Demo only: makes the mock billers misbehave so you can watch retries, the circuit breaker, UNKNOWN resolution
        and reconciliation exceptions. Applies to all biller types immediately.
      </Text>
      <ProblemAlert problem={chaos.problem ?? report.problem} />

      {c && (
        <Card withBorder radius="md">
          <Stack>
            <Group gap="xs">
              {Object.entries(PRESETS).map(([name, preset]) => (
                <Button key={name} size="xs" variant="default" disabled={saving}
                  onClick={() => { setC(preset); void save('biller', preset); }}>{name}</Button>
              ))}
            </Group>
            {RATES.map(({ key, label, help }) => (
              <div key={key}>
                <Group justify="space-between"><Text size="sm" fw={500}>{label}</Text><Text size="sm">{pct(c[key])}</Text></Group>
                <Slider value={c[key]} onChange={(v) => setC({ ...c, [key]: v })} min={0} max={1} step={0.05}
                  label={pct} aria-label={label} />
                <Text size="xs" c="dimmed">{help}</Text>
              </div>
            ))}
            <SimpleGrid cols={{ base: 1, sm: 3 }}>
              <NumberInput label="Added latency (ms)" value={c.latencyMs} min={0} max={30_000} step={100}
                onChange={(v) => setC({ ...c, latencyMs: Number(v) || 0 })} />
              <NumberInput label="Late answer after (ms)" value={c.slowResponseMs} min={0} max={60_000} step={500}
                onChange={(v) => setC({ ...c, slowResponseMs: Number(v) || 0 })} />
              <NumberInput label="Status PENDING for (ms)" value={c.pendingMs} min={0} max={600_000} step={1_000}
                onChange={(v) => setC({ ...c, pendingMs: Number(v) || 0 })} />
            </SimpleGrid>
            <Button onClick={() => save('biller')} loading={saving} w="fit-content">Apply biller chaos</Button>
          </Stack>
        </Card>
      )}

      {r && (
        <Card withBorder radius="md">
          <Stack>
            <Title order={5}>End-of-day report mismatches</Title>
            <Text size="xs" c="dimmed">Injected into the billers&apos; daily settlement file that reconciliation reads.</Text>
            <div>
              <Group justify="space-between"><Text size="sm" fw={500}>Drop rate</Text><Text size="sm">{pct(r.dropRate)}</Text></Group>
              <Slider value={r.dropRate} onChange={(v) => setR({ ...r, dropRate: v })} min={0} max={1} step={0.05}
                label={pct} aria-label="Drop rate" />
              <Text size="xs" c="dimmed">Payments missing from the biller&apos;s file → MISSING_THEIRS</Text>
            </div>
            <div>
              <Group justify="space-between"><Text size="sm" fw={500}>Amount mismatch rate</Text><Text size="sm">{pct(r.amountMismatchRate)}</Text></Group>
              <Slider value={r.amountMismatchRate} onChange={(v) => setR({ ...r, amountMismatchRate: v })} min={0} max={1}
                step={0.05} label={pct} aria-label="Amount mismatch rate" />
              <Text size="xs" c="dimmed">Biller reports ₹1 more than we paid → AMOUNT_MISMATCH</Text>
            </div>
            <NumberInput label="Phantom payments per biller" value={r.phantomCount} min={0} max={20} w={240}
              description="Payments we never made → MISSING_OURS"
              onChange={(v) => setR({ ...r, phantomCount: Number(v) || 0 })} />
            <Button onClick={() => save('report')} loading={saving} w="fit-content">Apply report mismatches</Button>
          </Stack>
        </Card>
      )}
    </Stack>
  );
}
