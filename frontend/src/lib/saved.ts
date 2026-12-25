import type { Snapshot } from './api';

/** The last scorecard this browser saw, for opening the page without a network. */
export type Saved = { savedAt: number; snapshot: Snapshot };

const key = (matchId: string) => `krikbuzz.scorecard.${matchId}`;
const BALLS_SAVED = 130; // a whole innings, and small enough for localStorage

export function saveScorecard(snapshot: Snapshot, now = Date.now()) {
  try {
    const saved: Saved = { savedAt: now, snapshot: { ...snapshot, balls: snapshot.balls.slice(-BALLS_SAVED) } };
    localStorage.setItem(key(snapshot.match.id), JSON.stringify(saved));
  } catch {
    // Storage full or blocked: the page works as before, only not offline.
  }
}

export function savedScorecard(matchId: string): Saved | null {
  try {
    return JSON.parse(localStorage.getItem(key(matchId)) ?? 'null') as Saved | null;
  } catch {
    return null;
  }
}
