import { useCallback, useEffect, useState } from 'react';
import { api, type Leaderboard, type LeaderboardRow } from '../lib/api';
import { useAuth } from '../lib/auth';
import type { LeaderboardMessage } from '../lib/feed';
import { ErrorBox, Panel, Skeleton } from './ui';

const SIZE = 10; // the live message carries the same number of rows

/** @param version changes when the caller's own points may have changed */
export function LeaderboardPanel({ matchId, live, version }: { matchId: string; live: LeaderboardMessage | null; version: number }) {
  const { user } = useAuth();
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Leaderboard | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setData(await api.leaderboard(matchId, page, SIZE));
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Something went wrong');
    }
  }, [matchId, page]);
  useEffect(() => { void load(); }, [load, version, user?.id]);

  // The first page updates from the message itself, so an over ending does not make every fan send a request.
  useEffect(() => {
    if (live && page === 0) {
      setData((d) => d && { ...d, leaderboard: live.leaderboard, total: Math.max(d.total, live.leaderboard.length) });
    }
  }, [live, page]);

  const pages = data ? Math.ceil(data.total / SIZE) : 0;
  const button = 'rounded px-3 py-1.5 font-semibold ring-1 ring-line enabled:hover:bg-paper disabled:text-muted';
  return (
    <Panel title="Leaderboard">
      {error && !data ? <div className="p-4"><ErrorBox message={error} onRetry={load} /></div>
        : !data ? <div className="p-4"><Skeleton className="h-40" /></div>
          : data.leaderboard.length === 0 ? <p className="p-4 text-muted">Nobody has scored yet. Predict an over to be first.</p>
            : (
              <>
                <table className="w-full tabular-nums">
                  <thead className="sr-only"><tr><th>Rank</th><th>Fan</th><th>Points</th></tr></thead>
                  <tbody>
                    {data.leaderboard.map((row, i) => <Row key={`${row.rank}-${row.name}-${i}`} row={row} />)}
                  </tbody>
                  {data.you && (
                    <tfoot className="border-t-2 border-pitch bg-[#e7f1eb]"><Row row={{ ...data.you, name: `You (${data.you.name})` }} /></tfoot>
                  )}
                </table>
                {pages > 1 && (
                  <div className="flex items-center justify-between gap-2 border-t border-line p-3">
                    <button className={button} disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
                    <span className="text-muted">Page {page + 1} of {pages}</span>
                    <button className={button} disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>Next</button>
                  </div>
                )}
              </>
            )}
    </Panel>
  );
}

function Row({ row }: { row: LeaderboardRow }) {
  return (
    <tr className="border-t border-line first:border-t-0">
      <td className="w-12 py-2 pl-4 font-score text-xl font-bold">{row.rank}</td>
      <td className="max-w-0 truncate py-2 pr-2">{row.name}</td>
      <td className="w-20 py-2 pr-4 text-right"><b>{row.points}</b> <span className="text-sm text-muted">pts</span></td>
    </tr>
  );
}
