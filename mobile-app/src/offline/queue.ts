import type { KeyValueStore } from './storage';

const KEY = 'pm.queue.v1';

export type QueuedKind = 'SET_LANGUAGE';

export interface QueuedRequest {
  /** Doubles as the Idempotency-Key: every resend of this item is the same logical request. */
  id: string;
  kind: QueuedKind;
  payload: Record<string, unknown>;
  createdAt: number;
  attempts: number;
  status: 'PENDING' | 'FAILED';
  lastError?: string;
}

/** Thrown by a sender to say "the server definitively refused this"; anything else is treated as transient. */
export class RejectedError extends Error {}

export type Sender = (item: QueuedRequest) => Promise<void>;

/**
 * Persisted outbox for the customer's writes. The contract the UI relies on:
 *  - an item is removed ONLY after the server confirmed it (2xx) -> the UI shows success only then
 *  - transient failures (offline, timeout, 5xx) keep the item and its id; the next flush resends the same key
 *  - a definitive rejection (4xx) marks it FAILED so the UI can say so, and it is not retried
 *  - a newer request of the same kind supersedes an unsent older one (latest intent wins, with a new key)
 */
export function createQueue(store: KeyValueStore, newId: () => string, now: () => number = Date.now) {
  let items: QueuedRequest[] | null = null;
  let flushing: Promise<void> | null = null;
  const listeners = new Set<(items: QueuedRequest[]) => void>();

  async function load(): Promise<QueuedRequest[]> {
    if (!items) {
      const raw = await store.getItem(KEY);
      items = raw ? (JSON.parse(raw) as QueuedRequest[]) : [];
    }
    return items;
  }

  async function save(next: QueuedRequest[]): Promise<void> {
    items = next;
    await store.setItem(KEY, JSON.stringify(next));
    listeners.forEach((l) => l(next));
  }

  return {
    async list(): Promise<QueuedRequest[]> {
      return [...(await load())];
    },

    subscribe(listener: (items: QueuedRequest[]) => void): () => void {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },

    async enqueue(kind: QueuedKind, payload: Record<string, unknown>): Promise<QueuedRequest> {
      const item: QueuedRequest = { id: newId(), kind, payload, createdAt: now(), attempts: 0, status: 'PENDING' };
      const others = (await load()).filter((i) => i.kind !== kind);
      await save([...others, item]);
      return item;
    },

    /** Sends pending items in order; stops at the first transient failure (still offline: no point continuing). */
    flush(send: Sender): Promise<void> {
      flushing ??= (async () => {
        try {
          const attempted = new Set<string>();
          for (;;) {
            // Re-read each time: items enqueued (or superseded) while we were sending are picked up in this run.
            const current = (await load()).find((i) => i.status === 'PENDING' && !attempted.has(i.id));
            if (!current) {
              return;
            }
            const item = current;
            attempted.add(item.id);
            try {
              await send({ ...current, attempts: current.attempts + 1 });
              await save((await load()).filter((i) => i.id !== item.id));
            } catch (e) {
              const message = e instanceof Error ? e.message : String(e);
              const rejected = e instanceof RejectedError;
              await save((await load()).map((i) => (i.id === item.id
                ? { ...i, attempts: i.attempts + 1, lastError: message, status: rejected ? 'FAILED' : 'PENDING' }
                : i)));
              if (!rejected) {
                return;
              }
            }
          }
        } finally {
          flushing = null;
        }
      })();
      return flushing;
    },

    async dismiss(id: string): Promise<void> {
      await save((await load()).filter((i) => i.id !== id));
    },

    async clear(): Promise<void> {
      await save([]);
    },
  };
}

export type Queue = ReturnType<typeof createQueue>;
