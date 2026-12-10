# Preparing agniwar for AdSense

Approval is Google's decision and cannot be guaranteed. The site includes the publisher's verification meta tag and ads.txt entry. The AdSense library is loaded in page heads; an ad unit is not rendered unless a genuine numeric guide-article slot is configured. The transfer interface has no in-page ad unit, but the library can still load there. No consent manager is bundled.

1. Deploy to the public domain, verify ownership using the Meta tag option in AdSense, complete account tasks and request review.
2. Ensure every article is accurate, useful and maintained. Verify contact works. Review the privacy policy, terms, actual hosting and logging practices, retention and third-party services; legal text is not legal advice.
3. If approved, create a real display ad unit. Before enabling any ads, configure and test a Google-certified CMP appropriate to your audience and applicable law. Review the actual vendors and practices and update the privacy disclosure; test consent and withdrawal. The build flags do not provide consent management.
4. After approval and those checks, set `PUBLIC_ADSENSE_SLOT` to the genuine numeric ad-unit ID provided by your AdSense account. The build inserts one optional responsive placement within individual guide articles. There is no `PUBLIC_ENABLE_ADS` flag. Do not rely on the absence of an in-page slot to block page-level Auto ads; configure AdSense to exclude the transfer routes and avoid placements near controls.
5. Verify rendered placements on desktop/mobile and never click your own ads. The site can be declined even after these checks.

References: https://support.google.com/adsense/answer/7584263, https://support.google.com/adsense/answer/1346295, https://support.google.com/adsense/answer/1348695, https://support.google.com/adsense/answer/13554116.
