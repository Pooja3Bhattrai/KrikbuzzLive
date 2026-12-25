import type { Ball, Bowler, Bucket, Match, OverRef, Prediction, Scorecard, Snapshot } from './api';
import { BUCKETS } from './api';

/** Pure functions: the same input always gives the same output. Tested in cricket.test.ts. */

const oversText = (legalBalls: number) => `${Math.floor(legalBalls / 6)}.${legalBalls % 6}`;
const legalBallsOf = (overs: string) => {
  const [whole = '0', part = '0'] = overs.split('.');
  return Number(whole) * 6 + Number(part);
};

/** Short label for the coloured chip. */
export function chip(ball: Ball): { text: string; kind: 'wicket' | 'six' | 'four' | 'extra' | 'dot' | 'runs' } {
  if (ball.wicket) return { text: 'W', kind: 'wicket' };
  if (ball.deliveryType === 'WIDE') return { text: ball.runs > 1 ? `${ball.runs}wd` : 'wd', kind: 'extra' };
  if (ball.deliveryType === 'NO_BALL') return { text: ball.runs > 1 ? `${ball.runs}nb` : 'nb', kind: 'extra' };
  if (ball.batterRuns === 6) return { text: '6', kind: 'six' };
  if (ball.batterRuns === 4) return { text: '4', kind: 'four' };
  if (ball.runs === 0) return { text: '0', kind: 'dot' };
  return { text: String(ball.runs), kind: ball.extras ? 'extra' : 'runs' };
}

const plural = (n: number, word: string) => `${n} ${word}${n === 1 ? '' : 's'}`;

/** What happened, in words, using only facts from the ball. */
export function describe(ball: Ball): string {
  if (ball.wicket) {
    const how = (ball.dismissalType ?? '').toLowerCase().replace('_', ' ').replace('lbw', 'LBW');
    return `OUT! ${ball.dismissedPlayer}, ${how}${ball.runs ? ` (${plural(ball.runs, 'run')})` : ''}`;
  }
  if (ball.deliveryType === 'WIDE') return ball.runs > 1 ? `${ball.runs} wides` : 'Wide';
  if (ball.deliveryType === 'NO_BALL') return ball.batterRuns ? `No-ball, and ${plural(ball.batterRuns, 'run')} off the bat` : 'No-ball';
  if (ball.extras) return `${plural(ball.extras, 'run')} in extras, not off the bat`;
  if (ball.batterRuns === 6) return 'SIX!';
  if (ball.batterRuns === 4) return 'FOUR!';
  return ball.runs ? plural(ball.runs, 'run') : 'No run';
}

/** Which game of the looping demo, and which half of it. Innings 3 is the first innings of game 2. */
export function inningsLabel(number: number) {
  return { game: Math.ceil(number / 2), half: number % 2 === 1 ? '1st innings' : '2nd innings' };
}

/** Adds commentary lines to the balls they belong to. Lines for balls that are not shown are ignored. */
export function withCommentary(now: Snapshot, lines: { seq: number; text: string | null }[]): Snapshot {
  const bySeq = new Map(lines.map((l) => [l.seq, l.text]));
  return { ...now, balls: now.balls.map((b) => (b.commentary === null && bySeq.get(b.seq) ? { ...b, commentary: bySeq.get(b.seq)! } : b)) };
}

/**
 * Commentary messages are not replayed, so one can be lost, for example during a reconnect. Returns the first ball that has
 * waited far too long for its line, or null. The server gives every ball a line within about 20 seconds.
 */
export function overdueCommentary(balls: Ball[], patience = 14): number | null {
  return balls.slice(0, -patience).find((b) => b.commentary === null)?.seq ?? null;
}

export type OverRuns = { over: number; runs: number; wickets: number };
export type Stats = {
  overs: OverRuns[]; dots: number; singles: number; twosAndThrees: number; fours: number; sixes: number; extras: number;
  legalBalls: number; boundaryRuns: number; partnership: { runs: number; balls: number };
};

/** Figures of one innings, from its balls. All of an innings is always in the ball list, so nothing has to be requested. */
export function statsOf(all: Ball[], innings: number): Stats {
  const balls = all.filter((b) => b.innings === innings);
  const count = (test: (b: Ball) => boolean) => balls.filter(test).length;
  const partnership = balls.slice(balls.findLastIndex((b) => b.wicket) + 1);
  const fours = count((b) => b.batterRuns === 4);
  const sixes = count((b) => b.batterRuns === 6);
  return {
    overs: groupOvers(balls).reverse().map(({ over, runs, wickets }) => ({ over, runs, wickets })),
    dots: count((b) => b.legal && b.runs === 0),
    singles: count((b) => b.batterRuns === 1),
    twosAndThrees: count((b) => b.batterRuns === 2 || b.batterRuns === 3),
    fours, sixes, boundaryRuns: fours * 4 + sixes * 6,
    extras: balls.reduce((sum, b) => sum + b.extras, 0),
    legalBalls: count((b) => b.legal),
    partnership: {
      runs: partnership.reduce((sum, b) => sum + b.runs, 0),
      balls: partnership.filter((b) => b.legal).length,
    },
  };
}

