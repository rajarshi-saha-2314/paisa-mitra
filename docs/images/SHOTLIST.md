# Screenshot shot list

Save each file here (`docs/images/`) as a PNG, about 1400 px wide for the web shots and phone resolution for the mobile ones. The README already has their slots, commented out.

Set-up: `make up-all && make seed`, then `make web` for http://localhost:5173 and `make observe` for http://localhost:3000.

| File | What to capture | How |
|---|---|---|
| `web-bill-pay-unknown.png` | Agent **Bill pay**, showing the orange "Waiting for the biller… Do not pay again" alert and the timeline | Log in as `+919000000001` / `agent-demo-123`. In another tab, as admin, open **Chaos panel** → "Timeouts → UNKNOWN". Pay a bill and capture while it shows UNKNOWN. (After ~15 s it turns COMPLETED; that's a good second shot.) |
| `web-recon.png` | Ops **Recon & settlement** with several exceptions of different types | Chaos panel → report mismatches (drop 25%, mismatch 20%, phantom 1) → Apply. Make a few bill payments, then **Run reconciliation** for today |
| `web-chaos.png` | Ops **Chaos panel** | Any state |
| `grafana.png` | Grafana "PaisaMitra overview", with non-zero graphs | Run `make demo` once or twice first, then wait a minute for the rates to show |
| `mobile-home.png` | Customer app home: balance + recent transactions | APK or Expo Go, log in as `+919100000001` / MPIN `4829` |
| `mobile-offline.png` | A receipt or home with the orange "Offline · showing data as of HH:MM" banner | Open a receipt once, switch on airplane mode, go back and open it again (screens reload when shown) |

Optional: a 10–20 s GIF of the bill-pay UNKNOWN → COMPLETED flow (`web-bill-pay.gif`).
