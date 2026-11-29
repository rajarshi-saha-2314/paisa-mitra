import type { KeyValueStore } from './storage';

const PREFIX = 'pm.cache.';

export interface Cached<T> {
  data: T;
  /** When the server last confirmed this data (epoch ms). */
  savedAt: number;
  /** True when the server couldn't be reached and this is the last good copy. */
  stale: boolean;
}

/**
 * Read-through cache for GETs. Online: fetch, store, return fresh. Offline: return the last good copy marked stale,
 * so the UI shows "as of HH:MM" and never presents old numbers as current.
 */
export function createCache(store: KeyValueStore, now: () => number = Date.now) {
  return {
    async read<T>(key: string, load: () => Promise<T>, isTransient: (e: unknown) => boolean): Promise<Cached<T>> {
      try {
        const data = await load();
        const savedAt = now();
        await store.setItem(PREFIX + key, JSON.stringify({ data, savedAt }));
        return { data, savedAt, stale: false };
      } catch (e) {
        if (!isTransient(e)) {
          throw e;
        }
        const hit = await store.getItem(PREFIX + key);
        if (!hit) {
          throw e;
        }
        const { data, savedAt } = JSON.parse(hit) as { data: T; savedAt: number };
        return { data, savedAt, stale: true };
      }
    },

    async peek<T>(key: string): Promise<Cached<T> | null> {
      const hit = await store.getItem(PREFIX + key);
      if (!hit) {
        return null;
      }
      const { data, savedAt } = JSON.parse(hit) as { data: T; savedAt: number };
      return { data, savedAt, stale: true };
    },

    /** On logout: a shared phone must not show the previous customer's balance or history. */
    async clear(): Promise<void> {
      const keys = (await store.getAllKeys()).filter((k) => k.startsWith(PREFIX));
      await store.multiRemove(keys);
    },
  };
}

export type Cache = ReturnType<typeof createCache>;
