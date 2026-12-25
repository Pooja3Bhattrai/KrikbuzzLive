import { type KeyboardEvent, type ReactNode, useCallback, useEffect, useState } from 'react';
import { useParams } from 'react-router-dom';
import { Commentary } from '../components/Commentary';
import { LeaderboardPanel } from '../components/LeaderboardPanel';
import { PredictPanel } from '../components/PredictPanel';
import { Scoreboard } from '../components/Scoreboard';
import { ScorecardTables } from '../components/ScorecardTables';
import { ErrorBox, Skeleton } from '../components/ui';
import { useMatch } from '../lib/useMatch';

const WIDE = '(min-width: 64rem)';

function useWideScreen() {
  const [wide, setWide] = useState(() => matchMedia(WIDE).matches);
  useEffect(() => {
    const query = matchMedia(WIDE);
    const update = () => setWide(query.matches);
    query.addEventListener('change', update);
    return () => query.removeEventListener('change', update);
  }, []);
  return wide;
}

export function MatchPage() {
  const { id = '' } = useParams();
  const { snapshot, status, error, leaderboard, retry } = useMatch(id);
  const wide = useWideScreen();
  const [tab, setTab] = useState('live');
  const [scoredVersion, setScoredVersion] = useState(0);
  const onScored = useCallback(() => setScoredVersion((v) => v + 1), []);

  useEffect(() => {
    if (!snapshot) return;
    const { battingTeam, runs, wickets } = snapshot.match.innings;
    document.title = `${runs}/${wickets} ${battingTeam} | Krikbuzz Live`;
    return () => { document.title = 'Krikbuzz Live'; };
  }, [snapshot]);

  if (error) return <div className="mx-auto max-w-6xl px-4 py-10"><ErrorBox message={error} onRetry={retry} /></div>;
  if (!snapshot) {
    return (
      <div role="status" className="mx-auto grid max-w-6xl gap-4 px-4 py-6">
        <span className="sr-only">Loading the match</span>
        <Skeleton className="h-56" /><Skeleton className="h-80" />
      </div>
    );
  }

  const { match, balls } = snapshot;
  const fanZone = (
    <div className="grid gap-4">
      <PredictPanel match={match} last={balls.at(-1)} scored={leaderboard} onScored={onScored} />
      <LeaderboardPanel matchId={id} live={leaderboard} version={scoredVersion} />
    </div>
  );
  const tabs: Record<string, { label: string; content: ReactNode }> = {
    live: { label: 'Ball by ball', content: <Commentary balls={balls} /> },
    card: { label: 'Scorecard', content: <ScorecardTables card={snapshot} /> },
    ...(wide ? {} : { predict: { label: 'Predict', content: fanZone } }),
  };
  const active = tabs[tab] ? tab : 'live';

  return (
    <>
      <Scoreboard snapshot={snapshot} status={status} />
      <div className="mx-auto grid max-w-6xl items-start gap-4 px-4 py-4 lg:grid-cols-[1fr_22rem]">
        <div>
          <Tabs tabs={tabs} active={active} onChange={setTab} />
          <div role="tabpanel" id="panel" aria-labelledby={`tab-${active}`} tabIndex={0}
            className={active === 'predict' ? 'pt-4' : 'overflow-hidden rounded-b-lg bg-white ring-1 ring-line'}>
            {tabs[active]!.content}
          </div>
        </div>
        {wide && fanZone}
      </div>
    </>
  );
}

function Tabs({ tabs, active, onChange }: { tabs: Record<string, { label: string }>; active: string; onChange: (id: string) => void }) {
  const ids = Object.keys(tabs);
  function onKey(e: KeyboardEvent) {
    const step = { ArrowRight: 1, ArrowLeft: -1 }[e.key];
    if (!step) return;
    const next = ids[(ids.indexOf(active) + step + ids.length) % ids.length]!;
    onChange(next);
    document.getElementById(`tab-${next}`)?.focus();
  }
  return (
    <div role="tablist" aria-label="Match details" onKeyDown={onKey} className="flex">
      {ids.map((id) => (
        <button key={id} id={`tab-${id}`} role="tab" aria-selected={id === active} aria-controls="panel" tabIndex={id === active ? 0 : -1}
          onClick={() => onChange(id)}
          className={`flex-1 border-b-4 px-3 py-2.5 font-semibold sm:flex-none sm:px-5 ${
            id === active ? 'border-cherry text-ink' : 'border-transparent text-muted hover:text-ink'}`}>
          {tabs[id]!.label}
        </button>
      ))}
    </div>
  );
}
