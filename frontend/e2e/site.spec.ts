import { expect, type Page, test, type WebSocketRoute } from '@playwright/test';

const shot = (page: Page, name: string) => page.screenshot({ path: `test-results/shots/${test.info().project.name}-${name}.png` });
const seqs = (page: Page) => page.locator('[data-seq]').evaluateAll((rows) => rows.map((r) => Number(r.getAttribute('data-seq'))));

/** Newest first, every number exactly once. */
function expectNoHoles(shown: number[]) {
  expect(shown).toEqual(shown.map((_, i) => shown[0]! - i));
}

async function signUp(page: Page) {
  const email = `fan-${crypto.randomUUID()}@example.com`;
  await page.goto('/signup');
  await page.getByLabel('Name').fill('Asha Fan');
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Password').fill('correct-horse');
  await page.getByRole('button', { name: 'Create account' }).click();
  await expect(page).toHaveURL(/match\/demo/);
  return email;
}

test.beforeEach(async ({ page }) => {
  page.on('pageerror', (e) => { throw e; });
});

test('home leads to a match that updates by itself', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByRole('link', { name: /Watch live/ })).toBeVisible();
  await shot(page, 'home');
  await page.getByRole('link', { name: /Watch live/ }).click();
  await expect(page.getByRole('status').getByText('Live')).toBeVisible();

  const before = (await seqs(page))[0] ?? 0;
  await expect.poll(async () => (await seqs(page))[0]).toBeGreaterThan(before + 3);
  expectNoHoles(await seqs(page));

  // The scoreboard built up in the browser must agree with the server's own.
  await expect.poll(async () => {
    const { match } = await (await page.request.get('/api/matches/demo')).json();
    return (await page.getByTestId('score').textContent()) === `${match.innings.runs}/${match.innings.wickets}`;
  }).toBe(true);
  await shot(page, 'match');

  await page.getByRole('tab', { name: 'Ball by ball' }).focus();
  await page.keyboard.press('ArrowRight');
  await expect(page.getByRole('tab', { name: 'Scorecard' })).toBeFocused();
  await expect(page.getByRole('columnheader', { name: 'Bowler' })).toBeVisible();
  await shot(page, 'scorecard');
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
  expect(overflow).toBeLessThanOrEqual(0);
});

test('a dropped connection loses no ball and repeats none', async ({ page }) => {
  let socket: WebSocketRoute | undefined;
  let blocked = false;
  await page.routeWebSocket(/\/ws\?/, (ws) => {
    if (blocked) return void ws.close();
    socket = ws;
    ws.connectToServer();
  });
  await page.goto('/match/demo');
  await expect(page.getByRole('status').getByText('Live')).toBeVisible();
  await expect.poll(async () => (await seqs(page)).length).toBeGreaterThan(0);

  blocked = true;
  await socket!.close();
  await expect(page.getByText(/Reconnecting/)).toBeVisible();
  const atDrop = (await seqs(page))[0]!;
  await page.waitForTimeout(3000); // about four balls are bowled meanwhile
  expect((await seqs(page))[0]).toBe(atDrop);
  await shot(page, 'reconnecting');

  blocked = false;
  await expect(page.getByRole('status').getByText('Live')).toBeVisible();
  await expect.poll(async () => (await seqs(page))[0]).toBeGreaterThan(atDrop + 3);
  const shown = await seqs(page);
  expectNoHoles(shown);
  expect(shown).toContain(atDrop + 1);
});

/** Everything the page says about the current innings, read in one go so that no ball can land in between. */
const readCard = (page: Page) => page.evaluate(() => {
  const rows = (caption: string) => [...document.querySelectorAll('table')]
    .find((t) => t.caption?.textContent?.endsWith(caption))!.querySelectorAll('tbody tr');
  const cells = (row: Element) => [...row.children].map((c) => c.textContent ?? '');
  const batting = [...rows('batting')].map(cells);
  const [runs, wickets] = document.querySelector('[data-testid=score]')!.textContent!.split('/').map(Number);
  const [overs, balls] = document.querySelector('[data-testid=overs]')!.textContent!.split(' ')[0]!.split('.').map(Number);
  const bowled = [...rows('bowling')].map((r) => cells(r)[1]!.split('.').map(Number));
  return {
    runs, wickets, legalBalls: overs! * 6 + balls!,
    battingAndExtras: batting.reduce((sum, r) => sum + Number(r[1]), 0),
    out: batting.filter((r) => /out$/.test(r[0]!) && !/not out$/.test(r[0]!)).length,
    bowled: bowled.reduce((sum, [o, b]) => sum + o! * 6 + b!, 0),
  };
});

