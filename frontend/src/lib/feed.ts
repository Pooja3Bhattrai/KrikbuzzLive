import type { Ball, ChatMessage, LeaderboardRow, Summary } from './api';

export type FeedStatus = 'connecting' | 'live' | 'reconnecting';
export type LeaderboardMessage = { type: 'leaderboard'; innings: number; over: number; runs: number; leaderboard: LeaderboardRow[] };
export type CommentaryLine = { seq: number; text: string };
/** Balls arrive in order and are replayed. Everything else is best effort and can also be read over REST. */
type Message = { type: 'ball'; seq: number; data: Ball } | LeaderboardMessage | { type: 'commentary'; data: CommentaryLine[] }
  | { type: 'chat'; data: ChatMessage } | { type: 'summary'; data: Summary } | { type: 'heartbeat'; seq: number };

export type FeedEvents = {
  onBall: (ball: Ball) => void;
  onLeaderboard: (message: LeaderboardMessage) => void;
  onCommentary: (lines: CommentaryLine[]) => void;
  onChat: (message: ChatMessage) => void;
  onSummary: (summary: Summary) => void;
  onStatus: (status: FeedStatus) => void;
};

/** The server sends something at least every 10 s, so this much silence means the connection is dead. */
export const SILENCE_LIMIT_MS = 25_000;
const MAX_DELAY_MS = 10_000;

/**
 * Live connection to one match. Remembers the last ball received and resumes after it, so a dropped connection never
 * loses a ball and never shows one twice. Plain TypeScript, no React, so that it can be tested by itself.
 */
export class MatchFeed {
  private socket: WebSocket | null = null;
  private retry: ReturnType<typeof setTimeout> | undefined;
  private watchdog: ReturnType<typeof setTimeout> | undefined;
  private failures = 0;
  private stopped = false;

  constructor(
    private readonly matchId: string,
    private lastSeq: number,
    private readonly events: FeedEvents,
    private readonly baseUrl = `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}`,
  ) {}

  start() {
    this.events.onStatus('connecting');
    this.connect();
  }

  stop() {
    this.stopped = true;
    clearTimeout(this.retry);
    this.drop();
  }

  /** Skips the waiting time, for example when the browser says the network is back. */
  reconnectNow() {
    if (this.stopped) return;
    clearTimeout(this.retry);
    this.drop();
    this.events.onStatus('reconnecting');
    this.connect();
  }

  private connect() {
    const socket = new WebSocket(`${this.baseUrl}/ws?matchId=${encodeURIComponent(this.matchId)}&since=${this.lastSeq}`);
    this.socket = socket;
    this.watch();
    socket.onopen = () => {
      this.failures = 0;
      this.events.onStatus('live');
      this.watch();
    };
    socket.onmessage = (event) => {
      this.watch();
      this.receive(JSON.parse(event.data as string) as Message);
    };
    socket.onclose = () => this.lost();
  }

  private receive(message: Message) {
    if (message.type === 'leaderboard') return this.events.onLeaderboard(message);
    if (message.type === 'commentary') return this.events.onCommentary(message.data);
    if (message.type === 'chat') return this.events.onChat(message.data);
    if (message.type === 'summary') return this.events.onSummary(message.data);
    if (message.type !== 'ball' || message.seq <= this.lastSeq) return; // heartbeat, or a ball we already have
    if (message.seq !== this.lastSeq + 1) return this.lost(); // a hole should be impossible; asking again is always safe
    this.lastSeq = message.seq;
    this.events.onBall(message.data);
  }

  private lost() {
    this.drop();
    if (this.stopped) return;
    this.events.onStatus('reconnecting');
    // Doubling spares a struggling server; the random part stops all fans from returning at the same instant.
    const delay = Math.min(MAX_DELAY_MS, 500 * 2 ** this.failures++);
    this.retry = setTimeout(() => this.connect(), delay / 2 + Math.random() * (delay / 2));
  }

  private watch() {
    clearTimeout(this.watchdog);
    this.watchdog = setTimeout(() => this.lost(), SILENCE_LIMIT_MS);
  }

  /** Detaches first, so that late events of an old socket are ignored. */
  private drop() {
    clearTimeout(this.watchdog);
    const socket = this.socket;
    this.socket = null;
    if (!socket) return;
    socket.onopen = socket.onmessage = socket.onclose = null;
    socket.close();
  }
}
