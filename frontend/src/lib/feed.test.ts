import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { MatchFeed, SILENCE_LIMIT_MS } from './feed';

class FakeSocket {
  static all: FakeSocket[] = [];
  onopen: (() => void) | null = null;
  onmessage: ((e: { data: string }) => void) | null = null;
  onclose: (() => void) | null = null;
  closed = false;
  constructor(readonly url: string) { FakeSocket.all.push(this); }
  close() { this.closed = true; }
  ball(seq: number) { this.onmessage?.({ data: JSON.stringify({ type: 'ball', seq, data: { seq } }) }); }
}
const latest = () => FakeSocket.all.at(-1)!;

let balls: number[];
let statuses: string[];
let feed: MatchFeed;

beforeEach(() => {
  vi.useFakeTimers();
  vi.stubGlobal('WebSocket', FakeSocket);
  FakeSocket.all = [];
  balls = [];
  statuses = [];
  feed = new MatchFeed('demo', 100, {
    onBall: (b) => balls.push(b.seq), onLeaderboard: () => {}, onChat: () => {}, onCommentary: () => {}, onSummary: () => {}, onStatus: (s) => statuses.push(s),
  }, 'ws://test');
  feed.start();
  latest().onopen?.();
});
afterEach(() => { feed.stop(); vi.useRealTimers(); vi.unstubAllGlobals(); });

it('reconnects from the last ball it received', () => {
  latest().ball(101);
  latest().ball(102);
  latest().onclose?.();
  vi.advanceTimersByTime(1000);
  expect(FakeSocket.all).toHaveLength(2);
  expect(latest().url).toBe('ws://test/ws?matchId=demo&since=102');
  latest().onopen?.();
  latest().ball(103);
  expect(balls).toEqual([101, 102, 103]);
  expect(statuses).toEqual(['connecting', 'live', 'reconnecting', 'live']);
});

it('ignores balls it already has', () => {
  [101, 101, 100, 102].forEach((seq) => latest().ball(seq));
  expect(balls).toEqual([101, 102]);
});

it('asks again if a ball is missing instead of skipping it', () => {
  latest().ball(101);
  latest().ball(103);
  expect(balls).toEqual([101]);
  vi.advanceTimersByTime(1000);
  expect(latest().url).toContain('since=101');
});

it('treats a long silence as a dead connection', () => {
  const first = latest();
  vi.advanceTimersByTime(SILENCE_LIMIT_MS - 1000);
  first.onmessage?.({ data: '{"type":"heartbeat","seq":100}' });
  vi.advanceTimersByTime(SILENCE_LIMIT_MS - 1000);
  expect(first.closed).toBe(false);
  vi.advanceTimersByTime(2000);
  expect(first.closed).toBe(true);
  expect(FakeSocket.all.length).toBeGreaterThanOrEqual(2);
});

it('waits longer after each failure and stops when told to', () => {
  for (let i = 0; i < 8; i++) { latest().onclose?.(); vi.advanceTimersByTime(10_000); }
  const attempts = FakeSocket.all.length;
  latest().onclose?.();
  vi.advanceTimersByTime(4000); // the wait is now between 5 and 10 s
  expect(FakeSocket.all).toHaveLength(attempts);
  feed.stop();
  vi.advanceTimersByTime(60_000);
  expect(FakeSocket.all).toHaveLength(attempts);
});