async function expectConsistentCard(page: Page, times: number) {
  for (let i = 0; i < times; i++) {
    const card = await readCard(page);
    expect({ runs: card.battingAndExtras, wickets: card.out, legalBalls: card.bowled })
      .toEqual({ runs: card.runs, wickets: card.wickets, legalBalls: card.legalBalls });
    await page.waitForTimeout(100);
  }
}

test('batting, bowling and extras always add up to the score, however slow the first load is', async ({ page }) => {
  // Regression: the scorecard and the ball list were two requests, and balls bowled between them were never counted.
  await page.route(/balls\?limit|snapshot/, async (route) => {
    await new Promise((r) => setTimeout(r, 3000));
    await route.continue();
  });
  await page.goto('/match/demo');
  await page.getByRole('tab', { name: 'Scorecard' }).click();
  await expectConsistentCard(page, 30);

  // Straight through the end of an innings: 130 balls in one burst are more than the 120 of a full innings.
  const login = await page.request.post('/api/auth/login', { data: { email: process.env.ADMIN_EMAIL, password: process.env.ADMIN_PASSWORD } });
  const { token } = await login.json();
  const burst = page.request.post('/api/matches/demo/simulate?balls=130', { headers: { Authorization: `Bearer ${token}` } });
  await expectConsistentCard(page, 30);
  expect((await burst).ok()).toBe(true);
  await expectConsistentCard(page, 10);
});

test('sign up, predict, get points, log out and in again', async ({ page }) => {
  const email = await signUp(page);
  const phone = test.info().project.name === 'phone';
  if (phone) await page.getByRole('tab', { name: 'Predict' }).click();

  await page.getByRole('group', { name: /How many runs/ }).getByRole('button').nth(1).click();
  await expect(page.getByText(/Over \d+: 6-10/).first()).toBeVisible();
  await shot(page, 'predicted');
  await expect(page.getByText(/\d+ runs, \+\d+|Not bowled/).first()).toBeVisible({ timeout: 25_000 });
  await shot(page, 'scored');

  await page.getByRole('link', { name: 'Asha Fan' }).click();
  await expect(page.getByRole('heading', { name: 'Asha Fan' })).toBeVisible();
  await shot(page, 'profile');
  await page.getByRole('button', { name: 'Log out' }).click();

  await expect(page).toHaveURL(/login/);
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Password').fill('wrong-password');
  await page.getByRole('button', { name: 'Log in' }).click();
  await expect(page.getByRole('alert')).toBeVisible();
  await shot(page, 'login-error');
  await page.getByLabel('Password').fill('correct-horse');
  await page.getByRole('button', { name: 'Log in' }).click();
  await expect(page).toHaveURL(/profile/); // back to where the fan was
  await expect(page.getByRole('link', { name: 'Asha Fan' })).toBeVisible();
});

test('only an admin can bowl a ball from the page', async ({ page }) => {
  const button = page.getByRole('button', { name: 'Bowl a ball' });
  await signUp(page);
  await expect(page.getByTestId('score')).toBeVisible();
  await expect(button).toHaveCount(0);
  await page.evaluate(() => { localStorage.clear(); sessionStorage.clear(); });

  await page.goto('/match/demo');
  await expect(page.getByTestId('score')).toBeVisible();
  await expect(button).toHaveCount(0); // a guest

  await page.goto('/login');
  await page.getByLabel('Email').fill(process.env.ADMIN_EMAIL!);
  await page.getByLabel('Password').fill(process.env.ADMIN_PASSWORD!);
  await page.getByRole('button', { name: 'Log in' }).click();
  await expect(page).not.toHaveURL(/login/);
  await page.goto('/match/demo');
  const answer = page.waitForResponse(/simulate/);
  await button.click();
  const { balls } = await (await answer).json();
  expect(balls).toHaveLength(1);
  await expect(page.getByText(/^Bowled: .+ to .+/)).toBeVisible();
  await expect(page.locator(`[data-seq="${balls[0].seq}"]`)).toBeVisible(); // it came over the WebSocket
  expectNoHoles(await seqs(page));
  await shot(page, 'admin');

  await page.route(/simulate/, (route) => route.fulfill({ status: 403, json: { detail: 'You are not allowed to do this' } }));
  await button.click();
  await expect(page.getByText('You are not allowed to do this')).toBeVisible();
  await expect(button).toBeEnabled();
});

