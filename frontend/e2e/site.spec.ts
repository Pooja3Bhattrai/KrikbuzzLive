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
