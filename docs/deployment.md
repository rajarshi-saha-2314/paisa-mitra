# Deployment: web dashboard on Vercel, backend on your PC via ngrok

```
Browser ──HTTPS──► Vercel (static React app)
   │
   └──HTTPS (XHR + JWT)──► ngrok static domain ──► api-gateway:8080 (Docker Desktop) ──► services
```

- The **backend never leaves your machine.** Only `api-gateway:8080` is tunnelled. Every other port is bound to `127.0.0.1`.
- The ngrok domain is **static**, so the Vercel build (and later the Android APK) can bake in one URL that never changes.

## 1. Local first

```bash
make up-all          # build + start the 11-container stack (gateway on http://localhost:8080)
make web             # dashboard on http://localhost:5173, talking to the local gateway
```

Log in as `admin` / your `ADMIN_BOOTSTRAP_PASSWORD` for the ops pages. To use the agent pages, onboard an agent (`POST /api/v1/agents`) and top up their float.

## 2. ngrok tunnel (one-time setup)

1. In the ngrok dashboard, copy your **authtoken** and claim your free **static domain** (Domains → e.g. `something.ngrok-free.app`).
2. Put both in the git-ignored `.env` at the repo root. Never paste the authtoken anywhere else:
   ```
   NGROK_AUTHTOKEN=<your token>
   NGROK_DOMAIN=something.ngrok-free.app
   CORS_ALLOWED_ORIGINS=http://localhost:5173,https://<your-project>.vercel.app
   ```
3. Restart the gateway so it picks up the CORS change, then open the tunnel:
   ```bash
   make up-all
   make tunnel          # runs the pinned ngrok/ngrok container, profile "tunnel"
   ```
4. Check it: `curl -H 'ngrok-skip-browser-warning: true' https://$NGROK_DOMAIN/.well-known/jwks.json` should return the public signing key. ngrok's inspector runs at http://localhost:4040.
   Actuator (health, metrics) is deliberately **not** on the public port: the gateway serves it on its private management port 8079, which only Docker's healthcheck and Prometheus can reach.

## 3. Vercel (one-time setup)

1. Vercel → **Add New Project** → import the GitHub repo.
2. **Root Directory:** `web-dashboard`. The framework is detected as Vite; `web-dashboard/vercel.json` sets the build command, SPA rewrites and security headers.
3. **Environment Variables** (Production): `VITE_API_BASE_URL = https://<your NGROK_DOMAIN>`.
4. Deploy. Add the resulting `https://<project>.vercel.app` to `CORS_ALLOWED_ORIGINS` (exact origin, no wildcard), then restart the gateway.

`VITE_API_BASE_URL` is compiled into the bundle, so redeploy after changing it.

## 4. Android app

The customer APK uses the same ngrok domain. See [mobile.md](mobile.md) for the EAS build.

## Security notes

- **Content-Security-Policy:** `vercel.json` sets `connect-src` to `'self'` plus ngrok domains only, and `script-src 'self'`. Once you know your domain, you can narrow `connect-src` to exactly `https://<your NGROK_DOMAIN>`.
- **Tokens:** the access token lives in memory only. The refresh token lives in `sessionStorage`: it survives a reload and is gone when the tab closes. Refresh tokens rotate on every use, and replaying an old one revokes the whole session.
- **Chaos panel:** `/api/v1/ops/*` requires an OPS/ADMIN JWT at the gateway, and the route exists only when `GATEWAY_DEMO_CHAOS=true`. Set it to `false` to remove the panel's backend from the public tunnel.
- **Stopping:** `make down` stops everything, including the tunnel. While the tunnel is down, the Vercel app shows network errors and nothing is reachable.
