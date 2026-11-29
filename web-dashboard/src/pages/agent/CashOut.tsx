import { Alert, Button, Card, Group, PinInput, Stack, Stepper, Text, Title } from '@mantine/core';
import { useState, type FormEvent } from 'react';
import { ledger } from '../../api/endpoints';
import type { MaskedCustomer, Txn } from '../../api/types';
import { useIdempotentSubmit } from '../../api/useIdempotentSubmit';
import { AmountInput } from '../../components/AmountInput';
import { CustomerLookup } from '../../components/CustomerLookup';
import { ProblemAlert } from '../../components/ProblemAlert';
import { formatPaise, parseRupees } from '../../lib/money';

/** OTP failures after which this cash-out can't continue; the agent must start a new one. */
const FATAL_OTP = new Set(['OTP_EXPIRED', 'OTP_ATTEMPTS_EXCEEDED', 'OTP_NOT_FOUND', 'OTP_ALREADY_USED', 'TXN_INVALID_STATE']);

export function CashOut() {
  const [customer, setCustomer] = useState<MaskedCustomer | null>(null);
  const [amount, setAmount] = useState('');
  const [pending, setPending] = useState<Txn | null>(null);
  const [otp, setOtp] = useState('');
  const [done, setDone] = useState<Txn | null>(null);
  const start = useIdempotentSubmit(ledger.cashOut);
  const confirm = useIdempotentSubmit(
    (body: { reference: string; otp: string }, key: string) => ledger.confirmCashOut(body.reference, { otp: body.otp }, key),
  );
  const paise = parseRupees(amount);
  const step = done ? 2 : pending ? 1 : 0;
  const fatal = confirm.problem !== null && FATAL_OTP.has(confirm.problem.code);

  const onStart = async (e: FormEvent) => {
    e.preventDefault();
    if (!customer || paise === null) {
      return;
    }
    const txn = await start.submit({ customerId: customer.id, amountPaise: paise });
    if (txn) {
      setPending(txn);
    }
  };

  const onConfirm = async (e: FormEvent) => {
    e.preventDefault();
    if (!pending || otp.length !== 6) {
      return;
    }
    const txn = await confirm.submit({ reference: pending.reference, otp });
    if (txn) {
      setDone(txn);
    } else {
      setOtp('');
    }
  };

  const restart = () => {
    setPending(null);
    setDone(null);
    setOtp('');
    setAmount('');
    setCustomer(null);
    start.reset();
    confirm.reset();
  };

  return (
    <Stack maw={560}>
      <Title order={3}>Cash-out</Title>
      <Stepper active={step} size="sm">
        <Stepper.Step label="Request" description="Customer & amount" />
        <Stepper.Step label="Consent" description="Customer's OTP" />
        <Stepper.Step label="Pay cash" description="Hand over" />
      </Stepper>

      {step === 0 && (
        <Card withBorder radius="md">
          <Stack>
            <CustomerLookup customer={customer} onChange={setCustomer} disabled={start.submitting} />
            <form onSubmit={onStart}>
              <Stack>
                <AmountInput value={amount} onChange={setAmount} disabled={start.submitting || !customer} />
                <ProblemAlert problem={start.problem} />
                <Button type="submit" loading={start.submitting} disabled={!customer || paise === null}>
                  Send OTP to customer
                </Button>
              </Stack>
            </form>
          </Stack>
        </Card>
      )}

      {step === 1 && pending && (
        <Card withBorder radius="md">
          <form onSubmit={onConfirm}>
            <Stack>
              <Text>
                An OTP for <b>{formatPaise(pending.amountPaise)}</b> was sent to {customer?.maskedPhone}. Ask the customer
                to read it out. <b>Do not hand over cash yet.</b>
              </Text>
              <Text size="xs" c="dimmed">Reference {pending.reference}</Text>
              <Group justify="center">
                <PinInput length={6} type="number" oneTimeCode value={otp} onChange={setOtp} aria-label="OTP"
                  disabled={confirm.submitting || fatal} />
              </Group>
              <ProblemAlert problem={confirm.problem} />
              {fatal ? (
                <Button variant="light" onClick={restart}>Start a new cash-out</Button>
              ) : (
                <Button type="submit" loading={confirm.submitting} disabled={otp.length !== 6}>Confirm withdrawal</Button>
              )}
            </Stack>
          </form>
        </Card>
      )}

      {step === 2 && done && (
        <Alert color="teal" title="Withdrawal approved" role="status">
          <Text>Hand <b>{formatPaise(done.amountPaise)}</b> in cash to the customer. Your float was credited.</Text>
          <Text size="sm">Reference <b>{done.reference}</b> · state {done.state}</Text>
          <Button mt="sm" variant="light" onClick={restart}>New cash-out</Button>
        </Alert>
      )}
    </Stack>
  );
}
