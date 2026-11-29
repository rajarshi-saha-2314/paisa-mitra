import type { ReactNode } from 'react';
import { ActivityIndicator, Pressable, ScrollView, StyleSheet, Text, TextInput, View, type TextInputProps } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import type { TxnState } from '../api/types';
import { useApp } from '../app-state';
import { formatIstTime } from '../lib/format';

export const colors = {
  bg: '#F5F7F6',
  card: '#FFFFFF',
  text: '#14201C',
  muted: '#5B6B66',
  primary: '#0F766E',
  primaryText: '#FFFFFF',
  border: '#D9E2DF',
  danger: '#B42318',
  warn: '#B54708',
  warnBg: '#FFF4E5',
  ok: '#067647',
  okBg: '#E7F6EC',
};

export function Screen({ children, scroll = true }: { children: ReactNode; scroll?: boolean }) {
  const body = <View style={styles.inner}>{children}</View>;
  return (
    <SafeAreaView style={styles.screen} edges={['bottom', 'left', 'right']}>
      {scroll ? <ScrollView contentContainerStyle={styles.scroll} keyboardShouldPersistTaps="handled">{body}</ScrollView> : body}
    </SafeAreaView>
  );
}

export function Card({ children }: { children: ReactNode }) {
  return <View style={styles.card}>{children}</View>;
}

export function Button({ title, onPress, busy, disabled, variant = 'primary' }: {
  title: string;
  onPress: () => void;
  busy?: boolean;
  disabled?: boolean;
  variant?: 'primary' | 'secondary';
}) {
  const off = disabled || busy;
  return (
    <Pressable accessibilityRole="button" accessibilityState={{ disabled: off, busy }} onPress={onPress} disabled={off}
      style={({ pressed }) => [styles.button, variant === 'secondary' && styles.buttonSecondary, off && styles.buttonOff,
        pressed && !off && { opacity: 0.85 }]}>
      {busy ? <ActivityIndicator color={variant === 'primary' ? colors.primaryText : colors.primary} />
        : <Text style={[styles.buttonText, variant === 'secondary' && { color: colors.primary }]}>{title}</Text>}
    </Pressable>
  );
}

export function Field({ label, error, ...props }: TextInputProps & { label: string; error?: string | null }) {
  return (
    <View style={{ gap: 4 }}>
      <Text style={styles.label}>{label}</Text>
      <TextInput placeholderTextColor={colors.muted} style={[styles.input, error ? { borderColor: colors.danger } : null]}
        accessibilityLabel={label} {...props} />
      {error ? <Text style={styles.error}>{error}</Text> : null}
    </View>
  );
}

export function ErrorText({ children }: { children: string | null }) {
  return children ? <Text style={styles.error} accessibilityLiveRegion="polite">{children}</Text> : null;
}

export function Muted({ children }: { children: ReactNode }) {
  return <Text style={styles.muted}>{children}</Text>;
}

/** Shown whenever the device is offline or the data on screen is a cached copy. Never hide staleness. */
export function OfflineBanner({ staleSince }: { staleSince?: number | null }) {
  const { online, t } = useApp();
  if (online && !staleSince) {
    return null;
  }
  return (
    <View style={styles.banner} accessibilityRole="alert">
      <Text style={styles.bannerText}>
        {staleSince ? `${t('offlineAsOf')} ${formatIstTime(staleSince)}` : t('offline')}
      </Text>
    </View>
  );
}

const STATE_COLORS: Partial<Record<TxnState, [string, string]>> = {
  COMPLETED: [colors.ok, colors.okBg],
  FAILED: [colors.danger, '#FEE4E2'],
  REVERSED: ['#6941C6', '#F4EBFF'],
  UNKNOWN: [colors.warn, colors.warnBg],
  AWAITING_OTP: [colors.warn, colors.warnBg],
};

export function StateBadge({ state }: { state: TxnState }) {
  const { t } = useApp();
  const [fg, bg] = STATE_COLORS[state] ?? [colors.muted, '#EEF2F1'];
  return <Text style={[styles.badge, { color: fg, backgroundColor: bg }]}>{t(state)}</Text>;
}

export const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.bg },
  scroll: { flexGrow: 1 },
  inner: { padding: 16, gap: 14 },
  card: { backgroundColor: colors.card, borderRadius: 12, padding: 16, gap: 8, borderWidth: 1, borderColor: colors.border },
  button: { backgroundColor: colors.primary, paddingVertical: 14, borderRadius: 10, alignItems: 'center', minHeight: 48 },
  buttonSecondary: { backgroundColor: 'transparent', borderWidth: 1, borderColor: colors.primary },
  buttonOff: { opacity: 0.5 },
  buttonText: { color: colors.primaryText, fontSize: 16, fontWeight: '600' },
  label: { fontSize: 14, color: colors.text, fontWeight: '500' },
  input: { backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border, borderRadius: 10, paddingHorizontal: 12,
    paddingVertical: 12, fontSize: 18, color: colors.text, minHeight: 48 },
  error: { color: colors.danger, fontSize: 14 },
  muted: { color: colors.muted, fontSize: 14 },
  banner: { backgroundColor: colors.warnBg, borderRadius: 8, padding: 10, borderWidth: 1, borderColor: '#FEC84B' },
  bannerText: { color: colors.warn, fontSize: 14, fontWeight: '500' },
  badge: { alignSelf: 'flex-start', paddingHorizontal: 8, paddingVertical: 2, borderRadius: 6, fontSize: 12, fontWeight: '600',
    overflow: 'hidden' },
  h1: { fontSize: 30, fontWeight: '700', color: colors.text },
  h2: { fontSize: 18, fontWeight: '600', color: colors.text },
  row: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', gap: 12 },
});
