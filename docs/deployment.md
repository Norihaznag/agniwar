# Deployment

This is a deployment starting point, not a production-readiness certification. Complete physical-device, load, security, storage, and multi-GB tests before launch. Configure a real hostname, operator contact, legal disclosures, and monitoring.

## Signaling service

Run Node 20+ behind a TLS reverse proxy that supports WebSocket upgrades and `/signal`. Set:

- `PORT` (default `8787`).
- `ALLOWED_ORIGINS` to exact comma-separated frontend origins, e.g. `https://your-domain.example` (no trailing slash). The production default permits local Vite on localhost/127.0.0.1 port 5173. Local development (`--lan`) also permits HTTP on port 5173 for this server machine’s own private IPv4 addresses; another hostname or port requires an exact configured origin.
- `MAX_CONNECTIONS` (default 1000); choose a lower limit based on tested resources.
- `TRUST_PROXY=true` **only** if the trusted ingress strips incoming X-Forwarded-For and replaces it with the actual client IP, and the Node port cannot be reached directly. Otherwise clients can spoof discovery scopes and the rate-limit key. If false behind a proxy, all users may be grouped under the proxy IP. Account for platform-specific forwarding chain behavior.

```sh
npm ci
npm run build
PORT=8787 ALLOWED_ORIGINS=https://your-domain.example npm --workspace server start
```

Terminate TLS at the proxy and use `wss://` publicly. `/health` provides a simple health check. Configure proxy idle timeouts to allow 30-second pings; enforce additional ingress connection and rate limits. Do not log full signaling messages. A single instance is required for one shared presence map. Public deployment runs without `--lan`; do not expose the local subnet-discovery development mode to the public internet.

## Frontend (Vercel or Cloudflare Pages)

On Vercel, keep the repository root as the project root, use `npm run build` and output `apps/web/dist`. Keep the existing production `VITE_SIGNAL_URL`; set `PUBLIC_SITE_URL=https://www.agniwar.com` for canonical metadata. The build generates the content pages before Vite builds the app. Confirm the deployment and routes after publishing.

Set build command `npm ci && npm run build` and output directory `apps/web/dist`. Build-time variables:

- `VITE_SIGNAL_URL=wss://signal.your-domain.example/signal` (required for public deployment).
- `PUBLIC_SITE_URL=https://your-domain.example` (an HTTPS origin with no path): generates canonicals, sitemap, and Article/BreadcrumbList structured data for static guide and information pages. The default is https://www.agniwar.com. The root application HTML also declares that default homepage canonical; update its canonical and social URLs when changing the primary domain.
- `PUBLIC_CONTACT_EMAIL=support@agniwar.com`: publishes the support address; this is the default unless overridden.
- Optional `VITE_TURN_URL`, `VITE_TURN_USERNAME`, `VITE_TURN_CREDENTIAL`: configure a TURN service. **All Vite variables are public in the browser bundle. Do not embed permanent privileged credentials.** Time-limited TURN credentials need an additional trusted credential-issuance design not provided here.

The `_redirects` file serves the app at `/transfer`; static guide and legal pages are generated into directory indexes. The hosted site uses its public signaling service to arrange connections. On the same Wi-Fi, WebRTC may select local host candidates and send the file directly over the LAN; the route indicator reports the selected candidate pair. If automatic discovery misses a device, use the single-use 10-character pairing code. The hosted experience still needs internet access for signaling. For an internet-free LAN session, run the signaling and Vite servers on a computer on that network: start `npm run dev:server`, then `npm run dev:web -- --host 0.0.0.0`; open `http://localhost:5173/transfer` on the host and `http://HOST-LAN-IP:5173/transfer` on the other device. The development signaling server's `--lan` mode groups directly attached private IPv4 subnets only; use a trusted network and do not expose this development server to the public internet. Review CSP, security headers, cache behavior and routes for the actual host. The service worker caches the app shell/assets; its presence does not permit offline discovery or transfers. Test installability on target browsers, especially iOS.

## AdSense

The public publisher ID is configured in the ownership verification meta tag and `apps/web/public/ads.txt`. Deploy first, select **Meta tag** in AdSense and request review. Never place ad code on `/transfer`. Actual approval is Google's decision.

The AdSense library is loaded from page heads for publisher verification. A responsive ad unit is inserted only into individual guide articles when `PUBLIC_ADSENSE_SLOT` is set to a genuine numeric ad-unit ID; there is no `PUBLIC_ENABLE_ADS` switch. The transfer interface has no in-page ad unit, but the library can still load there. Before enabling placements, configure and test a Google-certified consent management platform appropriate to your visitors, review the operator's privacy, retention, contact and legal disclosures, and check Google publisher policies. Disclose other ad vendors enabled in the account. Set `PUBLIC_CONTACT_EMAIL` and `PUBLIC_SITE_URL` to the real public contact and site origin. Rebuild and redeploy, then verify the result on desktop and mobile. Disable page-level Auto ads on transfer routes so advertisements do not appear near transfer controls. The slot variable does not provide consent management or establish AdSense approval.

## Physical-device test plan

Test Android→Windows, Windows→Android, Android→Android, iPhone→Windows and Windows→Windows. Measure discovery/connection time, speed, CPU and memory on real devices, then test 10 MB, 100 MB, 1 GB and several GB where supported; multiple files, videos and APKs; weak/isolated Wi-Fi; denial; cancellation; disconnects; refresh; insufficient storage; SHA-256 integrity; direct and TURN paths. Record browser/OS versions and actual results. These tests have **not** been performed in this environment.
