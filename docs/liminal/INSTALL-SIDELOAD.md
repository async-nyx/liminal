# Installing a Liminal IPA (Sideloadly or SideStore)

> Install only an IPA that passed the release gate, from Liminal's own CI artifact, and only after
> checking its SHA-256. As of Phase 3.1 **no IPA meets that bar**: the gate is RED.

## Before you start

1. Download the artifact `Liminal-unsigned-ipa` (`Liminal.ipa` + `Liminal.ipa.sha256`) from the CI run
   (Actions → the iOS workflow → artifacts; kept 14 days).
2. Check the hash:
   - Windows: `certutil -hashfile Liminal.ipa SHA256`
   - Mac: `shasum -a 256 Liminal.ipa`
   It must match `Liminal.ipa.sha256` and the hash printed in the CI log.
3. Use a **separate, dedicated Apple Account** for signing. Don't use your personal Apple ID. Your
   Apple Account details go only to Apple's signing servers, never to Liminal.

## Free Apple Account limits (official)

Source: Apple, *Developer account overview*, https://developer.apple.com/support/compare-memberships/
(checked 2026-12-13):

- up to **10 App IDs**, which expire after 7 days;
- up to **3 devices**, expiring after 7 days;
- up to **3 apps per device**;
- provisioning profiles **expire 7 days from issuance**, after which the app must be re-signed.

Liminal has **two** bundle IDs: `app.liminal.ios` and the share extension `app.liminal.ios.share`.
With a free account, each install therefore uses 2 of the 10 weekly App IDs. Apple doesn't document
whether the share extension also counts towards the 3-app limit, and SideStore's docs don't say
either; treat that as unverified. To save App IDs, remove the extension when installing (Sideloadly:
*Remove Extensions*). The app still works without it; you only lose "Share to Liminal".

Liminal uses **no** App Groups, WidgetKit, push notifications, iCloud or other entitlements, so a free
Personal Team can sign it. Background audio and PiP use `UIBackgroundModes` in Info.plist, which needs
no entitlement. If a later phase adds a widget, that is another App ID and needs an App Group, so check
again then.

## Sideloadly (Windows or Mac)

Source: https://sideloadly.io (checked 2026-12-13). It works with free Apple Accounts. Apps signed
with a free account are valid for 7 days, and it can remove app extensions before install.

1. Install Sideloadly from sideloadly.io. On Windows it also needs the iTunes/iCloud versions it
   lists.
2. Connect the iPhone by USB and trust the computer.
3. Drag `Liminal.ipa` in and enter the dedicated Apple Account.
4. Advanced options: keep the bundle ID `app.liminal.ios`. Optionally *Remove Extensions*.
5. Start. On the iPhone: Settings → General → VPN & Device Management → trust the developer.
   On iOS 16 and later, also turn on Settings → Privacy & Security → **Developer Mode**.
6. Re-sign before 7 days are up, either manually or with Sideloadly's auto-refresh, which needs the
   computer on the same network.

## SideStore (on the iPhone)

Source: https://docs.sidestore.io/docs/faq (checked 2026-12-13). With a free account it can have 3
apps installed, including SideStore itself, and 10 App IDs a week. It refreshes apps in the background
to keep the 7-day period from expiring.

1. Install SideStore once, following docs.sidestore.io. This needs a computer once, and a pairing file.
2. In SideStore: **+** → choose the verified IPA.
3. Refresh from SideStore before 7 days are up.

SideStore uses its own on-device loopback connection (see its docs) **while it signs or refreshes
apps**. That is SideStore's own mechanism, not part of Liminal. Liminal itself uses no VPN, proxy or custom DNS.

## After installing

- Settings → Licenses and source: shows GPL-3.0, upstream credit and third-party notices.
- Settings → Engine: shows the bundled pinned engine. It never says "updated".