test('signup explains a refused email, and unknown pages and matches say so', async ({ page }) => {
  const email = await signUp(page);
  await page.goto('/profile');
  await page.getByRole('button', { name: 'Log out' }).click();
  await page.goto('/signup');
  await page.getByLabel('Name').fill('Second Fan');
  await page.getByLabel('Email').fill(email);
  await page.getByLabel('Password').fill('correct-horse');
  await page.getByRole('button', { name: 'Create account' }).click();
  await expect(page.getByRole('alert')).toBeVisible();

  await page.goto('/match/nope');
  await expect(page.getByRole('alert')).toBeVisible();
  await page.goto('/nowhere');
  await expect(page.getByRole('heading', { name: 'Page not found' })).toBeVisible();
});

test('too many wrong passwords: the page says when to try again', async ({ page }) => {
  await page.goto('/login');
  await page.getByLabel('Email').fill(`nobody-${crypto.randomUUID()}@example.com`);
  await page.getByLabel('Password').fill('wrong-password');
  for (let i = 0; i < 6; i++) {
    const answered = page.waitForResponse(/auth\/login/);
    await page.getByRole('button', { name: 'Log in' }).click();
    await answered;
  }
  await expect(page.getByRole('alert')).toHaveText('Too many attempts. Try again in 5 minutes.');
});

test('every ball gets a line of commentary', async ({ page }) => {
  await page.goto('/match/demo');
  // Rule-based lines, because these tests run without an AI key. The page must receive them live, not only on reload.
  await expect.poll(async () => {
    const { balls } = await (await page.request.get('/api/matches/demo/balls?limit=12')).json();
    const line = balls.find((b: { commentary: string | null; seq: number }) => b.commentary);
    return line && (await page.locator(`[data-seq="${line.seq}"]`).textContent())?.includes(line.commentary);
  }).toBe(true);
});

test('fans chat live, and abuse and flooding are refused', async ({ page, browser }) => {
  await signUp(page);
  const phone = test.info().project.name === 'phone';
  const other = await (await browser.newContext()).newPage(); // a second fan, not signed in
  await other.goto('http://localhost:5174/match/demo');
  await expect(other.getByRole('status').getByText('Live')).toBeVisible();
  if (phone) for (const p of [page, other]) await p.getByRole('tab', { name: 'Chat' }).click();

  const text = `What a fantastic six! ${crypto.randomUUID().slice(0, 8)}`;
  const box = page.getByLabel('Your message');
  const send = page.getByRole('button', { name: 'Send' });
  await box.fill(text);
  await send.click();
  await expect(page.getByRole('log').getByText(text)).toHaveCount(1);
  await expect(other.getByRole('log').getByText(text)).toHaveCount(1); // arrived without a reload
  await expect(other.getByRole('link', { name: 'Log in to chat' })).toBeVisible();
  await expect(box).toHaveValue('');

  await box.fill('you idiot');
  await send.click();
  await expect(page.getByText(/This message was blocked/)).toBeVisible();
  await expect(box).toHaveValue('you idiot'); // still there to be changed
  for (let i = 0; i < 4; i++) {
    await box.fill(`again ${i}`);
    await expect(send).toBeEnabled();
    await send.click();
    await expect(page.getByRole('button', { name: 'Sending' })).toBeHidden();
  }
  await expect(page.getByText(/Too many attempts/)).toBeVisible();
  await shot(page, 'chat');
  await page.reload();
  if (phone) await page.getByRole('tab', { name: 'Chat' }).click();
  await expect(page.getByRole('log').getByText(text)).toHaveCount(1);
  await expect(page.getByRole('log').getByText('you idiot')).toHaveCount(0);

  // With more messages than fit, the newest is in view, also when the list was filled while its tab was hidden.
  for (let i = 0; i < 3; i++) {
    const { token } = await (await page.request.post('/api/auth/signup', { data: { email: `f-${crypto.randomUUID()}@example.com`, password: 'correct-horse', name: 'Crowd' } })).json();
    for (let j = 0; j < 5; j++) await page.request.post('/api/matches/demo/chat', { headers: { Authorization: `Bearer ${token}` }, data: { text: `Message ${i}${j}` } });
  }
  await page.reload();
  await page.waitForTimeout(1000);
  if (phone) await page.getByRole('tab', { name: 'Chat' }).click();
  await expect(page.getByRole('log').getByText('Message 24').last()).toBeVisible();
  await expect.poll(() => page.getByRole('log').evaluate((l) => ({ overflows: l.scrollHeight > l.clientHeight + 100,
    atEnd: l.scrollHeight - l.scrollTop - l.clientHeight < 5 }))).toEqual({ overflows: true, atEnd: true });
  await page.getByRole('log').scrollIntoViewIfNeeded();
  await shot(page, 'chat-full');
  await other.context().close();
});

