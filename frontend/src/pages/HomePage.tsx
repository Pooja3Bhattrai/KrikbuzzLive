import { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { ErrorBox, LiveBadge, Skeleton } from '../components/ui';
import { api, ApiError, type Match } from '../lib/api';
import { savedScorecards, saveScorecard } from '../lib/saved';

const BALLS_SAVED = 130; // a whole innings
const SAVE_EVERY_MS = 30_000;

export function HomePage() {
  /** savedAt: when a score was saved in this browser, by match id. Empty while the scores come from the server. */
  const [shown, setShown] = useState<{ matches: Match[]; savedAt: Record<string, number> } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const lastSave = useRef(-Infinity);

  /** So that a fan who only opened this page also has a scorecard to look at without a network. */
  const keepForOffline = useCallback(async (list: Match[]) => {
    if (performance.now() - lastSave.current < SAVE_EVERY_MS) return;
    lastSave.current = performance.now();
    await Promise.allSettled(list.map(async (m) => saveScorecard(await api.snapshot(m.id, BALLS_SAVED))));
  }, []);

  const load = useCallback(async () => {
    try {
      const matches = await api.matches();
      setShown({ matches, savedAt: {} });
      setError(null);
      void keepForOffline(matches);
    } catch (e) {
      const saved = e instanceof ApiError && e.status === 0 ? savedScorecards() : [];
      if (saved.length > 0) {
        setShown((now) => now ?? { // scores already on the page are newer than the saved ones
          matches: saved.map((s) => s.snapshot.match),
          savedAt: Object.fromEntries(saved.map((s) => [s.snapshot.match.id, s.savedAt])),
        });
      }
      setError(e instanceof Error ? e.message : 'Something went wrong');
    }
  }, [keepForOffline]);
  useEffect(() => {
    void load();
    // An overview may be a few seconds old; the match page is the live one. Hidden tabs do not ask at all.
    const timer = setInterval(() => { if (!document.hidden) void load(); }, 5000);
    const wentOnline = () => void load();
    window.addEventListener('online', wentOnline);
    return () => { clearInterval(timer); window.removeEventListener('online', wentOnline); };
  }, [load]);

  const matches = shown?.matches;
  return (
    <div className="mx-auto max-w-6xl px-4 py-8 sm:py-12">
      <h1 className="max-w-2xl font-score text-4xl font-bold leading-tight sm:text-5xl">Follow every ball. Call the next over.</h1>
      <p className="mt-2 max-w-xl text-lg text-muted">Scores arrive as each ball is bowled. Predict the runs in the next over and climb the leaderboard.</p>
      <h2 className="mt-8 font-score text-2xl font-bold">Matches</h2>
      {error && <p role="status" className="mt-2 font-semibold text-extra">{matches ? 'Scores may be out of date. Trying again.' : ''}</p>}
      <div className="mt-3 grid gap-4 md:grid-cols-2">
        {!matches ? (error ? <ErrorBox message={error} onRetry={load} /> : <Skeleton className="h-52" />)
          : matches.length === 0 ? <p className="text-muted">There are no matches right now.</p>
            : matches.map((m) => <MatchCard key={m.id} match={m} stale={error !== null} savedAt={shown?.savedAt[m.id]} />)}
      </div>
    </div>
  );
}

function MatchCard({ match, stale, savedAt }: { match: Match; stale: boolean; savedAt?: number }) {
  const { innings } = match;
  return (
    <Link to={`/match/${encodeURIComponent(match.id)}`} className="on-pitch block rounded-lg bg-pitch p-5 text-white transition-colors hover:bg-pitch-soft">
      <span className="flex items-center gap-3">
        {stale ? <span className="rounded bg-[#fbeecb] px-2 py-0.5 text-sm font-semibold text-extra">Not live</span>
          : match.status === 'LIVE' ? <LiveBadge /> : <span className="font-semibold">{match.status === 'COMPLETED' ? 'Finished' : 'Starts soon'}</span>}
        <span className="text-mint">{match.simulated ? 'Simulated match' : match.venue}</span>
      </span>
      <span className="mt-4 block text-lg font-semibold">{match.teamA} v {match.teamB}</span>
      <span className="mt-1 flex items-baseline gap-3 font-score font-bold">
        <span className="text-5xl tabular-nums">{innings.runs}/{innings.wickets}</span>
        <span className="text-2xl text-mint tabular-nums">{innings.overs} ov</span>
      </span>
      <span className="mt-1 block text-mint">{innings.battingTeam} batting{innings.target !== null && `, chasing ${innings.target}`}</span>
      {savedAt && <span className="mt-1 block text-mint">Saved {new Date(savedAt).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })}</span>}
      <span className="mt-4 inline-block font-semibold underline underline-offset-4">{stale ? 'Open the last scorecard' : 'Watch live'}</span>
    </Link>
  );
}
