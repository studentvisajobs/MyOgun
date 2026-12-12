import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.myogun.app',
  appName: 'MyOgun',
  webDir: 'www',
  server: {
    url: 'https://www.myogun.com',
    cleartext: false
  }
};

export default config;
