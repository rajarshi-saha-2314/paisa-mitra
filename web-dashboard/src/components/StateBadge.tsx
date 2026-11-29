import { Badge } from '@mantine/core';
import type { TxnState } from '../api/types';

const COLORS: Record<string, string> = {
  INITIATED: 'gray',
  AWAITING_OTP: 'yellow',
  FUNDS_BLOCKED: 'blue',
  SENT_TO_BILLER: 'blue',
  UNKNOWN: 'orange',
  COMPLETED: 'teal',
  SUCCESS: 'teal',
  FAILED: 'red',
  REVERSED: 'grape',
  PENDING: 'gray',
  DISPATCHED: 'blue',
  OPEN: 'orange',
  RESOLVED: 'teal',
};

export function StateBadge({ state }: { state: TxnState | string }) {
  return (
    <Badge color={COLORS[state] ?? 'gray'} variant="light" radius="sm">
      {state.replace(/_/g, ' ')}
    </Badge>
  );
}
