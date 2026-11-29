# ADR 0008: The gateway is the only public surface (ngrok + Vercel)

**Status:** accepted (Phases 3, 7, 9)

## Context
The backend runs on a developer PC in Docker. The web app is on Vercel and the Android app is on phones, so both need a stable public URL. Nothing else may be reachable from the internet.

## Decision
- One ngrok tunnel on a free **static** domain exposes **only `api-gateway:8080`**. Every other port binds to `127.0.0.1` or is internal to Docker.
- The gateway:
  - verifies RS256 JWTs against identity's JWKS;
  - strips spoofed `X-User-Id`/`X-Role` headers;
  - answers `/internal/**` with 404, including path-traversal tricks;
  - rate-limits with Redis token buckets;
  - allows CORS only for exact origins (localhost and the Vercel domain).
- **Actuator is on a private management port (8079).** Prometheus and the Docker healthcheck can reach it; the tunnel can't (`GatewayIT` checks that actuator is a 404 on :8080 even with an admin token).
- The demo-only chaos route to mock-billers exists only when `GATEWAY_DEMO_CHAOS=true` and requires OPS/ADMIN at the edge.
- Browser and mobile clients send `ngrok-skip-browser-warning` (the CORS config allows it) to skip ngrok's HTML warning page.

## Consequences
- One URL serves the web app, the APK and the demos, and it never changes.
- The backend is online only while the PC and the tunnel run. That's acceptable for a portfolio project, and documented in the README and the release notes.
