import type { KeyValueStore } from './storage';

/** In-memory store for tests. */
export function memoryStore(): KeyValueStore & { data: Map<string, string> } {
  const data = new Map<string, string>();
  return {
    data,
    getItem: async (k) => data.get(k) ?? null,
    setItem: async (k, v) => {
      data.set(k, v);
    },
    removeItem: async (k) => {
      data.delete(k);
    },
    getAllKeys: async () => [...data.keys()],
    multiRemove: async (keys) => {
      keys.forEach((k) => data.delete(k));
    },
  };
}
