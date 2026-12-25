import { useEffect, useState } from 'react';
import { api, type Summary } from '../lib/api';
import { inningsLabel } from '../lib/cricket';

/** The innings that finished last. Extra reading, so if it cannot be loaded the page simply goes without it. */
export function SummaryCard({ matchId, live }: { matchId: string; live: Summary | null }) {
  const [loaded, setLoaded] = useState<Summary | null>(null);
  useEffect(() => {
    let active = true;
    api.summary(matchId).then((r) => { if (active) setLoaded(r.summary); }, () => {});
    return () => { active = false; };
  }, [matchId]);
  const summary = live ?? loaded;
  if (!summary) return null;
  const label = inningsLabel(summary.innings);
  return (
    <details className="mb-4 rounded-lg bg-white ring-1 ring-line">
      <summary className="cursor-pointer px-4 py-3 font-semibold">
        Last innings: {summary.battingTeam} {summary.runs}/{summary.wickets} ({summary.overs} ov)
      </summary>
      <div className="border-t border-line px-4 py-3">
        <p className="text-muted">Game {label.game}, {label.half}</p>
        <p className="mt-1">{summary.text}</p>
        <ul className="mt-2 list-disc pl-5">{summary.highlights.map((h) => <li key={h}>{h}</li>)}</ul>
      </div>
    </details>
  );
}
