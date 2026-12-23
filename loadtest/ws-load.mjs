// WebSocket load test. Needs Node 22+, no packages.
// Usage: node loadtest/ws-load.mjs --urls ws://localhost:8080 --clients 50 --seconds 30 --drop 0.02
//   --urls   comma-separated servers; clients are spread over them and reconnect to a random one
//   --drop   chance per second that a client loses its connection
// Latency is measured from the ball's database timestamp, so run it on the same machine as the servers.
const args = Object.fromEntries(process.argv.slice(2).join(' ').split('--').filter(Boolean)
  .map((a) => a.trim().split(/\s+/)));
const urls = (args.urls ?? 'ws://localhost:8080').split(',');
const clients = Number(args.clients ?? 50);
const seconds = Number(args.seconds ?? 30);
const drop = Number(args.drop ?? 0);
const matchId = args.match ?? 'demo';

const latencies = [];
const stats = { balls: 0, gaps: 0, duplicates: 0, drops: 0, serverCloses: 0, failedConnects: 0, replayed: 0 };
let stopping = false;

class Fan {
  last = null; // last seq received, exactly what a browser would remember
  open = false;
  constructor(i) { this.connect(urls[i % urls.length]); }

  connect(url) {
    const since = this.last === null ? '' : `&since=${this.last}`;
    const ws = (this.ws = new WebSocket(`${url}/ws?matchId=${matchId}${since}`));
    let opened = Infinity;
    ws.onopen = () => { this.open = true; opened = Date.now(); };
    ws.onmessage = (event) => {
      const now = Date.now();
      const message = JSON.parse(event.data);
      if (message.type !== 'ball' || ws !== this.ws) return;
      stats.balls++;
      if (this.last !== null && message.seq <= this.last) stats.duplicates++;
      else if (this.last !== null && message.seq !== this.last + 1) stats.gaps++;
      this.last = Math.max(this.last ?? 0, message.seq);
      const bowled = Date.parse(message.data.timestamp);
      if (bowled >= opened) latencies.push(now - bowled);
      else stats.replayed++;
    };
    ws.onerror = () => {};
    ws.onclose = () => {
      if (ws !== this.ws || stopping) return;
      if (this.open) stats.serverCloses++; else stats.failedConnects++;
      this.reconnect();
    };
  }

  reconnect() {
    this.open = false;
    const url = urls[Math.floor(Math.random() * urls.length)];
    setTimeout(() => stopping || this.connect(url), 200 + Math.random() * 3000);
  }

  maybeDrop() {
    if (!this.open || Math.random() >= drop) return;
    stats.drops++;
    const old = this.ws;
    this.ws = null; // ignore anything the old socket still delivers
    old.close();
    this.reconnect();
  }
}

const fans = Array.from({ length: clients }, (_, i) => new Fan(i));
const dropper = setInterval(() => fans.forEach((f) => f.maybeDrop()), 1000);
setTimeout(() => {
  clearInterval(dropper);
  setTimeout(() => { // time for everybody to reconnect and catch up
    stopping = true;
    latencies.sort((a, b) => a - b);
    const p = (q) => latencies[Math.min(latencies.length - 1, Math.floor(q * latencies.length))];
    const positions = fans.map((f) => f.last);
    console.log(JSON.stringify({ clients, servers: urls.length, ...stats, connected: fans.filter((f) => f.open).length,
      liveSamples: latencies.length, latencyMs: { p50: p(0.5), p95: p(0.95), p99: p(0.99), max: latencies.at(-1) },
      finalSeqSpread: Math.max(...positions) - Math.min(...positions) }, null, 1).replace(/\n\s*/g, ' '));
    process.exit(stats.gaps || stats.duplicates ? 1 : 0);
  }, 7000);
}, seconds * 1000);
