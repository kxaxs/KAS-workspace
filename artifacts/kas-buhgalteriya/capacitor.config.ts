import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'ru.kas.buhgalteriya',
  appName: 'KAS-Бухгалтерия',
  webDir: 'dist/public',
  android: {
    allowMixedContent: false,
  },
  server: {
    androidScheme: 'https',
  },
};

export default config;
