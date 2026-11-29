import { Link } from 'expo-router';
import { useState } from 'react';
import { Text } from 'react-native';
import { useApp, useErrorText } from '../app-state';
import { Button, Card, ErrorText, Field, Screen, styles } from '../components/ui';
import { normalisePhone } from '../lib/format';

export default function Login() {
  const { login, t, language, changeLanguage } = useApp();
  const errorText = useErrorText();
  const [phone, setPhone] = useState('');
  const [mpin, setMpin] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const normalised = normalisePhone(phone);

  const submit = async () => {
    if (!normalised) {
      setError(t('invalidPhone'));
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await login(normalised, mpin);
    } catch (e) {
      setError(errorText(e));
      setMpin('');
    } finally {
      setBusy(false);
    }
  };

  return (
    <Screen>
      <Text style={styles.h1}>{t('appName')}</Text>
      <Card>
        <Field label={t('phone')} value={phone} onChangeText={setPhone} keyboardType="phone-pad" autoComplete="tel"
          placeholder="98XXXXXXXX" maxLength={14} />
        <Field label={t('mpin')} value={mpin} onChangeText={(v) => setMpin(v.replace(/\D/g, ''))} keyboardType="number-pad"
          secureTextEntry maxLength={6} />
        <ErrorText>{error}</ErrorText>
        <Button title={t('login')} onPress={submit} busy={busy} disabled={!phone || mpin.length < 4} />
      </Card>
      <Link href="/mpin" style={{ color: '#0F766E', fontSize: 16, textAlign: 'center', padding: 8 }}>{t('forgotMpin')}</Link>
      <Button variant="secondary" title={language === 'HI' ? 'English' : 'हिन्दी'}
        onPress={() => changeLanguage(language === 'HI' ? 'EN' : 'HI')} />
    </Screen>
  );
}
