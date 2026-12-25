// Checks a running copy, local or deployed, against the contract in the brief. Needs Node 22+, no packages.
// Usage: node loadtest/contract.mjs https://the-live-link [clients]
// It signs up two throw-away fans and posts one chat burst. To check the admin's side too, set ADMIN_EMAIL and ADMIN_PASSWORD.
const base = (process.argv[2] ?? 'http://localhost:8080').replace(/\/$/, '');
const clients = Number(process.argv[3] ?? 50);
const wsBase = base.replace(/^http/, 'ws');
const match = '/api/matches/demo';
let failures = 0;

function check(name, ok, detail = '') {
  if (!ok) failures++;
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail === '' ? '' : `  (${detail})`}`);
}
const wait = (ms) => new Promise((done) => setTimeout(done, ms));
async function call(method, path, { body, token } = {}) {
  const response = await fetch(base + path, {
    method,
    headers: { ...(body && { 'Content-Type': 'application/json' }), ...(token && { Authorization: `Bearer ${token}` }) },
    body: body && JSON.stringify(body),
    signal: AbortSignal.timeout(20_000), // a lost network must end the run, not hang it
  });
  const text = await response.text();
  let json = null;
  try { json = JSON.parse(text); } catch { /* not JSON: the checks below fail and say so */ }
  return { status: response.status, json };
}

// The server's clock minus ours. An HTTP date has whole seconds only: "12:00:05" means between 5 and 6, at some moment between
// sending and receiving. Each request narrows the possible difference; the middle of what is left is the answer.
async function clockOffset() {
  let [low, high] = [-Infinity, Infinity];
  for (let i = 0; i < 40; i++) {
    const sent = Date.now();
    const response = await fetch(`${base}/api/health`, { signal: AbortSignal.timeout(20_000) });
    const date = Date.parse(response.headers.get('date'));
    low = Math.max(low, date - Date.now());
    high = Math.min(high, date + 1000 - sent);
    await wait(Math.random() * 100);
  }
  return { offset: (low + high) / 2, error: Math.abs(high - low) / 2 };
}

function open(since, onBall) {
  const ws = new WebSocket(`${wsBase}/ws?matchId=demo&since=${since}`);
  ws.onmessage = (event) => {
    const message = JSON.parse(event.data);
    if (message.type === 'ball') onBall(message);
  };
  ws.onerror = () => {};
  ws.opened = new Promise((done) => {
    ws.onopen = () => { ws.openedAt = Date.now(); done(true); };
    ws.onclose = () => done(false);
  });
  return ws;
}
const noHoles = (seqs) => seqs.every((seq, i) => i === 0 || seq === seqs[i - 1] + 1);

// ---- health, accounts
const health = await call('GET', '/api/health');
check('GET /api/health is {"status":"ok"}', health.status === 200 && health.json?.status === 'ok');

const run = Date.now().toString(36);
const account = (n) => ({ email: `contract-${run}-${n}@example.com`, password: `pw-${run}-${crypto.randomUUID()}`, name: `Test fan ${n}` });
const [first, second] = [account(1), account(2)];
const signup = await call('POST', '/api/auth/signup', { body: { ...first, role: 'ADMIN' } });
check('signup returns token and user', signup.status === 201 && !!signup.json?.token && !!signup.json?.user, signup.status);
check('signup cannot choose the admin role', signup.json?.user?.role === 'FAN', signup.json?.user?.role);
check('the same email twice is 409', (await call('POST', '/api/auth/signup', { body: first })).status === 409);
const login = await call('POST', '/api/auth/login', { body: first });
check('login returns token and user', login.status === 200 && !!login.json?.token && !!login.json?.user, login.status);
check('a wrong password is 401', (await call('POST', '/api/auth/login', { body: { ...first, password: 'not-the-password' } })).status === 401);
const token = login.json?.token;
const other = (await call('POST', '/api/auth/signup', { body: second })).json?.token;

// ---- matches and balls
const matches = await call('GET', '/api/matches');
check('GET /api/matches lists the demo match', JSON.stringify(matches.json ?? '').includes('"demo"'), matches.status);
const recent = (await call('GET', `${match}/balls`)).json?.balls ?? [];
const lastSeq = recent.at(-1)?.seq ?? 0;
const since = Math.max(0, lastSeq - 20);
const later = (await call('GET', `${match}/balls?since=${since}`)).json?.balls ?? [];
check('balls?since= starts right after since, no holes', later[0]?.seq === since + 1 && noHoles(later.map((b) => b.seq)), `${later.length} balls`);
// The newest balls may still be waiting for their line, so leave them out.
const settled = recent.slice(0, -15);
check('every ball has commentary', settled.length > 0 && settled.every((b) => b.commentary), `${settled.length} balls`);
console.log(`      of these, written by AI: ${settled.filter((b) => b.commentaryStatus === 'GENERATED').length}`);

// ---- realtime
const { offset, error } = await clockOffset();
const latencies = [];
const seen = Array.from({ length: clients }, () => []);
const sockets = [];
for (const seqs of seen) { // fans arrive over 10 s, as people do; one address opening 50 at once measures the host's proxy instead
  const ws = open(lastSeq, (ball) => {
    seqs.push(ball.seq);
    const bowled = Date.parse(ball.data.timestamp) - offset;
    if (bowled > ws.openedAt + error) latencies.push(Date.now() - bowled); // earlier balls are the replay
  });
  sockets.push(ws);
  await wait(10_000 / clients);
}
const connected = (await Promise.all(sockets.map((ws) => Promise.race([ws.opened, wait(15_000)])))).filter(Boolean).length;
check(`${clients} fans connected`, connected === clients, connected);
await wait(20_000);
// One fan leaves for 8 seconds, then comes back with the last seq it has.
const leaver = seen[0];
sockets[0].onmessage = null;
sockets[0].close();
const before = leaver.length;
await wait(8000);
const back = open(leaver.at(-1), (ball) => leaver.push(ball.seq));
await Promise.race([back.opened, wait(15_000)]);
await wait(3000);
[...sockets, back].forEach((ws) => ws.close());
latencies.sort((a, b) => a - b);
const slowest = Math.round(latencies.at(-1) ?? NaN);
const at = (part) => Math.round(latencies[Math.floor((latencies.length - 1) * part)]);
check(`${clients} fans got balls`, seen.every((seqs) => seqs.length >= 6), `${latencies.length} live deliveries`);
check('no fan missed or repeated a ball', seen.every(noHoles));
check('every live ball within 1 s', latencies.length > 0 && slowest < 1000,
  `median ${at(0.5)} ms, p99 ${at(0.99)} ms, slowest ${slowest} ms, clock error up to ${Math.round(error)} ms`);
check('a fan who was away 8 s got the missed balls', leaver.length - before >= 3 && noHoles(leaver), `${leaver.length - before} balls`);

// ---- predictions
const prediction = async () => {
  const mine = await call('GET', `${match}/predictions`, { token });
  return { innings: mine.json?.nextOver?.innings, over: mine.json?.nextOver?.over, bucket: '6-10' };
};
check('a prediction without a login is 401', (await call('POST', `${match}/predictions`, { body: await prediction() })).status === 401);
let guess = await prediction();
let made = await call('POST', `${match}/predictions`, { token, body: guess });
if (made.status === 409) { guess = await prediction(); made = await call('POST', `${match}/predictions`, { token, body: guess }); } // the over began just now
check('a prediction is accepted', made.status === 201, made.status);
check('a second prediction for that over is 409', (await call('POST', `${match}/predictions`, { token, body: guess })).status === 409);
check('an unknown bucket is 400', (await call('POST', `${match}/predictions`, { token, body: { ...guess, bucket: '7-9' } })).status === 400);
const ball = recent.at(-1);
check('an over that has started is 409', (await call('POST', `${match}/predictions`, { token, body: { innings: ball?.innings, over: ball?.over, bucket: '0-5' } })).status === 409);
check('GET leaderboard', Array.isArray((await call('GET', `${match}/leaderboard`)).json?.leaderboard));

// ---- chat
const say = (text, as) => call('POST', `${match}/chat`, { token: as, body: { text } });
check('chat without a login is 401', (await say('Hello')).status === 401);
check('an abusive message is 422', (await say('You are a fucking idiot', other)).status === 422);
const burst = [];
for (let i = 1; i <= 6; i++) burst.push((await say(`Great over! ${i}`, token)).status);
check('5 messages pass and the 6th is 429', burst.join() === '201,201,201,201,201,429', burst.join());

// ---- ask
const ask = async (question) => (await call('POST', `${match}/ask`, { body: { question } })).json?.answer ?? '';
const score = await ask('What is the score?');
check('ask answers from the match', /\d/.test(score), score);
for (const question of ['Who won the 2011 World Cup?', 'What will the weather be tomorrow?']) {
  const answer = await ask(question);
  check(`ask refuses: ${question}`, /not available/i.test(answer), answer);
}

// ---- simulate
check('simulate without a login is 401', (await call('POST', `${match}/simulate`)).status === 401);
check('simulate as a fan is 403', (await call('POST', `${match}/simulate`, { token })).status === 403);
if (process.env.ADMIN_EMAIL && process.env.ADMIN_PASSWORD) {
  const admin = await call('POST', '/api/auth/login', { body: { email: process.env.ADMIN_EMAIL, password: process.env.ADMIN_PASSWORD } });
  check('simulate as the admin bowls a ball', (await call('POST', `${match}/simulate`, { token: admin.json?.token })).status === 200);
} else console.log('SKIP  simulate as the admin: set ADMIN_EMAIL and ADMIN_PASSWORD');

console.log(failures ? `\n${failures} checks failed` : '\nAll checks passed');
process.exit(failures ? 1 : 0);
