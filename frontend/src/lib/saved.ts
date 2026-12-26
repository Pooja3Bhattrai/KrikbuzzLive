import type { Snapshot } from './api';

/** The last scorecard this browser saw, for opening the page without a network. */
export type Saved = { savedAt: number; snapshot: Snapshot };

const PREFIX = 'krikbuzz.scorecard.';
const key = (matchId: string) => PREFIX + matchId;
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

/** Every match with a saved scorecard, newest first. */
export function savedScorecards(): Saved[] {
  try {
    return Object.keys(localStorage).filter((k) => k.startsWith(PREFIX)).map((k) => savedScorecard(k.slice(PREFIX.length)))
      .filter((s) => s !== null).sort((a, b) => b.savedAt - a.savedAt);
  } catch {
    return []; // storage is blocked
  }
}
