import { useCallback, useEffect, useState } from 'react';
import { api, type Ball, type Snapshot } from './api';
import { advance } from './cricket';
import { type FeedStatus, type LeaderboardMessage, MatchFeed } from './feed';

const BALLS_LOADED = 200; // more than one whole innings

export type MatchState = {
  /** Score, batting, bowling and balls, always from the same moment. Null until loaded. */
  snapshot: Snapshot | null;
  status: FeedStatus | 'offline';
  error: string | null;
  leaderboard: LeaderboardMessage | null;
  retry: () => void;
};

/** Loads one snapshot over REST, then moves it forward ball by ball over the WebSocket. */
export function useMatch(id: string): MatchState {
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null);
  const [status, setStatus] = useState<FeedStatus>('connecting');
  const [online, setOnline] = useState(navigator.onLine);
  const [error, setError] = useState<string | null>(null);
  const [leaderboard, setLeaderboard] = useState<LeaderboardMessage | null>(null);
  const [attempt, setAttempt] = useState(0);
  const retry = useCallback(() => setAttempt((n) => n + 1), []);

  useEffect(() => {
    let active = true;
    let feed: MatchFeed | null = null;

    async function load() {
      setError(null);
      try {
        let current = await api.snapshot(id, BALLS_LOADED);
        if (!active) return;
        setSnapshot(current);
        const onBall = (ball: Ball) => {
          const next = advance(current, ball);
          if (!next) { // should be impossible; loading again is always right, guessing is not
            feed?.stop();
            retry();
            return;
          }
          current = next;
          setSnapshot(next);
        };
        // The feed starts exactly where the snapshot ends.
        feed = new MatchFeed(id, current.match.lastSeq, { onBall, onLeaderboard: setLeaderboard, onStatus: setStatus });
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
  }, [id, attempt, retry]);

  return { snapshot, status: online ? status : 'offline', error, leaderboard, retry };
}
