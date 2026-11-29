import { request } from './client';
import type { Language, Page, Preferences, TokenResponse, Txn, TxnDetail, Wallet } from './types';

export const api = {
  login: (phone: string, mpin: string) =>
    request<TokenResponse>('/api/v1/auth/customer/login', { method: 'POST', body: { phone, mpin }, auth: false }),
  requestMpinOtp: (phone: string) =>
    request<{ message: string }>('/api/v1/auth/customer/mpin/otp', { method: 'POST', body: { phone }, auth: false }),
  setMpin: (phone: string, otp: string, newMpin: string) =>
    request<void>('/api/v1/auth/customer/mpin', { method: 'POST', body: { phone, otp, newMpin }, auth: false }),
  logout: (refreshToken: string) =>
    request<void>('/api/v1/auth/logout', { method: 'POST', body: { refreshToken }, auth: false }),

  wallet: () => request<Wallet>('/api/v1/ledger/customers/me/wallet'),
  transactions: (page = 0, size = 20) => request<Page<Txn>>(`/api/v1/ledger/transactions?page=${page}&size=${size}`),
  transaction: (reference: string) => request<TxnDetail>(`/api/v1/ledger/transactions/${encodeURIComponent(reference)}`),

  preferences: () => request<Preferences>('/api/v1/me/preferences'),
  setPreferences: (preferredLanguage: Language, idempotencyKey: string) =>
    request<Preferences>('/api/v1/me/preferences', {
      method: 'PUT',
      body: { preferredLanguage },
      headers: { 'Idempotency-Key': idempotencyKey },
    }),
};
