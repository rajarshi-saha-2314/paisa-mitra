import { createQueue, RejectedError, type QueuedRequest } from './queue';
import { memoryStore } from './memoryStore';

function setup() {
  const store = memoryStore();
  let n = 0;
  const queue = createQueue(store, () => `key-${++n}`, () => 1_000);
  return { store, queue };
}

const offline = () => Promise.reject(new Error('Network request failed'));

describe('offline request queue', () => {
  it('keeps an offline write PENDING (never "done") and resends it later with the SAME idempotency key', async () => {
    const { queue } = setup();
    await queue.enqueue('SET_LANGUAGE', { language: 'EN' });
    const sent: string[] = [];

    await queue.flush(async (item) => { sent.push(item.id); return offline(); });
    expect(await queue.list()).toEqual([expect.objectContaining({ status: 'PENDING', attempts: 1 })]);

    await queue.flush(async (item) => { sent.push(item.id); });   // back online
    expect(sent).toEqual(['key-1', 'key-1']);
    expect(await queue.list()).toEqual([]);                         // removed only after the server confirmed
  });

  it('survives an app restart: the queue is persisted', async () => {
    const { store, queue } = setup();
    await queue.enqueue('SET_LANGUAGE', { language: 'EN' });
    const reopened = createQueue(store, () => 'never-used');
    expect((await reopened.list()).map((i) => i.id)).toEqual(['key-1']);
  });

  it('marks a definitive server rejection FAILED and does not retry it', async () => {
    const { queue } = setup();
    await queue.enqueue('SET_LANGUAGE', { language: 'XX' });
    const send = jest.fn(async () => { throw new RejectedError('VALIDATION_FAILED'); });

    await queue.flush(send);
    await queue.flush(send);

    expect(send).toHaveBeenCalledTimes(1);
    expect(await queue.list()).toEqual([expect.objectContaining({ status: 'FAILED', lastError: 'VALIDATION_FAILED' })]);
  });

  it('lets the latest intent win: a newer change of the same kind replaces the unsent one, with a new key', async () => {
    const { queue } = setup();
    await queue.enqueue('SET_LANGUAGE', { language: 'EN' });
    await queue.enqueue('SET_LANGUAGE', { language: 'HI' });
    const sent: QueuedRequest[] = [];
    await queue.flush(async (item) => { sent.push(item); });
    expect(sent.map((s) => [s.id, s.payload.language])).toEqual([['key-2', 'HI']]);
  });

  it('sends an item enqueued while a flush is already running, in the same run', async () => {
    const { queue } = setup();
    await queue.enqueue('SET_LANGUAGE', { language: 'EN' });
    const sent: string[] = [];
    let release!: () => void;
    const gate = new Promise<void>((r) => { release = r; });

    const flushing = queue.flush(async (item) => {
      sent.push(`${item.id}:${String(item.payload.language)}`);
      if (sent.length === 1) await gate;
    });
    await Promise.resolve();
    await queue.enqueue('SET_LANGUAGE', { language: 'HI' });   // user changes their mind mid-send
    release();
    await flushing;

    expect(sent).toEqual(['key-1:EN', 'key-2:HI']);   // the final state on the server is the latest choice
    expect(await queue.list()).toEqual([]);
  });

  it('runs one flush at a time: concurrent triggers do not double-send', async () => {
    const { queue } = setup();
    await queue.enqueue('SET_LANGUAGE', { language: 'EN' });
    const send = jest.fn(async () => { await new Promise((r) => setTimeout(r, 5)); });
    await Promise.all([queue.flush(send), queue.flush(send), queue.flush(send)]);
    expect(send).toHaveBeenCalledTimes(1);
  });
});
