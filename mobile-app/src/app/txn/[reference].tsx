import { useLocalSearchParams } from 'expo-router';
import { Text, View } from 'react-native';
import { api } from '../../api/endpoints';
import { useApp, useErrorText } from '../../app-state';
import { Card, colors, ErrorText, Muted, OfflineBanner, Screen, StateBadge, styles } from '../../components/ui';
import { useCached } from '../../hooks/useCached';
import { formatIst, formatPaise } from '../../lib/format';

function Line({ label, value }: { label: string; value: string }) {
  return (
    <View style={styles.row}>
      <Muted>{label}</Muted>
      <Text style={{ color: colors.text, fontSize: 15, fontWeight: '500', flexShrink: 1, textAlign: 'right' }}>{value}</Text>
    </View>
  );
}

/** Receipt. Cached per reference, so a receipt opened once can be shown again offline (marked as such). */
export default function Receipt() {
  const { reference = '' } = useLocalSearchParams<{ reference: string }>();
  const { t } = useApp();
  const errorText = useErrorText();
  const { data, staleSince, error } = useCached(`txn.${reference}`, () => api.transaction(reference));
  const txn = data?.transaction;

  return (
    <Screen>
      <OfflineBanner staleSince={staleSince} />
      <ErrorText>{error && !data ? errorText(error) : null}</ErrorText>
      {txn && (
        <>
          <Card>
            <Muted>{t(txn.type)}</Muted>
            <Text style={styles.h1}>{formatPaise(txn.amountPaise)}</Text>
            <StateBadge state={txn.state} />
            {txn.state === 'UNKNOWN' && <Muted>{t('UNKNOWN')}…</Muted>}
          </Card>
          <Card>
            <Line label={t('reference')} value={txn.reference} />
            <Line label={t('date')} value={formatIst(txn.createdAt)} />
            <Line label={t('status')} value={t(txn.state)} />
            {txn.billerCode && <Line label={t('biller')} value={txn.billerCode} />}
            {txn.accountRef && <Line label={t('account')} value={txn.accountRef} />}
          </Card>
          {data.history.length > 0 && (
            <Card>
              <Text style={styles.h2}>{t('timeline')}</Text>
              {data.history.map((h) => (
                <View key={`${h.to}-${h.at}`} style={styles.row}>
                  <Text style={{ color: colors.text }}>{t(h.to)}</Text>
                  <Muted>{formatIst(h.at)}</Muted>
                </View>
              ))}
            </Card>
          )}
        </>
      )}
    </Screen>
  );
}
