import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ErrorBox, LiveBadge, Skeleton } from '../components/ui';
import { api, type Match } from '../lib/api';

export function HomePage() {
  const [matches, setMatches] = useState<Match[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setMatches(await api.matches());
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Something went wrong');
    }
  }, []);
  useEffect(() => {
    void load();
    // An overview may be a few seconds old; the match page is the live one. Hidden tabs do not ask at all.
    const timer = setInterval(() => { if (!document.hidden) void load(); }, 5000);
    return () => clearInterval(timer);
  }, [load]);

  return (
    <div className="mx-auto max-w-6xl px-4 py-8 sm:py-12">
      <h1 className="max-w-2xl font-score text-4xl font-bold leading-tight sm:text-5xl">Follow every ball. Call the next over.</h1>
      <p className="mt-2 max-w-xl text-lg text-muted">Scores arrive as each ball is bowled. Predict the runs in the next over and climb the leaderboard.</p>
      <h2 className="mt-8 font-score text-2xl font-bold">Matches</h2>
      {error && <p role="status" className="mt-2 font-semibold text-extra">{matches ? 'Scores may be out of date. Trying again.' : ''}</p>}
      <div className="mt-3 grid gap-4 md:grid-cols-2">
        {!matches ? (error ? <ErrorBox message={error} onRetry={load} /> : <Skeleton className="h-52" />)
          : matches.length === 0 ? <p className="text-muted">There are no matches right now.</p>
            : matches.map((m) => <MatchCard key={m.id} match={m} />)}
      </div>
    </div>
  );
}

function MatchCard({ match }: { match: Match }) {
  const { innings } = match;
  return (
    <Link to={`/match/${encodeURIComponent(match.id)}`} className="on-pitch block rounded-lg bg-pitch p-5 text-white transition-colors hover:bg-pitch-soft">
      <span className="flex items-center gap-3">
        {match.status === 'LIVE' ? <LiveBadge /> : <span className="font-semibold">{match.status === 'COMPLETED' ? 'Finished' : 'Starts soon'}</span>}
        <span className="text-mint">{match.simulated ? 'Simulated match' : match.venue}</span>
      </span>
      <span className="mt-4 block text-lg font-semibold">{match.teamA} v {match.teamB}</span>
      <span className="mt-1 flex items-baseline gap-3 font-score font-bold">
        <span className="text-5xl tabular-nums">{innings.runs}/{innings.wickets}</span>
        <span className="text-2xl text-mint tabular-nums">{innings.overs} ov</span>
      </span>
      <span className="mt-1 block text-mint">{innings.battingTeam} batting{innings.target !== null && `, chasing ${innings.target}`}</span>
      <span className="mt-4 inline-block font-semibold underline underline-offset-4">Watch live</span>
    </Link>
  );
}
