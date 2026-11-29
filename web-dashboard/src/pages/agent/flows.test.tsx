import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { AxiosError, AxiosHeaders } from 'axios';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { billers, customers, ledger } from '../../api/endpoints';
import type { Txn, TxnDetail, TxnState } from '../../api/types';
import { renderPage } from '../../test/render';
import { BillPay } from './BillPay';
import { CashOut } from './CashOut';

vi.mock('../../api/endpoints', () => ({
  ledger: { cashOut: vi.fn(), confirmCashOut: vi.fn(), payBill: vi.fn(), transaction: vi.fn() },
  customers: { lookup: vi.fn() },
  billers: { list: vi.fn() },
}));

const txn = (state: TxnState, extra: Partial<Txn> = {}): Txn => ({
  reference: 'TXN-20261129-000042', type: 'BILL_PAY', state, amountPaise: 199_900, agentId: 'a', customerId: null,
  billerCode: 'BSES_DELHI', accountRef: '1234567890', createdAt: '2026-11-29T10:00:00Z', updatedAt: '2026-11-29T10:00:00Z',
  ...extra,
});

const detail = (state: TxnState, path: TxnState[]): TxnDetail => ({
  transaction: txn(state),
  history: path.map((to, i) => ({ from: i ? path[i - 1] : null, to, reason: null, at: `2026-11-29T10:00:0${i}Z` })),
});

function problem(status: number, code: string) {
  const headers = new AxiosHeaders();
  return new AxiosError('fail', 'ERR', undefined, undefined, { status, statusText: '', data: { code }, headers, config: { headers } });
}

beforeEach(() => {
  vi.mocked(customers.lookup).mockResolvedValue({
    id: 'c-1', maskedName: 'R**** K****', maskedPhone: '+91******5678', kycTier: 'FULL_KYC', maskedAadhaar: 'XXXX-1234', status: 'ACTIVE',
  });
  vi.mocked(billers.list).mockResolvedValue([{ code: 'BSES_DELHI', name: 'BSES Delhi', type: 'ELECTRICITY', active: true }]);
});

describe('Cash-out', () => {
  it('asks for the customer OTP before cash is handed over, and handles a wrong OTP', async () => {
    const user = userEvent.setup();
    vi.mocked(ledger.cashOut).mockResolvedValue(txn('AWAITING_OTP', { type: 'CASH_OUT', amountPaise: 50_000 }));
    vi.mocked(ledger.confirmCashOut)
      .mockRejectedValueOnce(problem(422, 'OTP_INVALID'))
      .mockResolvedValueOnce(txn('COMPLETED', { type: 'CASH_OUT', amountPaise: 50_000 }));
    renderPage(<CashOut />);

    await user.click(screen.getByRole('button', { name: 'Find' }));
    expect(await screen.findByTestId('customer-card')).toHaveTextContent('R**** K****');
    await user.type(screen.getByLabelText(/Amount/), '500');
    await user.click(screen.getByRole('button', { name: /Send OTP/ }));

    expect(await screen.findByText(/Do not hand over cash yet/)).toBeInTheDocument();
    expect(ledger.cashOut).toHaveBeenCalledWith({ customerId: 'c-1', amountPaise: 50_000 }, expect.any(String));

    const typeOtp = async (otp: string) => {
      const boxes = screen.getAllByRole('textbox').filter((el) => el.getAttribute('inputmode') === 'numeric');
      await user.click(boxes[0]);
      await user.keyboard(otp);
    };
    await typeOtp('111111');
    await user.click(screen.getByRole('button', { name: 'Confirm withdrawal' }));
    expect(await screen.findByText(/Wrong OTP/)).toBeInTheDocument();

    await typeOtp('123456');
    await user.click(screen.getByRole('button', { name: 'Confirm withdrawal' }));
    expect(await screen.findByText(/Withdrawal approved/)).toBeInTheDocument();
    expect(vi.mocked(ledger.confirmCashOut).mock.calls[1][1]).toEqual({ otp: '123456' });
    // A rejected OTP is definitive, so the corrected attempt is a new logical request with a new key.
    expect(vi.mocked(ledger.confirmCashOut).mock.calls[0][2]).not.toBe(vi.mocked(ledger.confirmCashOut).mock.calls[1][2]);
  });
});

describe('Bill pay live status', () => {
  async function pay() {
    const user = userEvent.setup();
    renderPage(<BillPay pollMs={20} />);
    await user.click(await screen.findByRole('combobox', { name: /^Biller/ }));
    await user.click(await screen.findByRole('option', { name: /BSES Delhi/ }));
    await user.type(screen.getByLabelText(/Consumer/), '1234567890');
    await user.type(screen.getByLabelText(/Amount/), '1999');
    await user.click(screen.getByRole('button', { name: 'Pay bill' }));
  }

  it('follows UNKNOWN until the poller resolves it, and tells the agent not to pay again meanwhile', async () => {
    vi.mocked(ledger.payBill).mockResolvedValue(txn('FUNDS_BLOCKED'));
    let calls = 0;
    vi.mocked(ledger.transaction).mockImplementation(async () => {
      calls++;
      if (calls < 3) return detail('UNKNOWN', ['INITIATED', 'FUNDS_BLOCKED', 'SENT_TO_BILLER', 'UNKNOWN']);
      return detail('COMPLETED', ['INITIATED', 'FUNDS_BLOCKED', 'SENT_TO_BILLER', 'UNKNOWN', 'COMPLETED']);
    });

    await pay();

    expect(await screen.findByText(/Do not pay again/)).toBeInTheDocument();
    expect(await screen.findByText('The biller confirmed the payment. Give the customer the receipt.')).toBeInTheDocument();
    const settled = calls;
    await new Promise((r) => setTimeout(r, 100));
    expect(calls).toBe(settled);   // polling stops once the state is final
    expect(ledger.payBill).toHaveBeenCalledWith(
      { billerCode: 'BSES_DELHI', accountRef: '1234567890', amountPaise: 199_900 }, expect.any(String));
  });

  it('shows a reversal as not paid with the money back in float', async () => {
    vi.mocked(ledger.payBill).mockResolvedValue(txn('FUNDS_BLOCKED'));
    vi.mocked(ledger.transaction).mockResolvedValue(detail('REVERSED', ['INITIATED', 'FUNDS_BLOCKED', 'SENT_TO_BILLER', 'REVERSED']));
    await pay();
    await waitFor(() => expect(screen.getByText(/back in your float/)).toBeInTheDocument());
  });
});
