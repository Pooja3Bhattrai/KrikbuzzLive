import type { ChatMessage } from './api';

const KEPT = 200; // a busy chat must not fill the browser's memory

/** One list without duplicates, oldest first. A message can arrive twice: as our own reply and over the WebSocket. */
export function mergeChat(known: ChatMessage[], more: ChatMessage[], keep = KEPT): ChatMessage[] {
  const byId = new Map([...known, ...more].map((m) => [m.id, m]));
  return [...byId.values()].sort((a, b) => a.id - b.id).slice(-keep);
}
