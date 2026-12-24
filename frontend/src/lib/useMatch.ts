import { useCallback, useEffect, useRef, useState } from 'react';
import { api, type Ball, type Scorecard } from './api';
import { applyBall } from './cricket';
import { type FeedStatus, type LeaderboardMessage, MatchFeed } from './feed';

const BALLS_LOADED = 200; // more than one whole innings
const BALLS_KEPT = 400;

export type MatchState = {
  card: Scorecard | null;
  /** Oldest first. */
  balls: Ball[];
  status: FeedStatus | 'offline';
  error: string | null;
  leaderboard: LeaderboardMessage | null;
  retry: () => void;
};

/** Loads a match over REST, then keeps it current over the WebSocket. */
export function useMatch(id: string): MatchState {
  const [card, setCard] = useState<Scorecard | null>(null);
  const [balls, setBalls] = useState<Ball[]>([]);
  const [status, setStatus] = useState<FeedStatus>('connecting');
  const [online, setOnline] = useState(navigator.onLine);
  const [error, setError] = useState<string | null>(null);
  const [leaderboard, setLeaderboard] = useState<LeaderboardMessage | null>(null);
  const [attempt, setAttempt] = useState(0);
  const cardRef = useRef<Scorecard | null>(null);

  useEffect(() => {
    let active = true;
    let feed: MatchFeed | null = null;
    let pending: Ball[] | null = null; // balls that arrive while a new scorecard is being fetched

    const show = (next: Scorecard) => { cardRef.current = next; setCard(next); };

    async function refreshCard() {
      pending = [];
      try {
        let fresh = await api.scorecard(id);
        if (!active) return;
        const waiting: Ball[] = pending;
        pending = null;
        for (const ball of waiting) fresh = applyBall(fresh, ball) ?? fresh;
        show(fresh);
      } catch {
        pending = null; // the next ball of the new innings tries again
      }
    }

    function onBall(ball: Ball) {
      setBalls((known) => [...known, ball].slice(-BALLS_KEPT));
      if (pending) { pending.push(ball); return; }
      const next = cardRef.current && applyBall(cardRef.current, ball);
      if (next) show(next);
      else void refreshCard(); // a new innings has started
    }

    async function load() {
      setError(null);
      try {
        const [scorecard, latest] = await Promise.all([api.scorecard(id), api.latestBalls(id, BALLS_LOADED)]);
        if (!active) return;
        show(scorecard);
        setBalls(latest.balls);
        // Start the live feed where the list ends. applyBall ignores what the scorecard already includes.
        feed = new MatchFeed(id, latest.balls.at(-1)?.seq ?? 0, { onBall, onLeaderboard: setLeaderboard, onStatus: setStatus });
        feed.start();
      } catch (e) {
        if (active) setError(e instanceof Error ? e.message : 'Something went wrong');
      }
    }

    const wentOnline = () => { setOnline(true); feed?.reconnectNow(); };
    const wentOffline = () => setOnline(false);
    window.addEventListener('online', wentOnline);
    window.addEventListener('offline', wentOffline);
    void load();
    return () => {
      active = false;
      feed?.stop();
      window.removeEventListener('online', wentOnline);
      window.removeEventListener('offline', wentOffline);
    };
  }, [id, attempt]);

  const retry = useCallback(() => setAttempt((n) => n + 1), []);
  return { card, balls, status: online ? status : 'offline', error, leaderboard, retry };
}
