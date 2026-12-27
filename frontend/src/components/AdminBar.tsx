import { useState } from 'react';
import { api } from '../lib/api';
import { useAuth } from '../lib/auth';

/** Shown to admins only. That is a convenience, not the protection: the server refuses the request for everyone else. */
export function AdminBar({ matchId }: { matchId: string }) {
  const { user } = useAuth();
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<{ text: string; failed: boolean } | null>(null);
  if (user?.role !== 'ADMIN') return null;

  // The new ball itself arrives over the WebSocket, as it does for every fan.
  async function bowl() {
    setBusy(true);
    setResult(null);
    try {
      const [ball] = (await api.bowl(matchId)).balls;
      setResult({ text: ball ? `Bowled: ${ball.bowler} to ${ball.batter}` : 'Bowled', failed: false });
    } catch (e) {
      setResult({ text: e instanceof Error ? e.message : 'Something went wrong', failed: true });
    } finally {
      setBusy(false);
    }
  }

  return (
    <section aria-label="Admin" className="mb-4 flex flex-wrap items-center gap-x-4 gap-y-2 rounded-lg bg-white px-4 py-3 ring-1 ring-line">
      <button onClick={() => void bowl()} disabled={busy}
        className="rounded bg-pitch px-4 py-2 font-semibold text-white enabled:hover:bg-pitch-soft disabled:opacity-60">
        Bowl a ball
      </button>
      <p role="status" className={`min-w-0 flex-1 text-sm ${result?.failed ? 'font-semibold text-cherry' : 'text-muted'}`}>
        {result?.text ?? 'Only admins see this.'}
      </p>
    </section>
  );
}
