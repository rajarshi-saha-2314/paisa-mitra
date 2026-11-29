# Customer mobile app (Expo / React Native)

`mobile-app/` is the customer's app: balance, transaction history and receipts, in Hindi or English. Customers never move money from the app. Every cash-in, cash-out and bill payment happens at the agent's counter, and cash-out needs the customer's OTP consent. So the app is read-mostly by design.

| Screen | What it does |
|---|---|
| Login | Phone + MPIN (`POST /api/v1/auth/customer/login`) |
| Set / reset MPIN | OTP to the customer's phone, then a new MPIN. The agent never sees it |
| Unlock | Phone's fingerprint / screen lock opens a saved session |
| Home | Wallet balance, KYC tier, 5 most recent transactions |
| History | Paged list (first page cached for offline use) |
| Receipt (`txn/[reference]`) | Amount, status, biller/account, state timeline |
| Settings | App + SMS language (EN/HI), log out |

Stack: Expo SDK 58, expo-router (`src/app`), TypeScript, `fetch` (no HTTP library), expo-secure-store, expo-local-authentication, AsyncStorage, NetInfo.

## Offline behaviour: never show success offline

- **Reads** (balance, history, receipts) go through a read-through cache (`src/offline/cache.ts`). When offline, the last good copy is shown under a banner: *"Offline · showing data as of 21:05"*. Old numbers are never presented as current.
- **Writes** go through a persisted outbox (`src/offline/queue.ts`). Today there is one write, the SMS-language preference (`PUT /api/v1/me/preferences`).
  - Each queued item's id is its `Idempotency-Key`, and every resend reuses it.
  - An item is removed only after the server returns 2xx. Only then does the UI say *"Saved on the server"*. Until then it says *"Waiting to send"*.
  - Transient failures (offline, timeout, 5xx) keep the item. A 4xx marks it FAILED and shows that state.
  - A newer change of the same kind replaces an unsent older one (latest intent wins).
  - The queue is flushed on reconnect, when the app returns to the foreground, and right after a change.
- **Logout** clears the cache and the queue, so a shared phone never shows the previous customer's data.

## Session on shared phones

- Access token in memory only.
- Refresh token in **expo-secure-store** (Android Keystore), only if the phone itself has a screen lock or biometrics. On an unsecured phone, nothing survives an app restart, so the MPIN is needed every time.
- Opening the app with a saved session asks for the phone's unlock (`expo-local-authentication`). It locks again after 2 minutes in the background.
- One shared refresh for parallel 401s. Two refreshes with the same token look like theft to identity-service, which revokes the whole session.

## Run and test

```bash
cd mobile-app
npm ci
npm run typecheck && npm test        # 18 Jest tests: queue, cache, client/session, formatting, translations
npx expo start                       # scan the QR with Expo Go (API: the ngrok domain unless EXPO_PUBLIC_API_BASE_URL is set)
```

The API base URL is compiled in from `EXPO_PUBLIC_API_BASE_URL`. `eas.json` sets it per build profile, and the `preview` profile uses the ngrok static domain. The tunnel must be up (`make tunnel`) for the APK to work.

**Demo customer:** an agent onboards the customer (`POST /api/v1/customers`), which texts an MPIN-setup OTP. In the dev profile, identity-service logs that OTP. The customer then sets an MPIN in the app via *Set or reset MPIN*.

## Build the APK (EAS cloud build)

One-time:
```bash
cd mobile-app
npx eas-cli@27.10.0 login            # your Expo account
npx eas-cli@27.10.0 init             # creates the EAS project; put the printed projectId in app.config.ts (extra.eas.projectId)
```
Each build:
```bash
npx eas-cli@27.10.0 build -p android --profile preview   # buildType apk, ~10-20 min in Expo's cloud
```
EAS prints a download link and QR code for the `.apk`. Install it on an Android phone. You may need to allow "Install unknown apps" for your browser. The APK is then attached to a GitHub Release.

Android package: `com.paisamitra.customer`. EAS generates and stores the signing keystore (never commit `*.jks`).
