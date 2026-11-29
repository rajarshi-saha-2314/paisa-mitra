import { Alert, Button, Card, Center, PasswordInput, Stack, Text, TextInput, Title } from '@mantine/core';
import { useState, type FormEvent } from 'react';
import { Navigate, useNavigate } from 'react-router';
import { clearSession } from '../api/client';
import { toProblem, type Problem } from '../api/problem';
import { useAuth } from '../auth/AuthContext';
import { homeFor } from '../auth/RequireRole';
import { ProblemAlert } from '../components/ProblemAlert';

export function Login() {
  const { user, login } = useAuth();
  const navigate = useNavigate();
  const [loginId, setLoginId] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<Problem | null>(null);
  const [customer, setCustomer] = useState(false);

  if (user && user.role !== 'CUSTOMER') {
    return <Navigate to={homeFor(user.role)} replace />;
  }

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setProblem(null);
    setCustomer(false);
    try {
      const u = await login(loginId.trim(), password);
      if (u.role === 'CUSTOMER') {
        clearSession();
        setCustomer(true);
        return;
      }
      navigate(homeFor(u.role), { replace: true });
    } catch (err) {
      setProblem(toProblem(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Center mih="100vh" p="md">
      <Card withBorder shadow="sm" radius="md" p="xl" w="100%" maw={400}>
        <form onSubmit={submit}>
          <Stack>
            <div>
              <Title order={2}>PaisaMitra</Title>
              <Text c="dimmed" size="sm">Agent counter &amp; operations dashboard</Text>
            </div>
            <TextInput label="Login ID or phone" value={loginId} onChange={(e) => setLoginId(e.currentTarget.value)}
              autoComplete="username" required />
            <PasswordInput label="Password" value={password} onChange={(e) => setPassword(e.currentTarget.value)}
              autoComplete="current-password" required />
            <ProblemAlert problem={problem} />
            {customer && <Alert color="blue">Customers use the PaisaMitra mobile app.</Alert>}
            <Button type="submit" loading={busy} fullWidth>Log in</Button>
          </Stack>
        </form>
      </Card>
    </Center>
  );
}
