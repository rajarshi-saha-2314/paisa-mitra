import type { ConfigContext, ExpoConfig } from 'expo/config';

/**
 * PaisaMitra customer app. The API base URL is compiled in from EXPO_PUBLIC_API_BASE_URL
 * (set per build profile in eas.json; defaults to the project's static ngrok domain).
 */
export default ({ config }: ConfigContext): ExpoConfig => ({
  ...config,
  name: 'PaisaMitra',
  slug: 'paisamitra-customer',
  owner: 'rajarshi-saha-2314',
  scheme: 'paisamitra',
  version: '1.0.0',
  orientation: 'portrait',
  icon: './assets/icon.png',
  userInterfaceStyle: 'light',
  android: {
    package: 'com.paisamitra.customer',
    adaptiveIcon: {
      backgroundColor: '#E6F4FE',
      foregroundImage: './assets/android-icon-foreground.png',
      backgroundImage: './assets/android-icon-background.png',
      monochromeImage: './assets/android-icon-monochrome.png',
    },
    predictiveBackGestureEnabled: false,
  },
  ios: {
    supportsTablet: false,
    bundleIdentifier: 'com.paisamitra.customer',
  },
  plugins: [
    'expo-router',
    'expo-secure-store',
    ['expo-local-authentication', { faceIDPermission: 'Unlock PaisaMitra with Face ID.' }],
  ],
  extra: {
    eas: {
      // From `eas init` (an identifier, not a secret).
      projectId: '308f5399-9ef4-477a-806a-9d7d28854413',
    },
  },
});
