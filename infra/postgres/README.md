# postgres

PostgreSQL initialization scripts, schemas, and local configuration for CircleUp services. Owner: Person B.

| File | Purpose |
|---|---|
| `init.sql` | Creates one dedicated database and user for each of the 7 CircleUp microservices on first container initialization. |

## Service Databases (Local Dev Only)

Mounted into `postgres:16-alpine` at `/docker-entrypoint-initdb.d/init.sql`.

| Service | Database | Username | Local Password | JDBC URL (from host) |
|---|---|---|---|---|
| `auth-service` | `auth_db` | `auth_user` | `auth_pass` | `jdbc:postgresql://localhost:5432/auth_db` |
| `location-service` | `location_db` | `location_user` | `location_pass` | `jdbc:postgresql://localhost:5432/location_db` |
| `group-service` | `group_db` | `group_user` | `group_pass` | `jdbc:postgresql://localhost:5432/group_db` |
| `media-service` | `media_db` | `media_user` | `media_pass` | `jdbc:postgresql://localhost:5432/media_db` |
| `expense-service` | `expense_db` | `expense_user` | `expense_pass` | `jdbc:postgresql://localhost:5432/expense_db` |
| `call-service` | `call_db` | `call_user` | `call_pass` | `jdbc:postgresql://localhost:5432/call_db` |
| `events-service` | `events_db` | `events_user` | `events_pass` | `jdbc:postgresql://localhost:5432/events_db` |

*(Inside Docker Compose on `circleup-net`, replace `localhost` with `postgres`.)*

## Initialize / Reset Locally

PostgreSQL only executes `/docker-entrypoint-initdb.d/init.sql` when the data volume is empty. To re-run initialization from scratch (**wipes local DB data**):

```powershell
docker compose down -v
docker compose up -d postgres
```

## Verify Databases & Users

```powershell
docker compose exec postgres psql -U circleup -d circleup -c "\l"
docker compose exec postgres psql -U circleup -d circleup -c "\du"
```
