import { type FormEvent, useEffect, useRef, useState } from 'react';
import { api } from '../lib/api';
import { canListen, listen, speak } from '../lib/voice';
import { Panel } from './ui';

const EXAMPLES = ['Who is the top scorer?', 'What is the current run rate?', 'What happened in the last over?'];

type Exchange = { id: number; question: string; answer?: string; error?: string };

export function AskPanel({ matchId }: { matchId: string }) {
  const [text, setText] = useState('');
  const [exchanges, setExchanges] = useState<Exchange[]>([]);
  const waiting = exchanges.some((e) => e.answer === undefined && e.error === undefined);

  const [listening, setListening] = useState(false);
  const [voiceProblem, setVoiceProblem] = useState<string | null>(null);
  const stop = useRef<() => void>(() => {});
  useEffect(() => () => stop.current(), []);

  function toggleVoice() {
    if (listening) return stop.current();
    setVoiceProblem(null);
    setListening(true);
    // A question asked aloud is also answered aloud.
    stop.current = listen({ onText: (heard) => void ask(heard, true), onProblem: setVoiceProblem, onEnd: () => setListening(false) });
  }

  async function ask(question: string, aloud = false) {
    if (!question.trim() || waiting) return;
    const id = Date.now();
    const update = (change: Partial<Exchange>) => setExchanges((all) => all.map((e) => (e.id === id ? { ...e, ...change } : e)));
    setExchanges((all) => [...all.slice(-4), { id, question: question.trim() }]);
    setText('');
    try {
      const { answer } = await api.ask(matchId, question);
      update({ answer });
      if (aloud) speak(answer);
    } catch (e) {
      update({ error: e instanceof Error ? e.message : 'Something went wrong' });
    }
  }

  return (
    <Panel title="Ask the match">
      <div className="p-4">
        <p className="text-muted">Answers come from the recorded balls of this match.</p>
        <ol aria-live="polite" aria-label="Questions and answers">
          {exchanges.map((e) => (
            <li key={e.id} className="mt-3">
              <p className="font-semibold">{e.question}</p>
              {e.error ? <p className="font-semibold text-cherry">{e.error}</p>
                : <p className="rounded bg-paper px-3 py-2">{e.answer ?? 'Looking it up…'}</p>}
            </li>
          ))}
        </ol>
        <form onSubmit={(e: FormEvent) => { e.preventDefault(); void ask(text); }} className="mt-3 flex gap-2">
          <label htmlFor="question-text" className="sr-only">Your question</label>
          <input id="question-text" value={text} maxLength={200} autoComplete="off" placeholder="Ask about this match"
            onChange={(e) => setText(e.target.value)} className="min-w-0 flex-1 rounded border border-muted px-3 py-2" />
          <button disabled={waiting || !text.trim()} className="rounded bg-pitch px-4 py-2 font-semibold text-white enabled:hover:bg-pitch-soft disabled:opacity-60">
            Ask
          </button>
          {canListen() && (
            <button type="button" onClick={toggleVoice} disabled={waiting} aria-pressed={listening} aria-label="Ask by voice"
              className={`rounded px-3 py-2 ring-1 disabled:opacity-60 ${listening ? 'animate-pulse bg-cherry text-white ring-cherry' : 'ring-muted enabled:hover:bg-paper'}`}>
              <svg aria-hidden viewBox="0 0 24 24" className="size-5" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round">
                <rect x="9" y="3" width="6" height="11" rx="3" /><path d="M5 11a7 7 0 0 0 14 0M12 18v3" />
              </svg>
            </button>
          )}
        </form>
        <p role="status" className="mt-1 text-sm">{listening ? 'Listening. Ask your question.' : voiceProblem}</p>
        <div className="mt-3 flex flex-wrap gap-2">
          {EXAMPLES.map((q) => (
            <button key={q} onClick={() => void ask(q)} disabled={waiting} className="rounded px-2 py-1 text-left text-sm ring-1 ring-line enabled:hover:bg-paper">{q}</button>
          ))}
        </div>
      </div>
    </Panel>
  );
}
