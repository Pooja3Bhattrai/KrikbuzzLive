import { useCallback, useEffect, useState } from 'react';
import { api, ApiError, type Ball, type ChatMessage, type Snapshot, type Summary } from './api';
import { advance, overdueCommentary, withCommentary } from './cricket';
import { savedScorecard, saveScorecard } from './saved';
import { type FeedStatus, type LeaderboardMessage, MatchFeed } from './feed';

const BALLS_LOADED = 200; // more than one whole innings
const RETRY_MS = 5000;
const CATCH_UP_PAUSE_MS = 20_000;

export type MatchState = {
  /** Score, batting, bowling and balls, always from the same moment. Null until loaded. */
  snapshot: Snapshot | null;
  status: FeedStatus | 'offline';
  error: string | null;
  /** Set when the page shows an old scorecard from this browser, because the server cannot be reached. */
  savedAt: number | null;
  leaderboard: LeaderboardMessage | null;
  /** Newest chat message received live. */
  chat: ChatMessage | null;
  summary: Summary | null;
  retry: () => void;
};

/** Loads one snapshot over REST, then moves it forward ball by ball over the WebSocket. */
export function useMatch(id: string): MatchState {
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null);
  const [status, setStatus] = useState<FeedStatus>('connecting');
  const [online, setOnline] = useState(navigator.onLine);
  const [error, setError] = useState<string | null>(null);
  const [leaderboard, setLeaderboard] = useState<LeaderboardMessage | null>(null);
  const [chat, setChat] = useState<ChatMessage | null>(null);
  const [summary, setSummary] = useState<Summary | null>(null);
  const [savedAt, setSavedAt] = useState<number | null>(null);
  const [attempt, setAttempt] = useState(0);
  const retry = useCallback(() => setAttempt((n) => n + 1), []);

  useEffect(() => {
    let active = true;
    let feed: MatchFeed | null = null;
    let again: ReturnType<typeof setTimeout> | undefined;

    async function load() {
      setError(null);
      try {
        let current = await api.snapshot(id, BALLS_LOADED);
        if (!active) return;
        setSnapshot(current);
        setSavedAt(null);
        saveScorecard(current);
        const onBall = (ball: Ball) => {
          const next = advance(current, ball);
          if (!next) { // should be impossible; loading again is always right, guessing is not
            feed?.stop();
            retry();
            return;
          }
          show(next);
          if (next.balls.at(-1)?.over !== next.balls.at(-2)?.over || ball.wicket) saveScorecard(next); // now and then is enough
          void catchUpCommentary();
        };
        const show = (next: Snapshot) => {
          current = next;
          setSnapshot(next);
        };
        let lastCatchUp = -Infinity;
        const catchUpCommentary = async () => {
          const from = overdueCommentary(current.balls);
          if (from === null || performance.now() - lastCatchUp < CATCH_UP_PAUSE_MS) return;
          lastCatchUp = performance.now();
          const { balls } = await api.ballsAfter(id, from - 1, BALLS_LOADED).catch(() => ({ balls: [] as Ball[] })); // tried again later
          if (active) show(withCommentary(current, balls.map((b) => ({ seq: b.seq, text: b.commentary }))));
        };
        // The feed starts exactly where the snapshot ends.
        feed = new MatchFeed(id, current.match.lastSeq, {
          onBall, onLeaderboard: setLeaderboard, onStatus: setStatus, onChat: setChat, onSummary: setSummary,
          onCommentary: (lines) => show(withCommentary(current, lines)),
        });
        feed.start();
      } catch (e) {
        if (!active) return;
        const saved = e instanceof ApiError && e.status === 0 ? savedScorecard(id) : null;
        if (saved) {
          setSnapshot(saved.snapshot);
          setSavedAt(saved.savedAt);
          setStatus('reconnecting');
          again = setTimeout(retry, RETRY_MS);
        } else setError(e instanceof Error ? e.message : 'Something went wrong');
      }
    }

    const wentOnline = () => { setOnline(true); if (feed) feed.reconnectNow(); else retry(); };
    const wentOffline = () => setOnline(false);
    window.addEventListener('online', wentOnline);
    window.addEventListener('offline', wentOffline);
    void load();
    return () => {
      active = false;
      clearTimeout(again);
      feed?.stop();
      window.removeEventListener('online', wentOnline);
      window.removeEventListener('offline', wentOffline);
    };
  }, [id, attempt, retry]);

  return { snapshot, status: online ? status : 'offline', error, savedAt, leaderboard, chat, summary, retry };
}
