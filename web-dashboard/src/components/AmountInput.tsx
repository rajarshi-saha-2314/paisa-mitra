import { TextInput } from '@mantine/core';
import { formatPaise, parseRupees } from '../lib/money';

interface Props {
  value: string;
  onChange: (value: string) => void;
  label?: string;
  disabled?: boolean;
}

/** Rupee text input; the parent converts with parseRupees (string math, no floats). */
export function AmountInput({ value, onChange, label = 'Amount (₹)', disabled }: Props) {
  const paise = parseRupees(value);
  const error = value.trim() !== '' && paise === null ? 'Enter a positive amount, up to 2 decimals' : undefined;
  return (
    <TextInput
      label={label}
      placeholder="e.g. 500 or 1,250.50"
      inputMode="decimal"
      leftSection="₹"
      value={value}
      onChange={(e) => onChange(e.currentTarget.value)}
      error={error}
      description={paise !== null ? `= ${formatPaise(paise)} (${paise} paise)` : undefined}
      disabled={disabled}
      required
    />
  );
}
