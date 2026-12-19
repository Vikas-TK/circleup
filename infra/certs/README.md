# CircleUp Development Certificates (`infra/certs`)

This directory contains the certificate generation script and documentation for CircleUp's local development Public Key Infrastructure (PKI). All generated keys and certificates are excluded from Git by [`.gitignore`](.gitignore) and must **never** be committed.

---

## Architecture Coverage (T6: TLS + mTLS)

- **Browser / Client → APISIX (`https://localhost:9443`):** TLS using `apisix/apisix.crt` and `apisix/apisix.key`, signed by the CircleUp Dev Root CA (`ca/ca.crt`).
- **APISIX → Backend Services (HTTPS):** Upstream TLS verified against `ca/ca.crt` using each service's certificate (`<service>/<service>.crt`).
- **Service ↔ Service (gRPC over mTLS):** Mutual TLS using `ca/ca.crt` as the trust root and each service's certificate/key (`<service>/<service>.crt`, `<service>/<service>.key`) with both `serverAuth` and `clientAuth` extended key usage.

---

## Prerequisites

- **Bash 4+** (Linux, macOS, WSL, or Git Bash on Windows)
- **OpenSSL 1.1.1+ or 3.x** available on `PATH`

> **Windows note:** Run from **Git Bash** or **WSL**. The script sets `MSYS_NO_PATHCONV=1` and uses temporary OpenSSL config files to avoid MSYS2 subject path mangling.

---

## Quick Start

From `infra/certs/`:

```bash
chmod +x generate-certs.sh
./generate-certs.sh
```

### Options

| Command | Behavior |
|---|---|
| `./generate-certs.sh` | Idempotent. Creates `ca/` and any missing gateway/service certs without overwriting existing ones. |
| `./generate-certs.sh --renew-leaves` | Preserves `ca/ca.crt` and `ca/ca.key`, regenerates all APISIX and service leaf certificates. |
| `./generate-certs.sh --force` | Regenerates the Root CA **and** all leaf certificates. |
| `./generate-certs.sh --verify` | Verifies all existing certificates against `ca/ca.crt` and checks key-pair matches. |

### Testing on a Phone Browser over HTTPS (Location Geolocation)

Browser `navigator.geolocation.watchPosition` requires a secure context (HTTPS). When testing from a phone browser on your local Wi-Fi network, include your laptop's LAN IP in the APISIX SANs without regenerating the CA:

```bash
LAN_IP=192.168.1.50 ./generate-certs.sh --renew-leaves
```

You can also pass comma-separated values via `LAN_IP` or `EXTRA_DNS`:

```bash
LAN_IP=192.168.1.50,10.0.0.12 EXTRA_DNS=circleup.local ./generate-certs.sh --renew-leaves
```

---

## Generated Output Structure

```text
infra/certs/
├── .gitignore                 # Tracked: ignores all generated certs/keys
├── README.md                  # Tracked: this guide
├── generate-certs.sh          # Tracked: Dev CA + leaf cert generator
├── ca/                        # Git-ignored
│   ├── ca.crt                 # Dev Root CA certificate (distribute to all trust stores)
│   ├── ca.key                 # Dev Root CA private key (NEVER mount into containers)
│   └── ca.srl                 # OpenSSL serial tracker
├── apisix/                    # Git-ignored
│   ├── apisix.crt             # Gateway TLS cert (SANs: apisix, localhost, host.docker.internal, 127.0.0.1, ::1, optional LAN_IP/EXTRA_DNS)
│   └── apisix.key             # PKCS#8 private key
├── auth-service/              # Git-ignored (auth-service.crt, auth-service.key)
├── call-service/              # Git-ignored (call-service.crt, call-service.key)
├── media-service/             # Git-ignored (media-service.crt, media-service.key)
├── events-service/            # Git-ignored (events-service.crt, events-service.key)
├── location-service/          # Git-ignored (location-service.crt, location-service.key)
├── expense-service/           # Git-ignored (expense-service.crt, expense-service.key)
└── group-service/             # Git-ignored (group-service.crt, group-service.key)
```

### Key & Certificate Specifications

- **Key format:** RSA PKCS#8 PEM (`-----BEGIN PRIVATE KEY-----`) — 4096-bit for CA, 2048-bit for leaf certs. PKCS#8 works directly with Apache APISIX, Spring Boot PEM SSL bundles, and `grpc-netty-shaded` (`GrpcSslContexts`).
- **Root CA extensions:** `basicConstraints = critical, CA:TRUE, pathlen:0`, `keyUsage = critical, keyCertSign, cRLSign`.
- **Leaf extensions (APISIX & all 7 services):** `basicConstraints = critical, CA:FALSE`, `keyUsage = critical, digitalSignature, keyEncipherment`, `extendedKeyUsage = serverAuth, clientAuth`.
- **Service SANs:** Each `<svc>-service` certificate includes `DNS:<svc>-service`, `DNS:<svc>`, `DNS:localhost`, `DNS:host.docker.internal`, `IP:127.0.0.1`, and `IP:::1`.

---

## Certificate Distribution in Docker & Services

1. **Least privilege:** Mount **only** `./infra/certs/ca/ca.crt` (read-only) and the container's own folder (`./infra/certs/<service>/`) read-only. Never mount `ca/ca.key` or another service's private key.
2. **APISIX:** Mount `ca/ca.crt`, `apisix/apisix.crt`, and `apisix/apisix.key` read-only into the `apisix` container for TLS termination on `9443` and upstream verification.
3. **Spring Boot & gRPC services:** Mount `ca/ca.crt` + `<service>/<service>.crt` + `<service>/<service>.key` into `/etc/circleup/certs/` (or your compose mount path) for Spring Boot PEM SSL (`server.ssl` / `spring.ssl.bundle.pem`) and `MtlsServerConfig` / `MtlsChannelFactory`.
4. **Linux container UID note:** Private keys default to mode `600` (`CERT_KEY_PERMS=600`). If a Linux Docker container runs as a non-root UID that cannot read host-owned `600` bind mounts, set `CERT_KEY_PERMS=644` (dev only) or adjust container user mapping.
5. **Browser / Phone trust (optional):** Import `ca/ca.crt` into your OS/browser/phone trust store as a trusted root CA to avoid self-signed warnings on `https://localhost:9443`.

---

## Verification

Run the built-in verification:

```bash
./generate-certs.sh --verify
```

Inspect SANs and extensions for a specific certificate:

```bash
openssl x509 -in auth-service/auth-service.crt -noout -text | grep -A 3 "Subject Alternative Name"
openssl x509 -in auth-service/auth-service.crt -noout -text | grep -A 2 "Extended Key Usage"
```

Verify a running TLS/mTLS endpoint once services are up:

```bash
openssl s_client -connect localhost:9443 -CAfile ca/ca.crt
```
