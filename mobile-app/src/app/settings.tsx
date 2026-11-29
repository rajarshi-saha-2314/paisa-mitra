import { Text, View } from 'react-native';
import type { Language } from '../api/types';
import { queue, useApp } from '../app-state';
import { Button, Card, colors, Muted, OfflineBanner, Screen, styles } from '../components/ui';

const OPTIONS: { value: Language; label: string }[] = [
  { value: 'HI', label: 'हिन्दी' },
  { value: 'EN', label: 'English' },
];

export default function Settings() {
  const { t, language, changeLanguage, pending, lastSyncedLanguage, logout } = useApp();
  const langItem = pending.find((p) => p.kind === 'SET_LANGUAGE');

  return (
    <Screen>
      <OfflineBanner />
      <Card>
        <Text style={styles.h2}>{t('language')}</Text>
        <Muted>{t('languageHelp')}</Muted>
        <View style={{ flexDirection: 'row', gap: 8 }}>
          {OPTIONS.map((o) => (
            <View key={o.value} style={{ flex: 1 }}>
              <Button title={o.label} variant={language === o.value ? 'primary' : 'secondary'}
                onPress={() => language !== o.value && changeLanguage(o.value)} />
            </View>
          ))}
        </View>
        {/* Success only after the server's 2xx; until then the change is explicitly "waiting to send". */}
        {langItem?.status === 'PENDING' && (
          <Text style={{ color: colors.warn }} accessibilityLiveRegion="polite">⏳ {t('syncPending')}</Text>
        )}
        {langItem?.status === 'FAILED' && (
          <View style={{ gap: 6 }}>
            <Text style={{ color: colors.danger }}>✕ {t('syncFailed')} ({langItem.lastError})</Text>
            <Button variant="secondary" title={t('dismiss')} onPress={() => queue.dismiss(langItem.id)} />
          </View>
        )}
        {!langItem && lastSyncedLanguage === language && (
          <Text style={{ color: colors.ok }}>✓ {t('syncDone')}</Text>
        )}
      </Card>
      <Button variant="secondary" title={t('logout')} onPress={logout} />
    </Screen>
  );
}
