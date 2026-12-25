import type { Snapshot } from '../lib/api';
import { type OverRuns, statsOf } from '../lib/cricket';

export function StatsView({ snapshot }: { snapshot: Snapshot }) {
  const { match, balls } = snapshot;
  const stats = statsOf(balls, match.innings.number);
  if (stats.legalBalls + stats.extras === 0) return <p className="p-6 text-muted">A new innings is starting. Figures appear with its first ball.</p>;
  const share = (n: number, of: number) => `${of ? Math.round((n * 100) / of) : 0}%`;
  const rows: [string, string][] = [
    ['Current partnership', `${stats.partnership.runs} off ${stats.partnership.balls}`],
    ['Runs from boundaries', `${stats.boundaryRuns} (${share(stats.boundaryRuns, match.innings.runs)})`],
    ['Dot balls', `${stats.dots} (${share(stats.dots, stats.legalBalls)})`],
    ['Singles', String(stats.singles)],
    ['Twos and threes', String(stats.twosAndThrees)],
    ['Fours', String(stats.fours)],
    ['Sixes', String(stats.sixes)],
    ['Extras', String(stats.extras)],
  ];
  return (
    <div className="p-4">
      <h3 className="font-semibold">Runs in each over, {match.innings.battingTeam}</h3>
      <OverChart overs={stats.overs} total={match.oversPerInnings} />
      <dl className="mt-6 grid gap-x-8 sm:grid-cols-2">
        {rows.map(([name, value]) => (
          <div key={name} className="flex justify-between gap-3 border-t border-line py-2">
            <dt>{name}</dt><dd className="font-semibold tabular-nums">{value}</dd>
          </div>
        ))}
      </dl>
    </div>
  );
}

function OverChart({ overs, total }: { overs: OverRuns[]; total: number }) {
  const top = Math.max(12, ...overs.map((o) => o.runs));
  const byOver = new Map(overs.map((o) => [o.over, o]));
  return (
    <>
      <ol className="mt-3 flex h-44 items-end gap-0.5 sm:gap-1" aria-label="Runs in each over">
        {Array.from({ length: total }, (_, i) => {
          const over = byOver.get(i + 1);
          return (
            <li key={i} className="flex h-full min-w-0 flex-1 flex-col items-center justify-end text-xs tabular-nums">
              {over && (
                <>
                  <span className="sr-only">Over {over.over}: {over.runs} runs{over.wickets > 0 && `, ${over.wickets} wickets`}</span>
                  <span aria-hidden className="flex flex-col items-center gap-0.5">
                    {Array.from({ length: over.wickets }, (_, w) => <span key={w} className="size-1.5 rounded-full bg-cherry" />)}
                    {over.runs}
                  </span>
                  <span aria-hidden className="w-full rounded-t bg-pitch" style={{ height: `${(over.runs / top) * 72}%` }} />
                </>
              )}
              <span aria-hidden className="w-full border-t border-line pt-1 text-center text-muted">{i + 1}</span>
            </li>
          );
        })}
      </ol>
      <p aria-hidden className="mt-1 flex items-center gap-1.5 text-sm text-muted"><span className="size-1.5 rounded-full bg-cherry" /> Wicket</p>
    </>
  );
}
