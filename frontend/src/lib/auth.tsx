import { createContext, type ReactNode, useCallback, useContext, useMemo, useState } from 'react';
import { type Session, setToken, type User } from './api';

const KEY = 'krikbuzz.session';

type Auth = { user: User | null; signIn: (session: Session) => void; signOut: () => void };
const AuthContext = createContext<Auth | null>(null);

/** A saved session that has not expired. The server checks the token again; this only avoids sending a dead one. */
function restore(): Session | null {
  try {
    const session = JSON.parse(localStorage.getItem(KEY) ?? 'null') as Session | null;
    if (!session) return null;
    const payload = session.token.split('.')[1]!.replace(/-/g, '+').replace(/_/g, '/');
    const { exp } = JSON.parse(atob(payload)) as { exp: number };
    return exp * 1000 > Date.now() ? session : null;
  } catch {
    return null; // storage blocked or damaged: simply signed out
  }
}

function save(session: Session | null) {
  try {
    if (session) localStorage.setItem(KEY, JSON.stringify(session));
    else localStorage.removeItem(KEY);
  } catch {
    // Private mode: the session lasts until the tab is closed.
  }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(() => {
    const restored = restore();
    setToken(restored?.token ?? null, () => change(null));
    return restored;
  });
  const change = useCallback((next: Session | null) => {
    save(next);
    setToken(next?.token ?? null, () => change(null));
    setSession(next);
  }, []);
  const value = useMemo(
    () => ({ user: session?.user ?? null, signIn: change, signOut: () => change(null) }),
    [session, change],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const auth = useContext(AuthContext);
  if (!auth) throw new Error('useAuth needs an AuthProvider');
  return auth;
}
