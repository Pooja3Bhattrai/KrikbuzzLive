import type { Scorecard } from '../lib/api';

const head = 'px-2 py-2 text-right font-semibold text-muted first:pl-4 first:text-left last:pr-4';
const cell = 'px-2 py-2 text-right first:pl-4 first:text-left last:pr-4';

export function ScorecardTables({ card }: { card: Scorecard }) {
  const { batting, bowling, match } = card;
  return (
    <div className="overflow-x-auto pb-2 tabular-nums">
      <table className="w-full">
        <caption className="px-4 pt-4 text-left font-semibold">{match.innings.battingTeam} batting</caption>
        <thead>
          <tr>{['Batter', 'R', 'B', '4s', '6s', 'SR'].map((h) => <th key={h} scope="col" className={head}>{h}</th>)}</tr>
        </thead>
        <tbody>
          {batting.map((b) => (
            <tr key={b.name} className="border-t border-line">
              <th scope="row" className={`${cell} font-normal`}>
                <span className={b.atCrease ? 'font-semibold' : ''}>{b.name}</span>
                <span className="block text-sm text-muted">{b.out ? 'out' : b.atCrease ? 'batting' : 'not out'}</span>
              </th>
              <td className={`${cell} font-semibold`}>{b.runs}</td>
              <td className={cell}>{b.balls}</td>
              <td className={cell}>{b.fours}</td>
              <td className={cell}>{b.sixes}</td>
              <td className={cell}>{b.balls ? ((b.runs * 100) / b.balls).toFixed(1) : '–'}</td>
            </tr>
          ))}
          <tr className="border-t border-line">
            <th scope="row" className={`${cell} font-normal`}>Extras</th>
            <td className={`${cell} font-semibold`}>{match.innings.extras}</td>
            <td colSpan={4} />
          </tr>
        </tbody>
      </table>
      <table className="mt-4 w-full">
        <caption className="px-4 pt-2 text-left font-semibold">{match.innings.bowlingTeam} bowling</caption>
        <thead>
          <tr>{['Bowler', 'Overs', 'Runs', 'Wickets'].map((h) => <th key={h} scope="col" className={head}>{h}</th>)}</tr>
        </thead>
        <tbody>
          {bowling.map((b) => (
            <tr key={b.name} className="border-t border-line">
              <th scope="row" className={`${cell} font-normal`}>{b.name}</th>
              <td className={cell}>{b.overs}</td>
              <td className={cell}>{b.runs}</td>
              <td className={`${cell} font-semibold`}>{b.wickets}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
