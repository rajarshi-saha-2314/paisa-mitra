export type Language = 'EN' | 'HI';

export interface UserSummary {
  id: string;
  role: 'CUSTOMER' | 'AGENT' | 'OPS' | 'ADMIN';
  fullName: string;
}

export interface TokenResponse {
  accessToken: string;
  expiresIn: number;
  refreshToken: string;
  refreshExpiresIn: number;
  user: UserSummary;
}

export type TxnState =
  | 'INITIATED' | 'AWAITING_OTP' | 'FUNDS_BLOCKED' | 'SENT_TO_BILLER' | 'UNKNOWN' | 'COMPLETED' | 'FAILED' | 'REVERSED';

export type TxnType = 'CASH_IN' | 'CASH_OUT' | 'BILL_PAY' | 'FLOAT_TOPUP' | 'SETTLEMENT' | 'COMMISSION_PAYOUT';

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

export interface TxnDetail {
  transaction: Txn;
  history: { from: TxnState | null; to: TxnState; reason: string | null; at: string }[];
}

export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  totalItems: number;
}

export interface Wallet {
  balancePaise: number;
  kycTier: 'MIN_KYC' | 'FULL_KYC';
}

export interface Preferences {
  preferredLanguage: Language;
}
