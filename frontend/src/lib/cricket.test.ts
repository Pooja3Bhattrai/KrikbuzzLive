import { describe as group, expect, it } from 'vitest';
import type { Ball, Snapshot } from './api';
import { advance, bucketOf, chip, describe, displayStatus, groupOvers, inningsLabel, nextOpenOver, overdueCommentary, statsOf, withCommentary } from './cricket';

const ball = (over: Omit<Partial<Ball>, 'score'> & { score?: Partial<Ball['score']> } = {}): Ball => ({
  id: 1, matchId: 'demo', seq: 1, innings: 1, over: 1, ball: 1, deliveryType: 'LEGAL', legal: true, runs: 0, batterRuns: 0,
  extras: 0, wicket: false, dismissalType: null, dismissedPlayer: null, batter: 'Asha', nonStriker: 'Ben', bowler: 'Cara',
  battingTeam: 'A', commentary: null, commentaryStatus: 'PENDING', timestamp: '', ...over,
  score: { runs: 0, wickets: 0, overs: '0.1', legalBalls: 1, runRate: 0, target: null, ...over.score },
});
const start: Snapshot = {
  match: { id: 'demo', title: '', venue: '', teamA: 'A', teamB: 'B', oversPerInnings: 20, status: 'LIVE', simulated: true, lastSeq: 0,
    innings: { number: 1, battingTeam: 'A', bowlingTeam: 'B', runs: 0, wickets: 0, overs: '0.0', legalBalls: 0, extras: 0, runRate: 0, target: null, status: 'LIVE' } },
  batting: [], bowling: [], balls: [],
};

group('advance', () => {
  it('credits batter and bowler', () => {
    const next = advance(start, ball({ runs: 4, batterRuns: 4, score: { runs: 4 } }))!;
    expect(next.batting[0]).toMatchObject({ name: 'Asha', runs: 4, balls: 1, fours: 1, atCrease: true });
    expect(next.bowling).toEqual([{ name: 'Cara', overs: '0.1', runs: 4, wickets: 0 }]);
    expect(next.match.innings.runs).toBe(4);
  });
  it('a wide is not a ball faced but is charged to the bowler', () => {
    const next = advance(start, ball({ deliveryType: 'WIDE', legal: false, runs: 1, extras: 1 }))!;
    expect(next.batting[0]).toMatchObject({ runs: 0, balls: 0 });
    expect(next.bowling[0]).toMatchObject({ overs: '0.0', runs: 1 });
  });
  it('byes are not charged and a run out is not the bowler\'s wicket', () => {
    const next = advance(start, ball({ runs: 1, extras: 1, wicket: true, dismissalType: 'RUN_OUT', dismissedPlayer: 'Ben' }))!;
    expect(next.bowling[0]).toMatchObject({ overs: '0.1', runs: 0, wickets: 0 });
    expect(next.batting.find((b) => b.name === 'Ben')).toMatchObject({ out: true, atCrease: false });
  });
  it('ignores a ball that is already included', () => {
    const next = advance(start, ball({ runs: 1, batterRuns: 1 }))!;
    expect(advance(next, ball({ runs: 1, batterRuns: 1 }))).toBe(next);
  });
  it('refuses to guess when a ball is missing', () => {
    // Regression: ball 5 used to be added to a card that ended at ball 0, and balls 1 to 4 were never counted.
    expect(advance(start, ball({ seq: 5 }))).toBeNull();
    expect(advance(start, ball({ innings: 3 }))).toBeNull();
  });
  it('keeps the score, the figures and the ball list at the same ball', () => {
    const next = advance(start, ball({ runs: 4, batterRuns: 4, score: { runs: 4 } }))!;
    expect(next.match.lastSeq).toBe(1);
    expect(next.balls.map((b) => b.seq)).toEqual([1]);
    expect(start.balls).toEqual([]); // the old snapshot is untouched
  });
  it('starts a clean card with the first ball of the next innings', () => {
    const first = advance(start, ball({ runs: 4, batterRuns: 4, score: { runs: 4 } }))!;
    const next = advance(first, ball({ seq: 2, innings: 2, battingTeam: 'B', batter: 'Dan', nonStriker: 'Eve', bowler: 'Asha',
      deliveryType: 'WIDE', legal: false, runs: 1, extras: 1, score: { runs: 1, legalBalls: 0, overs: '0.0', target: 5 } }))!;
    expect(next.match.innings).toMatchObject({ number: 2, battingTeam: 'B', bowlingTeam: 'A', runs: 1, extras: 1, target: 5 });
    expect(next.batting.map((b) => b.name)).toEqual(['Dan', 'Eve']);
    expect(next.bowling).toEqual([{ name: 'Asha', overs: '0.0', runs: 1, wickets: 0 }]);
    expect(next.balls).toHaveLength(2);
  });
});

