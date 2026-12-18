# livekit

LiveKit carries the audio and video of group calls. Owner: Person D.

| File | Purpose |
|---|---|
| `livekit.yaml` | Server config (ports, room defaults). No secrets. |
| `../compose/livekit.compose.yml` | The Docker service, included by the root `docker-compose.yml`. |
| `test-room/` | Small local page to check that two browser tabs can join one room. |

## Ports

| Port | Used for |
|---|---|
| 7880/tcp | Signalling (WebSocket) and HTTP API |
| 7881/tcp | Audio/video fallback when UDP is blocked |
| 7882/udp | Audio/video |

## Settings

Defaults work without a `.env`. To change them, copy `.env.example` to `.env`.

| Variable | Meaning |
|---|---|
| `LIVEKIT_API_KEY`, `LIVEKIT_API_SECRET` | Used to sign join tokens. Call Service must use the same values. Secret: 32+ characters. |
| `LIVEKIT_NODE_IP` | Address browsers use for audio/video. `127.0.0.1` for tabs on the same laptop. Set it to the laptop's Wi-Fi IP to join from a phone. |

## Check that two tabs can join

Run from the repo root (needs Docker and Node.js):

```
docker compose up -d livekit
docker compose ps livekit
node infra/livekit/test-room/server.mjs
```

1. Wait until `docker compose ps livekit` shows `healthy`.
2. Open http://localhost:5180 in two tabs and press **Join** in both. Allow camera and microphone.
3. Each tab should list the other user and show two videos.

The test page is for this laptop only: browsers allow the camera on `localhost` or HTTPS, not on a plain `http://` LAN address.
