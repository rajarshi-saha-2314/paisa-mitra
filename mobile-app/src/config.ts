/** Compiled in at build time (eas.json profile env). Local `expo start` falls back to the ngrok domain. */
export const API_BASE_URL = (process.env.EXPO_PUBLIC_API_BASE_URL ?? 'https://outshoot-lavish-dash.ngrok-free.dev')
  .replace(/\/+$/, '');

/** Require the device unlock again after the app has been in the background this long. */
export const RELOCK_AFTER_MS = 2 * 60_000;

export const REQUEST_TIMEOUT_MS = 15_000;
