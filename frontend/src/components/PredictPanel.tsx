import { useCallback, useEffect, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { api, ApiError, type Ball, BUCKETS, type Bucket, type Match, type Prediction } from '../lib/api';
import { useAuth } from '../lib/auth';
import { displayStatus, inningsLabel, nextOpenOver } from '../lib/cricket';
import type { LeaderboardMessage } from '../lib/feed';
import { ErrorBox, Panel, Skeleton } from './ui';

type Props = { match: Match; last: Ball | undefined; scored: LeaderboardMessage | null; onScored: () => void };

export function PredictPanel(props: Props) {
  const { user } = useAuth();
  const here = useLocation().pathname;
  return (
    <Panel title="Predict the next over">
      {user ? <SignedIn key={user.id} {...props} /> : (
        <div className="p-4">
          <p>Guess how many runs come next: 10 points for the right range, 3 for the one beside it.</p>
          <Link to="/login" state={{ from: here }} className="mt-3 inline-block rounded bg-pitch px-4 py-2 font-semibold text-white hover:bg-pitch-soft">
            Log in to predict
          </Link>
        </div>
      )}
    </Panel>
  );
}

function SignedIn({ match, last, scored, onScored }: Props) {
  const [mine, setMine] = useState<Prediction[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [saving, setSaving] = useState<Bucket | null>(null);
  const [problem, setProblem] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setMine((await api.myPredictions(match.id)).predictions);
      setLoadError(null);
    } catch (e) {
      setLoadError(e instanceof Error ? e.message : 'Something went wrong');
    }
  }, [match.id]);

  // Also when the innings changes: predictions for overs that were never bowled become void.
  useEffect(() => { void load(); }, [load, match.innings.number]);

  // After an over is scored, only fans who predicted it ask the server for their points.
  const predictedIt = scored && mine?.some((p) => p.innings === scored.innings && p.over === scored.over && p.points === null);
  useEffect(() => {
    if (!predictedIt) return;
    void load();
    onScored();
  }, [predictedIt, load, onScored]);

  const next = last ? nextOpenOver(last, match.oversPerInnings) : { innings: match.innings.number, over: 1 };
  const chosen = mine?.find((p) => p.innings === next.innings && p.over === next.over);
  useEffect(() => setProblem(null), [next.innings, next.over]);

  async function choose(bucket: Bucket) {
    setSaving(bucket);
    setProblem(null);
    try {
      const saved = await api.predict(match.id, { ...next, bucket });
      setMine((known) => [saved, ...(known ?? [])]);
    } catch (e) {
      setProblem(e instanceof ApiError ? e.message : 'Something went wrong');
      if (e instanceof ApiError && e.status === 409) void load(); // perhaps submitted from another tab
    } finally {
      setSaving(null);
    }
  }

  if (loadError && !mine) return <div className="p-4"><ErrorBox message={loadError} onRetry={load} /></div>;
  if (!mine) return <div className="p-4"><Skeleton className="h-28" /></div>;

  return (
    <div className="p-4">
      <p id="question">
        How many runs in <b>over {next.over}</b>
        {next.innings !== match.innings.number && ` of the ${inningsLabel(next.innings).half}`}?
        <span className="block text-muted">Closes at its first ball. Your choice is final.</span>
      </p>
      <div role="group" aria-labelledby="question" className="mt-3 grid grid-cols-3 gap-2">
        {BUCKETS.map((bucket) => {
          const selected = chosen?.bucket === bucket;
          return (
            <button key={bucket} onClick={() => void choose(bucket)} disabled={!!chosen || !!saving} aria-pressed={selected}
              className={`rounded-lg py-3 font-score text-2xl font-bold ring-1 transition-colors ${
                selected ? 'bg-pitch text-white ring-pitch' : 'bg-white ring-line enabled:hover:bg-paper disabled:text-muted'}`}>
              {saving === bucket ? 'Saving' : bucket}
            </button>
          );
        })}
      </div>
      <p role="status" className="mt-2 min-h-6 text-sm">
        {problem ? <span className="font-semibold text-cherry">{problem}</span> : chosen ? 'Saved. Good luck!' : ''}
      </p>
      {mine.length > 0 && (
        <>
          <h3 className="mt-2 font-semibold">Your predictions</h3>
          <ul className="mt-1">
            {mine.slice(0, 5).map((p) => (
              <li key={p.id} className="flex justify-between gap-3 border-t border-line py-2 tabular-nums">
                <span>Over {p.over}: {p.bucket}</span>
                <span className={p.points ? 'font-semibold' : 'text-muted'}>
                  {{ OPEN: 'Waiting for the over', LOCKED: 'Being bowled', VOID: 'Not bowled',
                    SCORED: `${p.actualRuns} runs, +${p.points}` }[displayStatus(p, last)]}
                </span>
              </li>
            ))}
          </ul>
        </>
      )}
    </div>
  );
}
