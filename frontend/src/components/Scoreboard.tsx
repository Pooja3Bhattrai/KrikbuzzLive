import type { Snapshot } from '../lib/api';
import { describe, inningsLabel } from '../lib/cricket';
import type { MatchState } from '../lib/useMatch';
import { BallChip, LiveBadge } from './ui';

function Connection({ status, savedAt }: Pick<MatchState, 'status' | 'savedAt'>) {
  if (status === 'live') return <LiveBadge />;
  if (savedAt) {
    const when = new Date(savedAt).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' });
    return <span className="rounded bg-[#fbeecb] px-2 py-0.5 text-sm font-semibold text-extra">Not live. This is the score you last saw, {when}.</span>;
  }
  const text = {
    connecting: 'Connecting…',
    reconnecting: 'Reconnecting. You will get every ball you missed.',
    offline: 'You are offline. The score continues when you are back.',
  }[status];
  return <span className="rounded bg-[#fbeecb] px-2 py-0.5 text-sm font-semibold text-extra">{text}</span>;
}

export function Scoreboard({ snapshot, status, savedAt }: { snapshot: Snapshot } & Pick<MatchState, 'status' | 'savedAt'>) {
  const { match, batting, bowling, balls } = snapshot;
  const innings = match.innings;
  // Between innings the newest ball still belongs to the previous one, so it must not appear under the new score.
  const newest = balls.at(-1);
  const last = newest?.innings === innings.number ? newest : undefined;
  const label = inningsLabel(innings.number);
  const thisOver = balls.filter((b) => b.innings === last?.innings && b.over === last.over);
  const bowler = last && bowling.find((b) => b.name === last.bowler);
  const runsNeeded = innings.target === null ? null : innings.target - innings.runs;
  const ballsLeft = match.oversPerInnings * 6 - innings.legalBalls;

  return (
    <section aria-label="Scoreboard" className="on-pitch bg-pitch text-white">
      <div className="mx-auto grid max-w-6xl gap-x-12 gap-y-5 px-4 pb-6 pt-4 lg:grid-cols-[auto_1fr]">
        <div>
          <div role="status" className="min-h-7">
            <Connection status={status} savedAt={savedAt} />
          </div>
          <h1 className="mt-3 text-lg font-semibold">{innings.battingTeam}</h1>
          <p className="flex items-baseline gap-3 font-score font-bold leading-none">
            <span key={`${innings.runs}/${innings.wickets}`} data-testid="score" className="animate-bump text-7xl tabular-nums sm:text-8xl">
              {innings.runs}/{innings.wickets}
            </span>
            <span data-testid="overs" className="text-3xl text-mint tabular-nums">{innings.overs} ov</span>
          </p>
          <p className="mt-2 text-mint">
            {label.half} v {innings.bowlingTeam}, game {label.game}. Run rate {innings.runRate.toFixed(2)}
          </p>
          {runsNeeded !== null && runsNeeded > 0 && (
            <p className="mt-1 font-semibold">Need {runsNeeded} from {ballsLeft} balls (target {innings.target})</p>
          )}
        </div>
        <div className="self-end">
          <table className="w-full max-w-xl text-left tabular-nums">
            <caption className="sr-only">Players in the middle</caption>
            <tbody>
              {batting.filter((b) => b.atCrease).map((b) => (
                <tr key={b.name} className="border-b border-pitch-soft">
                  <th scope="row" className="py-1.5 font-semibold">{b.name}</th>
                  <td className="py-1.5 text-right"><b>{b.runs}</b> <span className="text-mint">off {b.balls}</span></td>
                </tr>
              ))}
              {bowler && (
                <tr>
                  <th scope="row" className="py-1.5 font-semibold">{bowler.name} <span className="font-normal text-mint">bowling</span></th>
                  <td className="py-1.5 text-right"><b>{bowler.wickets}/{bowler.runs}</b> <span className="text-mint">in {bowler.overs}</span></td>
                </tr>
              )}
            </tbody>
          </table>
          {last && (
            <div className="mt-3 flex flex-wrap items-center gap-1.5">
              <span className="mr-1 text-mint">Over {last.over}</span>
              {thisOver.map((b) => <span key={b.seq} className="animate-arrive"><BallChip ball={b} /></span>)}
            </div>
          )}
        </div>
      </div>
      {/* Every ball would flood a screen reader, so only wickets are spoken. */}
      <p aria-live="polite" className="sr-only">
        {newest?.wicket ? `${describe(newest)}. ${newest.battingTeam} ${newest.score.runs} for ${newest.score.wickets}.` : ''}
      </p>
    </section>
  );
}
