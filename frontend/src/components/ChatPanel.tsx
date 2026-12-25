import { type FormEvent, useCallback, useEffect, useRef, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { api, type ChatMessage } from '../lib/api';
import { useAuth } from '../lib/auth';
import { mergeChat } from '../lib/chat';
import type { MatchState } from '../lib/useMatch';
import { ErrorBox, Panel, Skeleton } from './ui';

const MAX = 300;
const time = new Intl.DateTimeFormat(undefined, { hour: '2-digit', minute: '2-digit' });

/** Stays mounted while other tabs are open, so that no message is missed. */
export function ChatPanel({ matchId, live, status }: { matchId: string; live: ChatMessage | null; status: MatchState['status'] }) {
  const { user } = useAuth();
  const here = useLocation().pathname;
  const [messages, setMessages] = useState<ChatMessage[] | null>(null);
  const [hasMore, setHasMore] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const list = useRef<HTMLOListElement>(null);
  const atBottom = useRef(true);

  const load = useCallback(async () => {
    try {
      const page = await api.chat(matchId);
      setMessages((known) => mergeChat(known ?? [], page.messages));
      setHasMore((more) => more || page.hasMore);
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Something went wrong');
    }
  }, [matchId]);

  // Chat is not replayed, so ask again on every new connection for what was said meanwhile.
  useEffect(() => { if (status === 'live') void load(); }, [status, load]);
  useEffect(() => { if (live) setMessages((known) => mergeChat(known ?? [], [live])); }, [live]);
  // Follow new messages, but do not pull a fan away from older ones they are reading.
  const follow = useCallback(() => { if (atBottom.current && list.current) list.current.scrollTop = list.current.scrollHeight; }, []);
  useEffect(follow, [messages, follow]);
  // A hidden list cannot scroll. On a phone the chat tab may open long after the messages arrived.
  const loaded = messages !== null;
  useEffect(() => {
    if (!list.current) return;
    const observer = new ResizeObserver(follow);
    observer.observe(list.current);
    return () => observer.disconnect();
  }, [loaded, follow]);

  async function older() {
    try {
      const page = await api.chat(matchId, messages?.[0]?.id);
      atBottom.current = false;
      setMessages((known) => mergeChat(known ?? [], page.messages, Infinity));
      setHasMore(page.hasMore);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Something went wrong');
    }
  }

  return (
    <Panel title="Fan chat">
      {!messages ? <div className="p-4">{error ? <ErrorBox message={error} onRetry={load} /> : <Skeleton className="h-40" />}</div> : (
        <ol ref={list} tabIndex={0} role="log" aria-label="Chat messages" className="h-80 overflow-y-auto px-4 py-2"
          onScroll={(e) => { const l = e.currentTarget; atBottom.current = l.scrollHeight - l.scrollTop - l.clientHeight < 40; }}>
          {hasMore && <li><button onClick={() => void older()} className="py-2 font-semibold text-boundary underline">Show older messages</button></li>}
          {messages.length === 0 && <li className="py-4 text-muted">Nobody has said anything yet. Start the conversation.</li>}
          {messages.map((m) => (
            <li key={m.id} className="py-1.5">
              <span className="font-semibold">{m.name}</span>{' '}
              <time dateTime={m.timestamp} className="text-sm text-muted">{time.format(new Date(m.timestamp))}</time>
              <p className="break-words">{m.text}</p>
            </li>
          ))}
        </ol>
      )}
      <div className="border-t border-line p-4">
        {user ? <Composer matchId={matchId} onSaid={(m) => { atBottom.current = true; setMessages((known) => mergeChat(known ?? [], [m])); }} /> : (
          <Link to="/login" state={{ from: here }} className="inline-block rounded bg-pitch px-4 py-2 font-semibold text-white hover:bg-pitch-soft">
            Log in to chat
          </Link>
        )}
      </div>
    </Panel>
  );
}

function Composer({ matchId, onSaid }: { matchId: string; onSaid: (m: ChatMessage) => void }) {
  const [text, setText] = useState('');
  const [sending, setSending] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);

  async function send(e: FormEvent) {
    e.preventDefault();
    if (!text.trim() || sending) return;
    setSending(true);
    setProblem(null);
    try {
      onSaid(await api.say(matchId, text));
      setText('');
    } catch (e) {
      setProblem(e instanceof Error ? e.message : 'Something went wrong'); // the text stays, so it can be changed
    } finally {
      setSending(false);
    }
  }

  return (
    <form onSubmit={(e) => void send(e)}>
      <label htmlFor="chat-text" className="sr-only">Your message</label>
      <div className="flex gap-2">
        <input id="chat-text" value={text} maxLength={MAX} autoComplete="off" placeholder="Say something about the match"
          onChange={(e) => setText(e.target.value)} className="min-w-0 flex-1 rounded border border-muted px-3 py-2" />
        <button disabled={sending || !text.trim()} className="rounded bg-pitch px-4 py-2 font-semibold text-white enabled:hover:bg-pitch-soft disabled:opacity-60">
          {sending ? 'Sending' : 'Send'}
        </button>
      </div>
      <p role="status" className="mt-1 min-h-6 text-sm font-semibold text-cherry">{problem}</p>
    </form>
  );
}
