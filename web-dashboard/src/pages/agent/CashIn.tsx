import { Alert, Button, Card, Stack, Text, Title } from '@mantine/core';
import { useState, type FormEvent } from 'react';
import { ledger } from '../../api/endpoints';
import type { MaskedCustomer, Txn } from '../../api/types';
import { useIdempotentSubmit } from '../../api/useIdempotentSubmit';
import { AmountInput } from '../../components/AmountInput';
import { CustomerLookup } from '../../components/CustomerLookup';
import { ProblemAlert } from '../../components/ProblemAlert';
import { formatPaise, parseRupees } from '../../lib/money';

export function CashIn() {
  const [customer, setCustomer] = useState<MaskedCustomer | null>(null);
  const [amount, setAmount] = useState('');
  const [done, setDone] = useState<Txn | null>(null);
  const { submit, submitting, problem, attempt } = useIdempotentSubmit(ledger.cashIn);
  const paise = parseRupees(amount);

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (!customer || paise === null) {
      return;
    }
    const txn = await submit({ customerId: customer.id, amountPaise: paise });
    if (txn) {
      setDone(txn);
    }
  };

  const again = () => {
    setDone(null);
    setAmount('');
    setCustomer(null);
  };

  return (
    <Stack maw={520}>
      <Title order={3}>Cash-in</Title>
      <Text size="sm" c="dimmed">Customer hands you cash; it moves from your float into their wallet.</Text>
      {done ? (
        <Alert color="teal" title="Deposit complete" role="status">
          <Text>{formatPaise(done.amountPaise)} credited to {customer?.maskedName}.</Text>
          <Text size="sm">Reference <b>{done.reference}</b> · state {done.state}</Text>
          <Button mt="sm" variant="light" onClick={again}>New cash-in</Button>
        </Alert>
      ) : (
        <Card withBorder radius="md">
          <Stack>
            <CustomerLookup customer={customer} onChange={setCustomer} disabled={submitting} />
            <form onSubmit={onSubmit}>
              <Stack>
                <AmountInput value={amount} onChange={setAmount} disabled={submitting || !customer} />
                <ProblemAlert problem={problem} />
                <Button type="submit" loading={submitting} disabled={!customer || paise === null}>
                  {problem ? 'Retry deposit (safe)' : 'Deposit'}
                </Button>
                {submitting && attempt > 0 && <Text size="xs" c="dimmed">Retrying with the same request id…</Text>}
              </Stack>
            </form>
          </Stack>
        </Card>
      )}
    </Stack>
  );
}