test('ask the match, and read the statistics', async ({ page }) => {
  await page.goto('/match/demo');
  const phone = test.info().project.name === 'phone';
  if (phone) await page.getByRole('tab', { name: 'Ask' }).click();
  await page.getByRole('button', { name: 'What is the current run rate?' }).click();
  await expect(page.getByText(/The run rate in the current innings is|no data for that/)).toBeVisible();
  await page.getByLabel('Your question').fill('Who will win the world cup?');
  await page.getByRole('button', { name: 'Ask', exact: true }).click();
  await expect(page.getByText(/That information is not available/)).toBeVisible();
  await shot(page, 'ask');

  await page.getByRole('tab', { name: 'Stats' }).click();
  await expect(page.getByText(/Current partnership|A new innings is starting/)).toBeVisible();
  await shot(page, 'stats');
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
});

test('the scorecard opens without a network, and says that it is not live', async ({ page, context }) => {
  await page.goto('/match/demo');
  await expect(page.getByRole('status').getByText('Live')).toBeVisible();
  await page.evaluate(() => navigator.serviceWorker.ready);
  await context.setOffline(true);
  await page.reload();
  await expect(page.getByText(/Not live. This is the score you last saw/)).toBeVisible();
  await expect(page.getByTestId('score')).toHaveText(/^\d+\/\d+$/);
  await page.getByRole('tab', { name: 'Scorecard' }).click();
  await expect(page.getByRole('columnheader', { name: 'Bowler' })).toBeVisible();
  await shot(page, 'offline');
  await context.setOffline(false);
  await expect(page.getByRole('status').getByText('Live', { exact: true })).toBeVisible({ timeout: 15_000 });
  expectNoHoles(await page.getByRole('tab', { name: 'Ball by ball' }).click().then(() => seqs(page)));
});

test('the home page shows the last score without a network, also when no match was opened', async ({ page, context }) => {
  await page.goto('/');
  await expect(page.getByRole('link', { name: /Watch live/ })).toBeVisible();
  await page.evaluate(() => navigator.serviceWorker.ready);
  await expect.poll(() => page.evaluate(() => Object.keys(localStorage).join())).toContain('krikbuzz.scorecard.demo');
  await context.setOffline(true);
  await page.reload();
  const card = page.getByRole('link', { name: /Open the last scorecard/ });
  await expect(card).toContainText(/Not live.*\d+\/\d+.*Saved/);
  await expect(page.getByText(/Scores may be out of date/)).toBeVisible();
  await shot(page, 'home-offline');
  await card.click();
  await expect(page.getByText(/Not live. This is the score you last saw/)).toBeVisible();
  await page.goBack();
  await context.setOffline(false);
  await expect(page.getByRole('link', { name: /Watch live/ })).toBeVisible({ timeout: 15_000 });
});

test('a question asked by voice is answered on screen and aloud', async ({ page }) => {
  await page.addInitScript(() => { // no microphone here, so only the browser's speech service is replaced
    const w = window as unknown as Record<string, unknown>;
    w.spoken = [];
    speechSynthesis.speak = (u) => { (w.spoken as string[]).push(u.text); };
    w.SpeechRecognition = w.webkitSpeechRecognition = class {
      onresult?: (e: unknown) => void; onend?: () => void;
      start() { setTimeout(() => { this.onresult?.({ results: [[{ transcript: 'what is the score' }]] }); this.onend?.(); }, 300); }
      abort() {}
    };
  });
  await page.goto('/match/demo');
  if (test.info().project.name === 'phone') await page.getByRole('tab', { name: 'Ask' }).click();
  await page.getByRole('button', { name: 'Ask by voice' }).click();
  await expect(page.getByText('Listening. Ask your question.')).toBeVisible();
  await expect(page.getByText(/after .* overs in the current innings/)).toBeVisible();
  await expect.poll(() => page.evaluate(() => (window as unknown as { spoken: string[] }).spoken.join())).toMatch(/\d+ for \d+/);
});
