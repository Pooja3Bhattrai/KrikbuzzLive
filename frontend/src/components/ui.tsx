import type { ReactNode } from 'react';
import type { Ball } from '../lib/api';
import { chip } from '../lib/cricket';

const CHIP = {
  wicket: 'bg-cherry text-white', six: 'bg-six text-white', four: 'bg-boundary text-white',
  extra: 'bg-[#fbeecb] text-extra', runs: 'bg-white text-ink ring-1 ring-line', dot: 'bg-[#e6ebe1] text-muted',
};

export function BallChip({ ball }: { ball: Ball }) {
  const { text, kind } = chip(ball);
  return (
    <span className={`inline-flex h-8 min-w-8 shrink-0 items-center justify-center rounded-full px-1.5 text-sm font-semibold ${CHIP[kind]}`}>
      {text}
    </span>
  );
}

export function LiveBadge() {
  return (
    <span className="inline-flex items-center gap-1.5 rounded bg-cherry px-2 py-0.5 text-sm font-semibold text-white">
      <span className="size-2 animate-pulse rounded-full bg-white" />
      Live
    </span>
  );
}

export function Panel({ title, action, children }: { title: string; action?: ReactNode; children: ReactNode }) {
  return (
    <section className="rounded-lg bg-white ring-1 ring-line">
      <div className="flex items-baseline justify-between gap-3 border-b border-line px-4 py-3">
        <h2 className="font-score text-xl font-bold">{title}</h2>
        {action}
      </div>
      {children}
    </section>
  );
}

export function ErrorBox({ message, onRetry }: { message: string; onRetry: () => void }) {
  return (
    <div role="alert" className="rounded-lg bg-white p-6 ring-1 ring-line">
      <p className="font-semibold">{message}</p>
      <button onClick={onRetry} className="mt-3 rounded bg-pitch px-4 py-2 font-semibold text-white hover:bg-pitch-soft">Try again</button>
    </div>
  );
}

export function Skeleton({ className }: { className: string }) {
  return <div aria-hidden className={`animate-pulse rounded-lg bg-line ${className}`} />;
}
