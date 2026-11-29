import { useCallback, useEffect, useRef, useState } from 'react';
import { toProblem, type Problem } from '../api/problem';

/**
 * Loads data on mount (and whenever `deps` change), optionally re-polling every `pollMs`.
 * Responses that arrive after a newer request started are ignored, so a slow old poll never overwrites fresh data.
 */
export function useLoad<T>(load: () => Promise<T>, deps: unknown[], pollMs?: number) {
  const [data, setData] = useState<T | null>(null);
  const [problem, setProblem] = useState<Problem | null>(null);
  const [loading, setLoading] = useState(true);
  const seq = useRef(0);
  const loader = useRef(load);
  loader.current = load;

  const reload = useCallback(async () => {
    const mine = ++seq.current;
    setLoading(true);
    try {
      const result = await loader.current();
      if (mine === seq.current) {
        setData(result);
        setProblem(null);
      }
    } catch (e) {
      if (mine === seq.current) {
        setProblem(toProblem(e));
      }
    } finally {
      if (mine === seq.current) {
        setLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    void reload();
    if (!pollMs) {
      return undefined;
    }
    const id = setInterval(() => void reload(), pollMs);
    return () => clearInterval(id);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, pollMs, reload]);

  return { data, problem, loading, reload, setData };
}
