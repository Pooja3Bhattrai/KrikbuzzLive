import type { Ball } from '../lib/api';
import { describe, groupOvers, inningsLabel } from '../lib/cricket';
import { BallChip } from './ui';

export function Commentary({ balls }: { balls: Ball[] }) {
  if (balls.length === 0) return <p className="p-6 text-muted">No balls yet. They will appear here as they are bowled.</p>;
  return (
    <ol>
      {groupOvers(balls).slice(0, 12).map((over) => (
        <li key={`${over.innings}.${over.over}`}>
          <h3 className="flex justify-between gap-3 bg-paper px-4 py-2 font-semibold">
            <span>Over {over.over} <span className="font-normal text-muted">{over.battingTeam}, {inningsLabel(over.innings).half}</span></span>
            <span className="whitespace-nowrap tabular-nums">
              {over.runs} {over.runs === 1 ? 'run' : 'runs'}{over.wickets > 0 && `, ${over.wickets} wkt`}
            </span>
          </h3>
          <ol>
            {[...over.balls].reverse().map((ball) => (
              <li key={ball.seq} data-seq={ball.seq} className="flex animate-arrive items-start gap-3 border-t border-line px-4 py-3">
                <span className="w-10 shrink-0 pt-1 text-muted tabular-nums">{ball.over - 1}.{ball.ball}</span>
                <BallChip ball={ball} />
                <p className="pt-1">
                  <span className="text-muted">{ball.bowler} to {ball.batter}: </span>
                  <span className={ball.wicket || ball.batterRuns >= 4 ? 'font-semibold' : ''}>{ball.wicket || !ball.commentary ? describe(ball) : ball.commentary}</span>
                  {ball.wicket && ball.commentary && <span className="block">{ball.commentary}</span>}
                </p>
              </li>
            ))}
          </ol>
        </li>
      ))}
    </ol>
  );
}
