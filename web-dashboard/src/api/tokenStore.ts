/**
 * Access token: memory only (gone on reload, never readable from storage).
 * Refresh token: sessionStorage, so a reload keeps you logged in but closing the tab ends the session. The backend
 * rotates it on every refresh and revokes the whole family if an old one is replayed.
 */

const REFRESH_KEY = 'pm.refresh';

let accessToken: string | null = null;

export const tokenStore = {
  access(): string | null {
    return accessToken;
  },
  setAccess(token: string | null): void {
    accessToken = token;
  },
  refresh(): string | null {
    try {
      return sessionStorage.getItem(REFRESH_KEY);
    } catch {
      return null;
    }
  },
  setRefresh(token: string | null): void {
    try {
      if (token) {
        sessionStorage.setItem(REFRESH_KEY, token);
      } else {
        sessionStorage.removeItem(REFRESH_KEY);
      }
    } catch {
      // storage blocked (private mode etc.): the session simply won't survive a reload
    }
  },
  clear(): void {
    accessToken = null;
    this.setRefresh(null);
  },
};
