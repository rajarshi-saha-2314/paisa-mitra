import { useState } from 'react';
import { api } from '../api/endpoints';
import type { Txn } from '../api/types';
import { useApp, useErrorText } from '../app-state';
import { Button, Card, ErrorText, Muted, OfflineBanner, Screen } from '../components/ui';
import { TxnRow } from '../components/TxnRow';
import { useCached } from '../hooks/useCached';

const PAGE = 20;

/** First page is cached for offline use; older pages are fetched on demand (online only). */
export default function History() {
  const { t } = useApp();
  const errorText = useErrorText();
  const first = useCached('txns.page0', () => api.transactions(0, PAGE));
  const [more, setMore] = useState<Txn[]>([]);
  const [page, setPage] = useState(1);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const items = [...(first.data?.items ?? []), ...more];
  const total = first.data?.totalItems ?? 0;

  const loadMore = async () => {
    setBusy(true);
    setError(null);
    try {
      const next = await api.transactions(page, PAGE);
      setMore((m) => [...m, ...next.items]);
      setPage((p) => p + 1);
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Screen>
      <OfflineBanner staleSince={first.staleSince} />
      <Card>
        {first.data && items.length === 0 && <Muted>{t('noTxns')}</Muted>}
        {items.map((txn) => <TxnRow key={txn.reference} txn={txn} />)}
        <ErrorText>{first.error && !first.data ? errorText(first.error) : error}</ErrorText>
      </Card>
      {items.length < total && !first.staleSince && <Button title={t('loadMore')} onPress={loadMore} busy={busy} />}
    </Screen>
  );
}
