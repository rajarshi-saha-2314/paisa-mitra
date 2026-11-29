import { Link } from 'expo-router';
import { Text, View } from 'react-native';
import { api } from '../api/endpoints';
import { useApp, useErrorText } from '../app-state';
import { Button, Card, ErrorText, Muted, OfflineBanner, Screen, styles } from '../components/ui';
import { TxnRow } from '../components/TxnRow';
import { useCached } from '../hooks/useCached';
import { formatPaise } from '../lib/format';

export default function Home() {
  const { user, t } = useApp();
  const errorText = useErrorText();
  const wallet = useCached('wallet', api.wallet);
  const recent = useCached('txns.recent', () => api.transactions(0, 5));
  const staleSince = wallet.staleSince ?? recent.staleSince;

  return (
    <Screen>
      <OfflineBanner staleSince={staleSince} />
      <Card>
        <Muted>{user?.fullName}</Muted>
        <Muted>{t('balance')}</Muted>
        <Text style={styles.h1} accessibilityLabel={`${t('balance')} ${wallet.data ? formatPaise(wallet.data.balancePaise) : ''}`}>
          {wallet.data ? formatPaise(wallet.data.balancePaise) : '…'}
        </Text>
        {wallet.data && <Muted>{t('kyc')}: {t(wallet.data.kycTier)}</Muted>}
        <ErrorText>{wallet.error && !wallet.data ? errorText(wallet.error) : null}</ErrorText>
      </Card>
      <Card>
        <View style={styles.row}>
          <Text style={styles.h2}>{t('recent')}</Text>
          <Link href="/history" style={{ color: '#0F766E', fontSize: 15 }}>{t('seeAll')}</Link>
        </View>
        {recent.data?.items.length === 0 && <Muted>{t('noTxns')}</Muted>}
        {recent.data?.items.map((txn) => <TxnRow key={txn.reference} txn={txn} />)}
        <ErrorText>{recent.error && !recent.data ? errorText(recent.error) : null}</ErrorText>
      </Card>
      {(wallet.error || recent.error) && !wallet.data ? (
        <Button title={t('retry')} onPress={() => { void wallet.reload(); void recent.reload(); }} />
      ) : null}
      <Link href="/settings" style={{ color: '#0F766E', fontSize: 16, textAlign: 'center', padding: 8 }}>{t('settings')}</Link>
    </Screen>
  );
}
