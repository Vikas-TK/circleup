// Local test page for LiveKit (task D-01). Development only, not part of the app.
// Run from the repo root:  node infra/livekit/test-room/server.mjs
// No npm install needed. The real tokens will come from Call Service.
import { createHmac } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';
import { createServer } from 'node:http';

const envFile = new URL('../../../.env', import.meta.url);
if (existsSync(envFile)) process.loadEnvFile(envFile);

const API_KEY = process.env.LIVEKIT_API_KEY || 'devkey';
const API_SECRET = process.env.LIVEKIT_API_SECRET || 'circleup-local-dev-only-secret-0000';
const LIVEKIT_URL = `ws://localhost:${process.env.LIVEKIT_PORT || 7880}`;
const PORT = Number(process.env.TEST_ROOM_PORT || 5180);
const ROOM = 'd01-test-room';

const base64url = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');

// A LiveKit token is a JWT signed (HS256) with the API secret.
function createToken(identity) {
  const now = Math.floor(Date.now() / 1000);
  const header = base64url({ alg: 'HS256', typ: 'JWT' });
  const payload = base64url({
    iss: API_KEY,
    sub: identity,
    name: identity,
    nbf: now - 10,
    exp: now + 600,
    video: { room: ROOM, roomJoin: true, canPublish: true, canSubscribe: true },
  });
  const signature = createHmac('sha256', API_SECRET).update(`${header}.${payload}`).digest('base64url');
  return `${header}.${payload}.${signature}`;
}

const page = readFileSync(new URL('./index.html', import.meta.url));

// 127.0.0.1 only: this hands out tokens to anyone who asks, so keep it off the network.
createServer((req, res) => {
  const url = new URL(req.url, 'http://localhost');
  if (url.pathname === '/') {
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' }).end(page);
  } else if (url.pathname === '/token') {
    const identity = url.searchParams.get('identity')?.trim();
    if (!identity) {
      res.writeHead(400).end('identity is required');
      return;
    }
    res
      .writeHead(200, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' })
      .end(JSON.stringify({ url: LIVEKIT_URL, room: ROOM, token: createToken(identity) }));
  } else {
    res.writeHead(404).end();
  }
}).listen(PORT, '127.0.0.1', () => {
  console.log(`Test room: http://localhost:${PORT}  (LiveKit: ${LIVEKIT_URL})`);
});
