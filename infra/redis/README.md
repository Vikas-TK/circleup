# redis

Redis configuration, local setup, and shared key-prefix conventions for CircleUp services. Owner: Person B (Task B-02).

| File | Purpose |
|---|---|
| `redis.conf` | Redis 7 local-dev configuration (AOF + RDB persistence in `/data`, `256mb` memory cap, `volatile-lru` eviction). |
| `../../docker-compose.yml` | Runs `redis:7-alpine` on `circleup-net` port `6379` with `redis_data:/data`, `redis.conf` mounted read-only, and a `redis-cli ping` health check. |

---

## Connection Details (Local Dev Only)

| Where Your Code Runs | Host | Port | Env Var (Default) |
|---|---|---|---|
| Inside Docker (`circleup-net`) | `redis` | `6379` | `REDIS_HOST=redis`, `REDIS_PORT=6379` |
| Directly on your laptop (host) | `localhost` | `6379` | `REDIS_PORT=6379` (from `.env.example`) |

- **Spring Boot services:** `SPRING_DATA_REDIS_HOST=redis`, `SPRING_DATA_REDIS_PORT=6379`.
- **Node.js services (`media-service`, `expense-service`):** `redis://redis:6379` inside Docker (or `redis://localhost:6379` on host).
- **Security note:** Local dev Redis has no password inside the isolated `circleup-net` Docker network. Production deployments must enable Redis ACLs/`requirepass` and TLS, and must not expose port `6379` publicly.

---

## Key-Prefix Conventions

All CircleUp services share **one Redis instance**, so every key must follow a consistent namespace to prevent collisions:

```text
circleup:<domain-or-service>:<entity>:<identifier>[:<sub-key>]
```

### Naming Rules
1. **Always start with `circleup:`** and use **lowercase, colon-separated (`:`)** segments with no spaces.
2. **Use `_` for absent/global optional segments** (for example, global rules use `org:_:region:_`, matching `RedisRulesCache` in `libs/common`).
3. **Encode dynamic values** (such as `orgId` or `regionCode`) that could contain `:` or spaces (URL-encoding matches `RedisRulesCache.encodeSegment`).
4. **Always set a TTL** on cache, OTP, session, and rate-limit keys so `volatile-lru` can evict stale entries safely.
5. **Never store raw passwords, private keys, or PII** in Redis key names (keys show up in logs/`SCAN` output).
6. **Never use `KEYS *` in application code** — use `SCAN` with a prefix match instead (e.g., `MATCH circleup:media:*`).

### Reserved Key Prefixes

| Prefix / Pattern | Owner | Purpose | Recommended TTL |
|---|---|---|---|
| `circleup:rules:org:<orgId\|_>:region:<regionCode\|_>` | Shared (`libs/common`) | Shared resolved rules cache (`RedisRulesCache.DEFAULT_KEY_PREFIX = "circleup:rules"`) | `15m` (`900s`) |
| `circleup:auth:session:<sessionId>` | Person C (`auth-service`) | Active user sessions | Match session expiry |
| `circleup:auth:refresh:<tokenId>` | Person C (`auth-service`) | Refresh token state / rotation tracking | Match refresh TTL |
| `circleup:auth:otp:<targetHash>` | Person C (`auth-service`) | One-time verification codes | `5m`–`10m` |
| `circleup:auth:revoked:<jti>` | Person C (`auth-service`) | Revoked JWT IDs (denylist) | Remaining JWT lifetime |
| `circleup:ratelimit:<service>:<scopeId>:<window>` | Shared / APISIX | Sliding/fixed-window rate-limit counters | Window duration |
| `circleup:location:live:<groupId>:<userId>` | Person C (`location-service`) | Latest live coordinates per group member | `1m`–`5m` |
| `circleup:location:geo:<groupId>` | Person C (`location-service`) | Redis GEO set for group proximity queries | Refresh / `5m` |
| `circleup:group:meta:<groupId>` | Person A (`group-service`) | Cached group metadata | `5m`–`15m` |
| `circleup:group:members:<groupId>` | Person A (`group-service`) | Cached group member IDs / roles | `5m` |
| `circleup:media:album:<albumId>` | Person B (`media-service`) | Cached album metadata | `5m`–`15m` |
| `circleup:media:url:<mediaId>` | Person B (`media-service`) | Cached presigned MinIO download URLs | `<` URL expiry |
| `circleup:media:rules:org:<orgId\|_>:region:<regionCode\|_>` | Person B (`media-service`) | Media-specific resolved rules (`R-MED-1`..`4`) | `15m` (`900s`) |
| `circleup:expense:balance:<groupId>` | Person B (`expense-service`) | Cached group net balances | `2m`–`5m` (invalidate on write) |
| `circleup:expense:summary:<groupId>` | Person B (`expense-service`) | Cached group balance summary | `2m`–`5m` (invalidate on write) |
| `circleup:expense:rules:org:<orgId\|_>:region:<regionCode\|_>` | Person B (`expense-service`) | Expense-specific resolved rules (`R-EXP-1`..`3`) | `15m` (`900s`) |
| `circleup:call:active:<groupId>` | Person D (`call-service`) | Active/ringing call state for a group | Call duration / `5m` heartbeat |
| `circleup:call:room:<callId>` | Person D (`call-service`) | LiveKit room metadata cache | Call duration |
| `circleup:events:upcoming:<groupId>` | Person D (`events-service`) | Cached upcoming group events list | `5m` (invalidate on write) |
| `circleup:events:reminder:<eventId>:<offset>` | Person D (`events-service`) | Reminder idempotency / dedup markers | Until after event ends |

### Pub/Sub Channels

Use the `circleup:pubsub:` prefix so channel names stay distinct from key names:

- `circleup:pubsub:<service>:<topic>` (e.g., `circleup:pubsub:location:updates`, `circleup:pubsub:events:reminders`, `circleup:pubsub:rules:invalidated`).

---

## Start & Verify Locally

```powershell
# Start Redis and wait until healthy
docker compose up -d --wait redis
docker compose ps redis

# Basic health check (expects PONG)
docker compose exec redis redis-cli ping

# Confirm redis.conf settings loaded (AOF enabled, 256mb cap, volatile-lru)
docker compose exec redis redis-cli CONFIG GET appendonly maxmemory maxmemory-policy

# Quick write/read/TTL test using the shared prefix convention
docker compose exec redis redis-cli SET circleup:rules:org:_:region:_ '{"smoke":true}' EX 60
docker compose exec redis redis-cli GET circleup:rules:org:_:region:_
docker compose exec redis redis-cli TTL circleup:rules:org:_:region:_
docker compose exec redis redis-cli DEL circleup:rules:org:_:region:_
```

To reset Redis data locally (**wipes all local Redis keys in `redis_data`**):

```powershell
docker compose down -v
docker compose up -d --wait redis
```
