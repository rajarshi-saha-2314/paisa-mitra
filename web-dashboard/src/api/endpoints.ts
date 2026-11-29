import { api } from './client';
import type {
  Biller,
  BillerPayment,
  Chaos,
  CommissionSummary,
  JobRun,
  MaskedCustomer,
  OpsAlert,
  Page,
  ReconException,
  ReportConfig,
  SentNotification,
  TokenResponse,
  Txn,
  TxnDetail,
} from './types';

const idem = (key: string) => ({ headers: { 'Idempotency-Key': key } });

export const auth = {
  login: (loginId: string, password: string) =>
    api.post<TokenResponse>('/api/v1/auth/login', { loginId, password }).then((r) => r.data),
  logout: (refreshToken: string) => api.post('/api/v1/auth/logout', { refreshToken }).then(() => undefined),
};

export const ledger = {
  float: () => api.get<{ balancePaise: number }>('/api/v1/ledger/agents/me/float').then((r) => r.data.balancePaise),
  commission: (limit = 50) =>
    api.get<CommissionSummary>('/api/v1/ledger/agents/me/commission', { params: { limit } }).then((r) => r.data),
  transactions: (page = 0, size = 20) =>
    api.get<Page<Txn>>('/api/v1/ledger/transactions', { params: { page, size } }).then((r) => r.data),
  transaction: (reference: string) =>
    api.get<TxnDetail>(`/api/v1/ledger/transactions/${encodeURIComponent(reference)}`).then((r) => r.data),
  cashIn: (body: { customerId: string; amountPaise: number }, key: string) =>
    api.post<Txn>('/api/v1/ledger/cash-ins', body, idem(key)).then((r) => r.data),
  cashOut: (body: { customerId: string; amountPaise: number }, key: string) =>
    api.post<Txn>('/api/v1/ledger/cash-outs', body, idem(key)).then((r) => r.data),
  confirmCashOut: (reference: string, body: { otp: string }, key: string) =>
    api.post<Txn>(`/api/v1/ledger/cash-outs/${encodeURIComponent(reference)}/confirm`, body, idem(key))
      .then((r) => r.data),
  payBill: (body: { billerCode: string; accountRef: string; amountPaise: number }, key: string) =>
    api.post<Txn>('/api/v1/ledger/bill-payments', body, idem(key)).then((r) => r.data),
};

export const customers = {
  lookup: (phone: string) =>
    api.get<MaskedCustomer>('/api/v1/customers', { params: { phone } }).then((r) => r.data),
};

export const billers = {
  list: () => api.get<Biller[]>('/api/v1/billers').then((r) => r.data),
  payments: (params: { status?: string; stuck?: boolean }) =>
    api.get<BillerPayment[]>('/api/v1/billers/payments', { params }).then((r) => r.data),
};

export const settlement = {
  exceptions: (status: 'OPEN' | 'RESOLVED', date?: string) =>
    api.get<ReconException[]>('/api/v1/settlement/recon-exceptions', { params: { status, date: date || undefined } })
      .then((r) => r.data),
  resolve: (id: string, note: string) =>
    api.post(`/api/v1/settlement/recon-exceptions/${id}/resolve`, { note }).then((r) => r.data),
  runRecon: (date: string) =>
    api.post<JobRun[]>('/api/v1/settlement/jobs/recon/run', null, { params: { date }, timeout: 65_000 })
      .then((r) => r.data),
  runSettlement: (date: string) =>
    api.post<JobRun>('/api/v1/settlement/jobs/settlement/run', null, { params: { date }, timeout: 65_000 })
      .then((r) => r.data),
  runPayout: (period: string) =>
    api.post<JobRun>('/api/v1/settlement/jobs/payout/run', null, { params: { period }, timeout: 65_000 })
      .then((r) => r.data),
};

export const notifications = {
  sent: (params: { channel?: string; recipient?: string; limit?: number }) =>
    api.get<SentNotification[]>('/api/v1/notifications', { params }).then((r) => r.data),
  alerts: (limit = 50) => api.get<OpsAlert[]>('/api/v1/notifications/alerts', { params: { limit } }).then((r) => r.data),
};

export const chaos = {
  get: () => api.get<Chaos>('/api/v1/ops/chaos').then((r) => r.data),
  set: (c: Chaos) => api.put<Chaos>('/api/v1/ops/chaos', c).then((r) => r.data),
  getReport: () => api.get<ReportConfig>('/api/v1/ops/report-config').then((r) => r.data),
  setReport: (c: ReportConfig) => api.put<ReportConfig>('/api/v1/ops/report-config', c).then((r) => r.data),
};
