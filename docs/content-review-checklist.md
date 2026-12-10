# Content and review checklist

The guides are maintained in `apps/web/scripts/guides.mjs`; other static page copy is in `apps/web/scripts/site.mjs`. Run `npm run build` to regenerate the HTML before deploying. Do not edit only the generated pages, since the next build overwrites them.

## Before deployment

- Test Android → Windows, Android → Android, iPhone → PC and PC → iPhone on actual devices. Record the operating systems, browser versions, date, network, file sizes and observed outcomes. Update compatibility statements only after verification; do not present the existing local Chromium tests as physical-device results.
- Test automatic discovery and one-time-code pairing between different discovery scopes; verify codes expire, are single-use and cannot signal to unrelated peers. Test local-network, direct non-local peer-to-peer and TURN-relayed routes where available. Test acceptance and refusal, saving, interruptions, blocked downloads and low storage. Confirm route labels match the selected ICE candidate pair.
- Verify `PUBLIC_SITE_URL`, `VITE_SIGNAL_URL`, the actual public HTTPS/WSS deployment and every generated URL. Confirm the support email receives mail. Review privacy and terms against real hosting, logs, retention, operator and providers; do not publish invented details.
- Check the live pages with JavaScript enabled and disabled, on mobile and desktop, and use Search Console URL Inspection to verify rendering, canonical URLs and indexing. Submit the live sitemap if appropriate.
- Review each guide for accuracy, useful examples and duplication. Incorporate real user feedback and keep content current. Do not add fake screenshots, fabricated reviews, traffic or test results.
- Before enabling advertising, follow `docs/adsense.md`, including applicable consent and privacy review. A publisher ID or ads.txt entry alone does not establish eligibility.

## Request review

After deployment, genuine device testing and ongoing improvements, request review from AdSense's Sites page. There is no guaranteed outcome. Search Console manual actions and AdSense site reviews are separate processes; check each only if relevant.

## Font licensing

The Circular font files were supplied with the design request and are included in the website assets. Before public deployment, confirm that the applicable license permits web embedding, hosting, and distribution for this site. Replace them with a licensed alternative if it does not.
