import { Alert, Button, Card, Loader, Select, Stack, Text, TextInput, Timeline, Title } from '@mantine/core';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { billers, ledger } from '../../api/endpoints';
import { toProblem, type Problem } from '../../api/problem';
import { TERMINAL_STATES, type TxnDetail } from '../../api/types';
import { useIdempotentSubmit } from '../../api/useIdempotentSubmit';
import { AmountInput } from '../../components/AmountInput';
import { ProblemAlert } from '../../components/ProblemAlert';
import { StateBadge } from '../../components/StateBadge';
import { useLoad } from '../../hooks/useLoad';
import { formatStamp } from '../../lib/dates';
import { formatPaise, parseRupees } from '../../lib/money';

export const POLL_MS = 2_000;
/** After this long without a final answer, stop polling here; History keeps the truth. */
const GIVE_UP_MS = 5 * 60_000;

/** Bill pay is asynchronous: the POST answers 202 and we follow the transaction until it is final. */
export function BillPay({ pollMs = POLL_MS }: { pollMs?: number }) {
  const catalogue = useLoad(billers.list, []);
  const [billerCode, setBillerCode] = useState<string | null>(null);
  const [accountRef, setAccountRef] = useState('');
  const [amount, setAmount] = useState('');
  const [reference, setReference] = useState<string | null>(null);
  const [detail, setDetail] = useState<TxnDetail | null>(null);
  const [pollProblem, setPollProblem] = useState<Problem | null>(null);
  const [gaveUp, setGaveUp] = useState(false);
  const startedAt = useRef(0);
  const { submit, submitting, problem } = useIdempotentSubmit(ledger.payBill);
  const paise = parseRupees(amount);
  const state = detail?.transaction.state;
  const final = state !== undefined && TERMINAL_STATES.has(state);

  useEffect(() => {
    if (!reference || final || gaveUp) {
      return undefined;
    }
    let cancelled = false;
    const tick = async () => {
      try {
        const d = await ledger.transaction(reference);
        if (!cancelled) {
          setDetail(d);
          setPollProblem(null);
        }
      } catch (e) {
        if (!cancelled) {
          setPollProblem(toProblem(e));   // keep polling: a blip doesn't change what happened to the payment
        }
      }
      if (!cancelled && Date.now() - startedAt.current > GIVE_UP_MS) {
        setGaveUp(true);
      }
    };
    const id = setInterval(tick, pollMs);
    void tick();
    return () => {
      cancelled = true;
      clearInterval(id);
    };
  }, [reference, final, gaveUp, pollMs]);

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (!billerCode || paise === null) {
      return;
    }
    const txn = await submit({ billerCode, accountRef: accountRef.trim(), amountPaise: paise });
    if (txn) {
      startedAt.current = Date.now();
      setDetail({ transaction: txn, history: [] });
      setReference(txn.reference);
    }
  };

  const restart = () => {
    setReference(null);
    setDetail(null);
    setGaveUp(false);
    setAccountRef('');
    setAmount('');
  };

  const billerName = catalogue.data?.find((b) => b.code === billerCode)?.name ?? billerCode;

  return (
    <Stack maw={560}>
      <Title order={3}>Bill pay</Title>
      {!reference ? (
        <Card withBorder radius="md">
          <form onSubmit={onSubmit}>
            <Stack>
              <ProblemAlert problem={catalogue.problem} />
              <Select label="Biller" placeholder="Choose biller" value={billerCode} onChange={setBillerCode}
                data={(catalogue.data ?? []).map((b) => ({ value: b.code, label: `${b.name} · ${b.type}` }))}
                searchable required disabled={submitting} />
              <TextInput label="Consumer / mobile / subscriber number" value={accountRef}
                onChange={(e) => setAccountRef(e.currentTarget.value.replace(/\s/g, ''))} required disabled={submitting} />
              <AmountInput value={amount} onChange={setAmount} disabled={submitting} />
              <ProblemAlert problem={problem} />
              <Button type="submit" loading={submitting}
                disabled={!billerCode || paise === null || accountRef.trim() === ''}>
                {problem ? 'Retry payment (safe)' : 'Pay bill'}
              </Button>
            </Stack>
          </form>
        </Card>
      ) : (
        <Card withBorder radius="md">
          <Stack>
            <Text>
              {formatPaise(detail?.transaction.amountPaise ?? 0)} to <b>{billerName}</b> for {detail?.transaction.accountRef}
            </Text>
            <Text size="sm" c="dimmed">Reference {reference}</Text>
            <div>{state && <StateBadge state={state} />} {!final && !gaveUp && <Loader size="xs" ml="xs" />}</div>
            <Outcome state={state} gaveUp={gaveUp} />
            <ProblemAlert problem={pollProblem} title="Lost contact; still checking" />
            {(detail?.history.length ?? 0) > 0 && (
              <Timeline active={detail!.history.length - 1} bulletSize={14} lineWidth={2}>
                {detail!.history.map((h) => (
                  <Timeline.Item key={`${h.to}-${h.at}`} title={h.to.replace(/_/g, ' ')}>
                    <Text size="xs" c="dimmed">{formatStamp(h.at)}{h.reason ? ` · ${h.reason}` : ''}</Text>
                  </Timeline.Item>
                ))}
              </Timeline>
            )}
            {(final || gaveUp) && <Button variant="light" onClick={restart}>New bill payment</Button>}
          </Stack>
        </Card>
      )}
    </Stack>
  );
}

function Outcome({ state, gaveUp }: { state: string | undefined; gaveUp: boolean }) {
  switch (state) {
    case 'COMPLETED':
      return <Alert color="teal" title="Paid" role="status">The biller confirmed the payment. Give the customer the receipt.</Alert>;
    case 'REVERSED':
    case 'FAILED':
      return (
        <Alert color="red" title="Not paid" role="status">
          The biller rejected the payment. The amount is back in your float; refund the customer.
        </Alert>
      );
    case 'UNKNOWN':
      return (
        <Alert color="orange" title="Waiting for the biller" role="status">
          The biller hasn&apos;t confirmed yet. The money is held safely and we are checking with the biller
          automatically. <b>Do not pay again.</b>{gaveUp ? ' Check History later for the final result.' : ''}
        </Alert>
      );
    default:
      return gaveUp
        ? <Alert color="gray">Still processing. Check History for the final result.</Alert>
        : <Text size="sm" c="dimmed">Sending to biller…</Text>;
  }
}
