import { Badge, Button, Card, Group, Stack, Text, TextInput } from '@mantine/core';
import { useState, type FormEvent } from 'react';
import { customers } from '../api/endpoints';
import { toProblem, type Problem } from '../api/problem';
import type { MaskedCustomer } from '../api/types';
import { ProblemAlert } from './ProblemAlert';

/** Counter lookup by phone. The API only ever returns masked fields (and is rate-limited per agent). */
export function CustomerLookup({ customer, onChange, disabled }: {
  customer: MaskedCustomer | null;
  onChange: (c: MaskedCustomer | null) => void;
  disabled?: boolean;
}) {
  const [phone, setPhone] = useState('+91');
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<Problem | null>(null);

  const find = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setProblem(null);
    onChange(null);
    try {
      onChange(await customers.lookup(phone.trim()));
    } catch (err) {
      setProblem(toProblem(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Stack gap="xs">
      <form onSubmit={find}>
        <Group align="flex-end" gap="xs">
          <TextInput label="Customer phone" value={phone} onChange={(e) => setPhone(e.currentTarget.value)}
            placeholder="+919812345678" disabled={disabled} style={{ flex: 1 }} required />
          <Button type="submit" variant="light" loading={busy} disabled={disabled}>Find</Button>
        </Group>
      </form>
      <ProblemAlert problem={problem} />
      {customer && (
        <Card withBorder padding="sm" radius="md" data-testid="customer-card">
          <Group justify="space-between">
            <div>
              <Text fw={600}>{customer.maskedName}</Text>
              <Text size="sm" c="dimmed">{customer.maskedPhone}</Text>
            </div>
            <Group gap={6}>
              <Badge color={customer.kycTier === 'FULL_KYC' ? 'teal' : 'yellow'} variant="light">
                {customer.kycTier.replace('_', ' ')}
              </Badge>
              {customer.status !== 'ACTIVE' && <Badge color="red">{customer.status}</Badge>}
            </Group>
          </Group>
        </Card>
      )}
    </Stack>
  );
}
