import { useFocusEffect } from 'expo-router';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiProblem } from '../api/problem';
import { cache, useApp } from '../app-state';

/**
 * Loads `key` through the offline cache whenever the screen gains focus or the device comes back online.
 * Shows the cached copy immediately (marked stale) while the fresh request is in flight.
 */
export function useCached<T>(key: string, load: () => Promise<T>) {
  const { online, phase } = useApp();
  const [data, setData] = useState<T | null>(null);
  const [staleSince, setStaleSince] = useState<number | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [loading, setLoading] = useState(true);
  const loader = useRef(load);
  loader.current = load;

  const reload = useCallback(async () => {
    setLoading(true);
    const peek = await cache.peek<T>(key);
    if (peek) {
      setData((d) => d ?? peek.data);
    }
    try {
      const result = await cache.read(key, () => loader.current(), (e) => e instanceof ApiProblem && e.transient);
      setData(result.data);
      setStaleSince(result.stale ? result.savedAt : null);
      setError(null);
    } catch (e) {
      setError(e);
    } finally {
      setLoading(false);
    }
  }, [key]);

  useFocusEffect(useCallback(() => {
    if (phase === 'ready') {
      void reload();
    }
  }, [reload, phase]));

  useEffect(() => {
    if (online && staleSince && phase === 'ready') {
      void reload();
    }
  }, [online, staleSince, reload, phase]);

  return { data, staleSince, error, loading, reload };
}
