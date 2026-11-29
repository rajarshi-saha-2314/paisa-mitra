import { useEffect, useRef, useState } from 'react';
import { Text } from 'react-native';
import { useApp } from '../app-state';
import { Button, Card, ErrorText, Muted, Screen, styles } from '../components/ui';

/** Persisted session found: the phone's own lock (fingerprint / PIN / pattern) must open it. */
export default function Lock() {
  const { unlock, logout, user, t } = useApp();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const prompted = useRef(false);

  const tryUnlock = async () => {
    setBusy(true);
    setFailed(false);
    try {
      setFailed(!(await unlock()));
    } finally {
      setBusy(false);
    }
  };

  useEffect(() => {
    if (!prompted.current) {
      prompted.current = true;
      void tryUnlock();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <Screen>
      <Text style={styles.h1}>{t('unlockTitle')}</Text>
      <Card>
        {user && <Muted>{user.fullName}</Muted>}
        <ErrorText>{failed ? t('genericError') : null}</ErrorText>
        <Button title={t('unlock')} onPress={tryUnlock} busy={busy} />
        <Button variant="secondary" title={t('useMpinInstead')} onPress={logout} disabled={busy} />
      </Card>
    </Screen>
  );
}
