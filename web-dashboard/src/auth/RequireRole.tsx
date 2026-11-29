import { Center, Loader } from '@mantine/core';
import type { ReactNode } from 'react';
import { Navigate, useLocation } from 'react-router';
import type { Role } from '../api/types';
import { useAuth } from './AuthContext';

export function homeFor(role: Role): string {
  return role === 'AGENT' ? '/agent' : '/ops';
}

/** UI-level guard only; every endpoint enforces the same roles server-side. */
export function RequireRole({ roles, children }: { roles: Role[]; children: ReactNode }) {
  const { user, restoring } = useAuth();
  const location = useLocation();
  if (restoring) {
    return <Center h="100vh"><Loader /></Center>;
  }
  if (!user) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }
  if (!roles.includes(user.role)) {
    return <Navigate to={homeFor(user.role)} replace />;
  }
  return <>{children}</>;
}
