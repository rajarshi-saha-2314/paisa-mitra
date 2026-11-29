import type { ComponentType } from 'react';
import { createBrowserRouter, Navigate, RouterProvider } from 'react-router';
import { useAuth } from './auth/AuthContext';
import { homeFor, RequireRole } from './auth/RequireRole';
import { Layout } from './components/Layout';
import { Login } from './pages/Login';

/** Each page is its own chunk: agents never download ops code and vice versa. */
const page = <K extends string>(load: () => Promise<Record<K, ComponentType>>, name: K) =>
  async () => ({ Component: (await load())[name] });

function Home() {
  const { user, restoring } = useAuth();
  if (restoring) {
    return null;
  }
  return <Navigate to={user ? homeFor(user.role) : '/login'} replace />;
}

const router = createBrowserRouter([
  { path: '/', element: <Home /> },
  { path: '/login', element: <Login /> },
  {
    path: '/agent',
    element: <RequireRole roles={['AGENT']}><Layout /></RequireRole>,
    children: [
      { index: true, lazy: page(() => import('./pages/agent/Dashboard'), 'AgentDashboard') },
      { path: 'cash-in', lazy: page(() => import('./pages/agent/CashIn'), 'CashIn') },
      { path: 'cash-out', lazy: page(() => import('./pages/agent/CashOut'), 'CashOut') },
      { path: 'bill-pay', lazy: page(() => import('./pages/agent/BillPay'), 'BillPay') },
      { path: 'commissions', lazy: page(() => import('./pages/agent/Commissions'), 'Commissions') },
      { path: 'history', lazy: page(() => import('./pages/agent/History'), 'History') },
      { path: 'history/:reference', lazy: page(() => import('./pages/agent/History'), 'TxnDetailPage') },
    ],
  },
  {
    path: '/ops',
    element: <RequireRole roles={['OPS', 'ADMIN']}><Layout /></RequireRole>,
    children: [
      { index: true, lazy: page(() => import('./pages/ops/ReconExceptions'), 'ReconExceptions') },
      { path: 'payments', lazy: page(() => import('./pages/ops/StuckPayments'), 'StuckPayments') },
      { path: 'notifications', lazy: page(() => import('./pages/ops/Notifications'), 'Notifications') },
      { path: 'chaos', lazy: page(() => import('./pages/ops/ChaosPanel'), 'ChaosPanel') },
    ],
  },
  { path: '*', element: <Navigate to="/" replace /> },
]);

export function App() {
  return <RouterProvider router={router} />;
}
