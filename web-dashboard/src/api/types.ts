/** Wire types for the api-gateway. All amounts are integer paise. */

export type Role = 'AGENT' | 'CUSTOMER' | 'OPS' | 'ADMIN';

export interface UserSummary {
  id: string;
  role: Role;
  fullName: string;
}

export interface TokenResponse {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  refreshToken: string;
  refreshExpiresIn: number;
  user: UserSummary;
}

export type TxnType = 'FLOAT_TOPUP' | 'CASH_IN' | 'CASH_OUT' | 'BILL_PAY' | 'SETTLEMENT' | 'COMMISSION_PAYOUT';

export type TxnState =
  | 'INITIATED'
  | 'AWAITING_OTP'
  | 'FUNDS_BLOCKED'
  | 'SENT_TO_BILLER'
  | 'UNKNOWN'
  | 'COMPLETED'
  | 'FAILED'
  | 'REVERSED';

export const TERMINAL_STATES: ReadonlySet<TxnState> = new Set(['COMPLETED', 'FAILED', 'REVERSED']);

export interface Txn {
  reference: string;
  type: TxnType;
  state: TxnState;
  amountPaise: number;
  agentId: string | null;
  customerId: string | null;
  billerCode: string | null;
  accountRef: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface StateChange {
  from: TxnState | null;
  to: TxnState;
  reason: string | null;
  at: string;
}

export interface TxnDetail {
  transaction: Txn;
  history: StateChange[];
}

export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  totalItems: number;
}

export interface MaskedCustomer {
  id: string;
  maskedName: string;
  maskedPhone: string;
  kycTier: 'MIN_KYC' | 'FULL_KYC';
  maskedAadhaar: string | null;
  status: string;
}

export interface Biller {
  code: string;
  name: string;
  type: 'ELECTRICITY' | 'DTH' | 'RECHARGE';
  active: boolean;
}

export interface CommissionEntry {
  reference: string;
  type: TxnType;
  billerCode: string | null;
  amountPaise: number;
  at: string;
}

export interface CommissionSummary {
  accruedPaise: number;
  earnedThisMonthPaise: number;
  recent: CommissionEntry[];
}

export type BillerPaymentStatus = 'PENDING' | 'DISPATCHED' | 'SUCCESS' | 'FAILED' | 'UNKNOWN';

export interface BillerPayment {
  txnId: string;
  reference: string;
  billerCode: string;
  amountPaise: number;
  status: string;
  billerTxnId: string | null;
  failureReason: string | null;
  attempts: number;
  pollCount: number;
  stuck: boolean;
  nextPollAt: string | null;
  createdAt: string;
}

/** settlement-service returns database rows, hence snake_case. */
export interface ReconException {
  id: string;
  biller_code: string;
  business_date: string;
  reference: string;
  type: 'MISSING_OURS' | 'MISSING_THEIRS' | 'AMOUNT_MISMATCH';
  our_amount_paise: number | null;
  their_amount_paise: number | null;
  status: 'OPEN' | 'RESOLVED';
  resolution_note: string | null;
  created_at: string;
  resolved_at: string | null;
}

export interface JobRun {
  job: string;
  params: string;
  executionId: number;
  status: string;
  exitDescription: string | null;
}

export interface SentNotification {
  event_id: string;
  channel: 'SMS' | 'PUSH';
  recipient: string;
  language: string;
  body: string;
  txn_reference: string | null;
  created_at: string;
}

export interface OpsAlert {
  event_id: string;
  alert_type: string;
  agent_id: string;
  balance_paise: number;
  threshold_paise: number;
  txn_id: string | null;
  created_at: string;
}

export interface Chaos {
  latencyMs: number;
  failureRate: number;
  unavailableRate: number;
  timeoutRate: number;
  slowResponseMs: number;
  pendingMs: number;
}

export interface ReportConfig {
  dropRate: number;
  phantomCount: number;
  amountMismatchRate: number;
}
