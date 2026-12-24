import { useEffect, useState } from 'react';
import { Link, Navigate } from 'react-router-dom';
import { ErrorBox, Skeleton } from '../components/ui';
import { api, type LeaderboardRow } from '../lib/api';
import { useAuth } from '../lib/auth';

export function ProfilePage() {
  const { user, signOut } = useAuth();
  const [you, setYou] = useState<LeaderboardRow | null | undefined>(undefined);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const userId = user?.id;

  useEffect(() => {
    if (!userId) return;
    setError(null);
    api.leaderboard('demo', 0, 1).then((l) => setYou(l.you), (e: Error) => setError(e.message));
  }, [userId, attempt]);

  if (!user) return <Navigate to="/login" replace state={{ from: '/profile' }} />;
  return (
    <div className="mx-auto max-w-xl px-4 py-10">
      <h1 className="break-words font-score text-4xl font-bold">{user.name}</h1>
      <p className="break-words text-muted">{user.email}</p>
      <h2 className="mt-8 font-score text-2xl font-bold">Your predictions in the demo match</h2>
      <div className="mt-2">
        {error ? <ErrorBox message={error} onRetry={() => setAttempt((n) => n + 1)} />
          : you === undefined ? <Skeleton className="h-24" />
            : you === null ? <p>None scored yet. <Link to="/match/demo" className="font-semibold text-boundary underline">Predict an over</Link></p>
              : (
                <dl className="divide-y divide-line rounded-lg bg-white px-4 ring-1 ring-line">
                  {([['Rank', you.rank], ['Points', you.points], ['Overs predicted', you.predictions], ['Exactly right', you.exact]] as const).map(([k, v]) => (
                    <div key={k} className="flex justify-between py-3"><dt>{k}</dt><dd className="font-semibold tabular-nums">{v}</dd></div>
                  ))}
                </dl>
              )}
      </div>
      <button onClick={signOut} className="mt-8 rounded px-4 py-2 font-semibold ring-1 ring-muted hover:bg-white">Log out</button>
    </div>
  );
}