const BALLS_KEPT = 400; // about three innings

/**
 * Moves the whole page forward by one ball: score, batting, bowling and ball list together, never one without the others.
 * Returns null if this ball does not directly follow the snapshot. Guessing would make the figures wrong until the end of
 * the innings, so the caller must load a new snapshot instead.
 */
export function advance(now: Snapshot, ball: Ball): Snapshot | null {
  const { number } = now.match.innings;
  if (ball.seq <= now.match.lastSeq) return now; // already included
  if (ball.seq !== now.match.lastSeq + 1 || ball.innings < number || ball.innings > number + 1) return null;
  const card = ball.innings === number ? now : nextInnings(now, ball);
  return { ...applyBall(card, ball), balls: [...now.balls, ball].slice(-BALLS_KEPT) };
}

/** An empty card for the innings that this ball starts. No request needed, so an innings break causes no rush on the server. */
function nextInnings({ match }: Scorecard, first: Ball): Scorecard {
  return {
    match: {
      ...match,
      innings: {
        number: first.innings, battingTeam: first.battingTeam,
        bowlingTeam: first.battingTeam === match.teamA ? match.teamB : match.teamA,
        runs: 0, wickets: 0, overs: '0.0', legalBalls: 0, extras: 0, runRate: 0, target: first.score.target, status: 'LIVE',
      },
    },
    batting: [],
    bowling: [],
  };
}

function applyBall(card: Scorecard, ball: Ball): Scorecard {
  const innings = card.match.innings;

  const batting = card.batting.map((b) => ({ ...b, atCrease: false, onStrike: false }));
  for (const name of [ball.batter, ball.nonStriker]) {
    if (!batting.some((b) => b.name === name)) {
      batting.push({ name, runs: 0, balls: 0, fours: 0, sixes: 0, out: false, atCrease: false, onStrike: false });
    }
  }
  for (const b of batting) {
    if (b.name === ball.batter) {
      b.runs += ball.batterRuns;
      b.balls += ball.deliveryType === 'WIDE' ? 0 : 1;
      b.fours += ball.batterRuns === 4 ? 1 : 0;
      b.sixes += ball.batterRuns === 6 ? 1 : 0;
    }
    if (b.name === ball.dismissedPlayer) b.out = true;
    b.atCrease = !b.out && (b.name === ball.batter || b.name === ball.nonStriker);
  }

  // Byes and leg byes are not the bowler's fault, and a run out is not the bowler's wicket.
  const charged = ball.batterRuns + (ball.legal ? 0 : ball.extras);
  const wicket = ball.wicket && ball.dismissalType !== 'RUN_OUT' ? 1 : 0;
  const before: Bowler = card.bowling.find((b) => b.name === ball.bowler) ?? { name: ball.bowler, overs: '0.0', runs: 0, wickets: 0 };
  const after: Bowler = {
    name: ball.bowler,
    overs: oversText(legalBallsOf(before.overs) + (ball.legal ? 1 : 0)),
    runs: before.runs + charged,
    wickets: before.wickets + wicket,
  };
  const bowling = card.bowling.includes(before)
    ? card.bowling.map((b) => (b === before ? after : b))
    : [...card.bowling, after];

  const match: Match = {
    ...card.match,
    lastSeq: ball.seq,
    innings: { ...innings, ...ball.score, extras: innings.extras + ball.extras },
  };
  return { match, batting, bowling };
}

export type Over = { innings: number; over: number; battingTeam: string; balls: Ball[]; runs: number; wickets: number };

/** Groups balls (oldest first) into overs, newest over first. */
export function groupOvers(balls: Ball[]): Over[] {
  const overs: Over[] = [];
  for (const ball of balls) {
    let current = overs.at(-1);
    if (!current || current.innings !== ball.innings || current.over !== ball.over) {
      current = { innings: ball.innings, over: ball.over, battingTeam: ball.battingTeam, balls: [], runs: 0, wickets: 0 };
      overs.push(current);
    }
    current.balls.push(ball);
    current.runs += ball.runs;
    current.wickets += ball.wicket ? 1 : 0;
  }
  return overs.reverse();
}

/** The first over that can still be predicted after this ball. The server has the final say. */
export function nextOpenOver(last: Ball, oversPerInnings: number): OverRef {
  const { score } = last;
  const inningsOver = score.wickets === 10 || score.legalBalls >= oversPerInnings * 6
    || (score.target !== null && score.runs >= score.target);
  if (inningsOver || last.over >= oversPerInnings) return { innings: last.innings + 1, over: 1 };
  return { innings: last.innings, over: last.over + 1 };
}

/** An open prediction becomes locked as soon as its over has a ball, without asking the server. */
export function displayStatus(p: Prediction, last: Ball | undefined): Prediction['status'] {
  const started = last && (last.innings > p.innings || (last.innings === p.innings && last.over >= p.over));
  return p.status === 'OPEN' && started ? 'LOCKED' : p.status;
}

export const bucketOf = (runs: number): Bucket => BUCKETS[runs <= 5 ? 0 : runs <= 10 ? 1 : 2];
