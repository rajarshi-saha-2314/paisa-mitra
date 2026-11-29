import { router } from 'expo-router';
import { useState } from 'react';
import { api } from '../api/endpoints';
import { useApp, useErrorText } from '../app-state';
import { Button, Card, ErrorText, Field, Muted, Screen } from '../components/ui';
import { normalisePhone } from '../lib/format';

/** The customer sets their own MPIN with an OTP to their phone; the agent never sees it. */
export default function MpinSetup() {
  const { t } = useApp();
  const errorText = useErrorText();
  const [phone, setPhone] = useState('');
  const [otpSent, setOtpSent] = useState(false);
  const [otp, setOtp] = useState('');
  const [mpin, setMpin] = useState('');
  const [confirm, setConfirm] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState(false);
  const normalised = normalisePhone(phone);

  const sendOtp = async () => {
    if (!normalised) {
      setError(t('invalidPhone'));
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await api.requestMpinOtp(normalised);   // always 202, whether or not the number exists
      setOtpSent(true);
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  };

  const save = async () => {
    if (mpin !== confirm) {
      setError(t('mpinMismatch'));
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await api.setMpin(normalised!, otp, mpin);
      setDone(true);
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  };

  const digits = (set: (v: string) => void) => (v: string) => set(v.replace(/\D/g, ''));

  if (done) {
    return (
      <Screen>
        <Card>
          <Muted>{t('mpinSet')}</Muted>
          <Button title={t('backToLogin')} onPress={() => router.replace('/login')} />
        </Card>
      </Screen>
    );
  }

  return (
    <Screen>
      <Card>
        <Field label={t('phone')} value={phone} onChangeText={setPhone} keyboardType="phone-pad" editable={!otpSent}
          placeholder="98XXXXXXXX" maxLength={14} />
        {!otpSent ? (
          <>
            <ErrorText>{error}</ErrorText>
            <Button title={t('sendOtp')} onPress={sendOtp} busy={busy} disabled={!phone} />
          </>
        ) : (
          <>
            <Muted>{t('otpSentGeneric')}</Muted>
            <Field label={t('otp')} value={otp} onChangeText={digits(setOtp)} keyboardType="number-pad" maxLength={6}
              autoComplete="sms-otp" textContentType="oneTimeCode" />
            <Field label={t('newMpin')} value={mpin} onChangeText={digits(setMpin)} keyboardType="number-pad" secureTextEntry
              maxLength={6} />
            <Field label={t('confirmMpin')} value={confirm} onChangeText={digits(setConfirm)} keyboardType="number-pad"
              secureTextEntry maxLength={6} />
            <ErrorText>{error}</ErrorText>
            <Button title={t('setMpin')} onPress={save} busy={busy} disabled={otp.length !== 6 || mpin.length < 4} />
            <Button variant="secondary" title={t('sendOtp')} onPress={sendOtp} disabled={busy} />
          </>
        )}
      </Card>
    </Screen>
  );
}
