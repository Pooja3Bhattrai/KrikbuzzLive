import { type FormEvent, useState } from 'react';
import { Link, Navigate, useLocation } from 'react-router-dom';
import { api, ApiError } from '../lib/api';
import { useAuth } from '../lib/auth';

export function AuthPage({ mode }: { mode: 'login' | 'signup' }) {
  const { user, signIn } = useAuth();
  const state = useLocation().state as { from?: string } | null;
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const signup = mode === 'signup';

  if (user) return <Navigate to={state?.from ?? '/match/demo'} replace />;

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const text = (name: string) => String(form.get(name) ?? '');
    setBusy(true);
    setError(null);
    try {
      const credentials = { email: text('email'), password: text('password') };
      signIn(signup ? await api.signup({ ...credentials, name: text('name') }) : await api.login(credentials));
    } catch (e) {
      setError(e instanceof ApiError ? e : new ApiError(0, 'Something went wrong'));
      setBusy(false);
    }
  }

  const field = (name: string, label: string, props: React.InputHTMLAttributes<HTMLInputElement>) => {
    const problem = error?.fields[name];
    return (
      <div>
        <label htmlFor={name} className="font-semibold">{label}</label>
        <input id={name} name={name} required {...props} aria-invalid={!!problem} aria-describedby={problem ? `${name}-error` : undefined}
          className="mt-1 block w-full rounded border border-muted bg-white px-3 py-2.5" />
        {problem && <p id={`${name}-error`} className="mt-1 text-sm font-semibold text-cherry">{label} {problem}</p>}
      </div>
    );
  };

  return (
    <div className="mx-auto max-w-sm px-4 py-10">
      <h1 className="font-score text-4xl font-bold">{signup ? 'Create your account' : 'Log in'}</h1>
      <form onSubmit={(e) => void submit(e)} className="mt-6 grid gap-4">
        {signup && field('name', 'Name', { autoComplete: 'nickname', maxLength: 60 })}
        {field('email', 'Email', { type: 'email', autoComplete: 'email' })}
        {field('password', 'Password', {
          type: 'password', autoComplete: signup ? 'new-password' : 'current-password', ...(signup ? { minLength: 8, maxLength: 72 } : {}),
        })}
        {signup && <p className="-mt-2 text-sm text-muted">Password: at least 8 characters. Your name appears on the public leaderboard.</p>}
        {error && <p role="alert" className="font-semibold text-cherry">{error.message}</p>}
        <button disabled={busy} className="rounded bg-pitch py-3 font-semibold text-white hover:bg-pitch-soft disabled:opacity-60">
          {busy ? 'One moment…' : signup ? 'Create account' : 'Log in'}
        </button>
      </form>
      <p className="mt-5">
        {signup ? 'Already have an account? ' : 'New here? '}
        <Link to={signup ? '/login' : '/signup'} state={state} className="font-semibold text-boundary underline">{signup ? 'Log in' : 'Create an account'}</Link>
      </p>
    </div>
  );
}
