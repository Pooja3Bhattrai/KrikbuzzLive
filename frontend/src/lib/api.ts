/** Shapes returned by the backend. They mirror MatchViews and PredictionViews in the Java code. */
export type Innings = {
  number: number; battingTeam: string; bowlingTeam: string; runs: number; wickets: number; overs: string;
  legalBalls: number; extras: number; runRate: number; target: number | null; status: string;
};
export type Match = {
  id: string; title: string; venue: string; teamA: string; teamB: string; oversPerInnings: number; status: string;
  simulated: boolean; lastSeq: number; innings: Innings;
};
export type Batter = {
  name: string; runs: number; balls: number; fours: number; sixes: number; out: boolean; atCrease: boolean; onStrike: boolean;
};
export type Bowler = { name: string; overs: string; runs: number; wickets: number };
export type Scorecard = { match: Match; batting: Batter[]; bowling: Bowler[] };
export type Ball = {
  id: number; matchId: string; seq: number; innings: number; over: number; ball: number;
  deliveryType: 'LEGAL' | 'WIDE' | 'NO_BALL'; legal: boolean; runs: number; batterRuns: number; extras: number;
  wicket: boolean; dismissalType: string | null; dismissedPlayer: string | null; batter: string; nonStriker: string;
  bowler: string; battingTeam: string;
  score: { runs: number; wickets: number; overs: string; legalBalls: number; runRate: number; target: number | null };
  commentary: string | null; commentaryStatus: string; timestamp: string;
};
/** One moment of a match: the last ball in the list is ball number match.lastSeq. */
export type Snapshot = Scorecard & { balls: Ball[] };
export type OverRef = { innings: number; over: number };
export const BUCKETS = ['0-5', '6-10', '11+'] as const;
export type Bucket = (typeof BUCKETS)[number];
export type Prediction = OverRef & {
  id: number; bucket: Bucket; status: 'OPEN' | 'LOCKED' | 'SCORED' | 'VOID'; actualRuns: number | null; points: number | null;
};
export type LeaderboardRow = { rank: number; name: string; points: number; predictions: number; exact: number };
export type Leaderboard = {
  leaderboard: LeaderboardRow[]; page: number; size: number; total: number; you: LeaderboardRow | null;
};
export type ChatMessage = { id: number; name: string; text: string; timestamp: string };
export type Summary = {
  innings: number; battingTeam: string; runs: number; wickets: number; overs: string; topScorer: string; bestBowling: string;
  highlights: string[]; text: string;
};
export type User = { id: string; email: string; name: string; role: 'FAN' | 'ADMIN' };
export type Session = { token: string; user: User };

export class ApiError extends Error {
  constructor(readonly status: number, message: string, readonly fields: Record<string, string> = {}) {
    super(message);
  }
}

let token: string | null = null;
let onSessionExpired = () => {};

/** Called by the auth provider. Keeps the token in one place instead of passing it to every call. */
export function setToken(next: string | null, expired: () => void) {
  token = next;
  onSessionExpired = expired;
}

async function request<T>(path: string, init: { method?: string; body?: unknown } = {}): Promise<T> {
  const sentToken = token;
  let response: Response;
  try {
    response = await fetch(path, {
      method: init.method ?? 'GET',
      headers: {
        ...(init.body === undefined ? {} : { 'Content-Type': 'application/json' }),
        ...(sentToken ? { Authorization: `Bearer ${sentToken}` } : {}),
      },
      body: init.body === undefined ? undefined : JSON.stringify(init.body),
    });
  } catch {
    throw new ApiError(0, 'Cannot reach the server. Check your connection and try again.');
  }
  if (response.ok) return response.json() as Promise<T>;
  if (response.status === 401 && sentToken) onSessionExpired();
  const problem = await response.json().catch(() => ({}));
  throw new ApiError(response.status, problem.detail ?? 'The server is not responding properly. Try again shortly.', problem.errors);
}

const match = (id: string) => `/api/matches/${encodeURIComponent(id)}`;

export const api = {
  signup: (body: { email: string; password: string; name: string }) => request<Session>('/api/auth/signup', { method: 'POST', body }),
  login: (body: { email: string; password: string }) => request<Session>('/api/auth/login', { method: 'POST', body }),
  matches: () => request<Match[]>('/api/matches'),
  snapshot: (id: string, balls: number) => request<Snapshot>(`${match(id)}/snapshot?balls=${balls}`),
  ballsAfter: (id: string, since: number, limit: number) => request<{ balls: Ball[] }>(`${match(id)}/balls?since=${since}&limit=${limit}`),
  /** Admins only; the server checks the role. */
  bowl: (id: string) => request<{ balls: Ball[] }>(`${match(id)}/simulate?balls=1`, { method: 'POST' }),
  chat: (id: string, before?: number) => request<{ messages: ChatMessage[]; hasMore: boolean }>(`${match(id)}/chat${before ? `?before=${before}` : ''}`),
  say: (id: string, text: string) => request<ChatMessage>(`${match(id)}/chat`, { method: 'POST', body: { text } }),
  ask: (id: string, question: string) => request<{ answer: string }>(`${match(id)}/ask`, { method: 'POST', body: { question } }),
  summary: (id: string) => request<{ summary: Summary | null }>(`${match(id)}/summary`),
  leaderboard: (id: string, page: number, size: number) => request<Leaderboard>(`${match(id)}/leaderboard?page=${page}&size=${size}`),
  myPredictions: (id: string) => request<{ nextOver: OverRef | null; predictions: Prediction[] }>(`${match(id)}/predictions?limit=30`),
  predict: (id: string, body: OverRef & { bucket: Bucket }) => request<Prediction>(`${match(id)}/predictions`, { method: 'POST', body }),
};
