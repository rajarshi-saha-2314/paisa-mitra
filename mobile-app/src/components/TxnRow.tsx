import { router } from 'expo-router';
import { Pressable, Text, View } from 'react-native';
import type { Txn } from '../api/types';
import { useApp } from '../app-state';
import { formatIst, formatPaise } from '../lib/format';
import { colors, StateBadge, styles } from './ui';

/** Money into the customer's wallet shows as +, out of it as −. */
const CREDIT_TYPES = new Set(['CASH_IN']);

export function TxnRow({ txn }: { txn: Txn }) {
  const { t } = useApp();
  const sign = CREDIT_TYPES.has(txn.type) ? '+' : '−';
  return (
    <Pressable accessibilityRole="button" onPress={() => router.push(`/txn/${encodeURIComponent(txn.reference)}`)}
      style={({ pressed }) => [{ paddingVertical: 12, borderBottomWidth: 1, borderBottomColor: colors.border },
        pressed && { opacity: 0.6 }]}>
      <View style={styles.row}>
        <View style={{ flex: 1, gap: 2 }}>
          <Text style={{ fontSize: 16, fontWeight: '500', color: colors.text }}>
            {t(txn.type)}{txn.billerCode ? ` · ${txn.billerCode}` : ''}
          </Text>
          <Text style={styles.muted}>{formatIst(txn.createdAt)}</Text>
        </View>
        <View style={{ alignItems: 'flex-end', gap: 4 }}>
          <Text style={{ fontSize: 16, fontWeight: '600', color: sign === '+' ? colors.ok : colors.text }}>
            {sign}{formatPaise(txn.amountPaise)}
          </Text>
          <StateBadge state={txn.state} />
        </View>
      </View>
    </Pressable>
  );
}