group('overs and predictions', () => {
  it('groups balls into overs, newest first', () => {
    const overs = groupOvers([ball({ runs: 1 }), ball({ seq: 2, runs: 4 }), ball({ seq: 3, over: 2, wicket: true }), ball({ seq: 4, innings: 2 })]);
    expect(overs.map((o) => [o.innings, o.over, o.runs, o.wickets])).toEqual([[2, 1, 0, 0], [1, 2, 0, 1], [1, 1, 5, 0]]);
  });
  it('finds the next over that can be predicted', () => {
    expect(nextOpenOver(ball({ over: 4 }), 20)).toEqual({ innings: 1, over: 5 });
    expect(nextOpenOver(ball({ over: 20 }), 20)).toEqual({ innings: 2, over: 1 });
    expect(nextOpenOver(ball({ over: 9, score: { wickets: 10 } }), 20)).toEqual({ innings: 2, over: 1 });
    expect(nextOpenOver(ball({ innings: 2, over: 9, score: { runs: 151, target: 151 } }), 20)).toEqual({ innings: 3, over: 1 });
  });
  it('shows a prediction as locked once its over has a ball', () => {
    const p = { id: 1, innings: 1, over: 5, bucket: '0-5', status: 'OPEN', actualRuns: null, points: null } as const;
    expect(displayStatus(p, ball({ over: 4 }))).toBe('OPEN');
    expect(displayStatus(p, ball({ over: 5 }))).toBe('LOCKED');
  });
  it('puts runs in the right bucket', () => {
    expect([0, 5, 6, 10, 11, 30].map(bucketOf)).toEqual(['0-5', '0-5', '6-10', '6-10', '11+', '11+']);
  });
});

group('words', () => {
  it('describes each kind of ball', () => {
    expect(describe(ball({ runs: 6, batterRuns: 6 }))).toBe('SIX!');
    expect(describe(ball({ runs: 1, batterRuns: 1 }))).toBe('1 run');
    expect(describe(ball({ wicket: true, dismissalType: 'LBW', dismissedPlayer: 'Asha' }))).toBe('OUT! Asha, LBW');
    expect(describe(ball({ deliveryType: 'NO_BALL', legal: false, runs: 5, batterRuns: 4, extras: 1 }))).toBe('No-ball, and 4 runs off the bat');
    expect(chip(ball({ deliveryType: 'WIDE', legal: false, runs: 5, extras: 5 }))).toEqual({ text: '5wd', kind: 'extra' });
  });
  it('names innings of the looping match', () => {
    expect(inningsLabel(3)).toEqual({ game: 2, half: '1st innings' });
    expect(inningsLabel(4)).toEqual({ game: 2, half: '2nd innings' });
  });
});

group('commentary', () => {
  const balls = Array.from({ length: 20 }, (_, i) => ball({ seq: i + 1, commentary: i === 2 ? null : 'said' }));
  it('fills in a missing line and never replaces one', () => {
    const next = withCommentary({ ...start, balls }, [{ seq: 3, text: 'late' }, { seq: 4, text: 'other' }, { seq: 99, text: 'x' }]);
    expect(next.balls[2]!.commentary).toBe('late');
    expect(next.balls[3]!.commentary).toBe('said');
  });
  it('notices a line that never came, but waits for recent ones', () => {
    expect(overdueCommentary(balls)).toBe(3);
    expect(overdueCommentary(balls.slice(0, 10))).toBeNull();
  });
});

it('statsOf counts one innings only', () => {
  const stats = statsOf([
    ball({ innings: 1, runs: 6, batterRuns: 6 }),
    ball({ innings: 2, runs: 4, batterRuns: 4 }),
    ball({ innings: 2, deliveryType: 'WIDE', legal: false, runs: 1, extras: 1 }),
    ball({ innings: 2, wicket: true, dismissalType: 'BOWLED', dismissedPlayer: 'Asha' }),
    ball({ innings: 2, over: 2, runs: 1, batterRuns: 1 }),
    ball({ innings: 2, over: 2 }),
  ], 2);
  expect(stats).toEqual({
    overs: [{ over: 1, runs: 5, wickets: 1 }, { over: 2, runs: 1, wickets: 0 }],
    dots: 2, singles: 1, twosAndThrees: 0, fours: 1, sixes: 0, boundaryRuns: 4, extras: 1, legalBalls: 4,
    partnership: { runs: 1, balls: 2 },
  });
});
