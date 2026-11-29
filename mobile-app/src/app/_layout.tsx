import { Stack } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { ActivityIndicator, View } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { AppStateProvider, useApp } from '../app-state';
import { colors } from '../components/ui';

/**
 * Protected route groups by session phase: signed out -> login/MPIN setup, locked -> device unlock, ready -> app.
 * When a guard flips, expo-router moves to the first screen that is allowed.
 */
function Navigator() {
  const { phase, t } = useApp();
  if (phase === 'starting') {
    return <View style={{ flex: 1, justifyContent: 'center', backgroundColor: colors.bg }}><ActivityIndicator /></View>;
  }
  return (
    <Stack screenOptions={{ headerTintColor: colors.primary, contentStyle: { backgroundColor: colors.bg } }}>
      <Stack.Protected guard={phase === 'ready'}>
        <Stack.Screen name="index" options={{ title: t('appName') }} />
        <Stack.Screen name="history" options={{ title: t('history') }} />
        <Stack.Screen name="txn/[reference]" options={{ title: t('receipt') }} />
        <Stack.Screen name="settings" options={{ title: t('settings') }} />
      </Stack.Protected>
      <Stack.Protected guard={phase === 'locked'}>
        <Stack.Screen name="lock" options={{ title: t('appName'), headerBackVisible: false }} />
      </Stack.Protected>
      <Stack.Protected guard={phase === 'signedOut'}>
        <Stack.Screen name="login" options={{ title: t('appName') }} />
        <Stack.Screen name="mpin" options={{ title: t('forgotMpin') }} />
      </Stack.Protected>
    </Stack>
  );
}

export default function RootLayout() {
  return (
    <SafeAreaProvider>
      <AppStateProvider>
        <StatusBar style="dark" />
        <Navigator />
      </AppStateProvider>
    </SafeAreaProvider>
  );
}
