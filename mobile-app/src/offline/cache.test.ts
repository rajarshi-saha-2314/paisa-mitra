import { createCache } from './cache';
import { memoryStore } from './memoryStore';

const transient = (e: unknown) => e instanceof Error && e.message === 'offline';

describe('offline read cache', () => {
  it('returns fresh data online and the last good copy offline, explicitly marked stale with its time', async () => {
    let clock = 1_000;
    const cache = createCache(memoryStore(), () => clock);

    const fresh = await cache.read('wallet', async () => ({ balancePaise: 50_000 }), transient);
    expect(fresh).toEqual({ data: { balancePaise: 50_000 }, savedAt: 1_000, stale: false });

    clock = 9_000;
    const offline = await cache.read('wallet', async () => { throw new Error('offline'); }, transient);
    expect(offline).toEqual({ data: { balancePaise: 50_000 }, savedAt: 1_000, stale: true });
  });

  it('does not hide real errors behind cached data (e.g. 401/403)', async () => {
    const cache = createCache(memoryStore());
    await cache.read('wallet', async () => 1, transient);
    await expect(cache.read('wallet', async () => { throw new Error('forbidden'); }, transient)).rejects.toThrow('forbidden');
  });

  it('clears every cached entry on logout (shared phones), leaving other keys alone', async () => {
    const store = memoryStore();
    const cache = createCache(store);
    await cache.read('wallet', async () => 1, transient);
    await cache.read('txns.page0', async () => [], transient);
    await store.setItem('pm.ui.language', 'HI');

    await cache.clear();

    expect([...store.data.keys()]).toEqual(['pm.ui.language']);
  });
});
