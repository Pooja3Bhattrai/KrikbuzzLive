import { expect, it } from 'vitest';
import { mergeChat } from './chat';

const m = (id: number) => ({ id, name: 'Asha', text: `${id}`, timestamp: '' });

it('shows every message once, in order, whichever way it arrived', () => {
  expect(mergeChat([m(1), m(3)], [m(3), m(2)]).map((x) => x.id)).toEqual([1, 2, 3]);
});
it('keeps only the newest when the chat is busy', () => {
  expect(mergeChat([m(1), m(2)], [m(3)], 2).map((x) => x.id)).toEqual([2, 3]);
});
