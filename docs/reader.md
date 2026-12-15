# Reading mail on Android

[Back to setup](../README.md)

Tap the gear at the top right to open **Settings**. Before sign-in you can change the appearance or check for updates. Unlock to manage notifications, app lock and sign-out. Use Back to return to your mail.

Short Android toasts confirm changes to mail alerts, app lock and appearance without moving the message list. A copy confirmation never includes the verification code. Errors that need attention stay on screen.

## HTML and images

The Android reader uses MailCraft’s Rust MIME and HTML readers to turn the visible message into native text, headings, emphasis, lists and quotes. It stacks table cells for narrow screens. Scripts, forms, sender fonts, remote backgrounds and embedded web pages cannot run. Unsupported or oversized formatting falls back to readable text. Tap an HTTPS link to inspect the destination before opening it outside MailCraft.

Images start hidden, including pictures embedded in the message. **Show once** lasts only for this view. **Image settings** lets you always show or keep blocking images for this email, or return to **Ask every time**. The choice stays on this device, keyed to the message and image sources. It never grants permission to the entire sender. Opening another message requires its own choice.

An approved remote image is fetched directly by the phone. The host may learn your IP address and when you opened the message. The reader uses a separate cookie-free HTTPS client, filters network destinations and rejects redirects. It skips tiny declared tracking pixels, but larger images can still track opens. Only bounded PNG, JPEG, GIF and WebP pictures are eligible. Some inline pictures, large downloads and complex layouts may be omitted.

## App lock

**Lock on exit** starts off. After a successful sign-in, anyone who can open the unlocked phone can read the mailbox. Open **Settings → App lock** to change this. With the switch on, leaving the app hides the mail. **Lock now** also becomes available. Android chooses an enrolled strong fingerprint or face sensor. A phone without a supported biometric uses the owner password and any required second factor. The app never receives a fingerprint or face image.

**Sign out** removes the phone key and stops local mail alerts. To disconnect a lost phone, revoke **Android reader** and any separate **Android mail alerts** entry in web Security. Reconnect with owner sign-in if you change biometrics, revoke the device, restart the relay or reach the 30-day device limit.

## Appearance

Open **Settings → Appearance**. **System default** follows Android as it changes. **Light** and **Dark** override the phone setting until you choose another option. The choice stays on this device across locks and restarts.

## Background mail alerts

Unlock the reader, turn on **Settings → Mail alerts** and allow Android notifications. Use the same switch to turn them off. The first page follows changes to Gmail flags, filing and saved mailbox settings. Pull down from the top of the list to check Gmail immediately. If a scan is already underway, requests share it. When browsing older pages, refresh to return to the latest results. Open messages stay in place.

**All Mail** shows synced Inbox messages including those filed into private folders or Archive. Newest comes first, even when an older message has a deadline or importance mark. Junk, drafts and deleted mail are excluded. This view does not import additional Gmail folders. **Unread** covers the entire synced Inbox. Inside **Folders**, open a folder and select **Unread** to see only its unread messages across all pages. Refresh and Back from a message keep that choice. Each newly opened folder starts on **All**. Filtering leaves read flags unchanged. Switching apps stops the foreground timer. Background alerts follow the same privacy rules with either lock setting.

The Go relay checks Gmail. Android schedules a small check roughly every 15 minutes when connected and battery allows. Sleep and power management can delay delivery. Multiple arrivals produce one private notification without sender, subject, body or codes. Opening the reader loads current mail after sign-in. There is no always-on phone connection or third-party push service.

The signed-in reader can request a separate grant at `/reader/v1/alerts`. Android Keystore protects the locally stored grant and random cursor. The grant can only check `/reader/v1/arrival` and log itself out. A new Gmail UID advances the cursor, so restoring messages into Gmail Inbox can also trigger an alert. Revoke **Android mail alerts** under Security on the web. Grants expire after 90 days or a relay restart. When prompted, unlock and enable alerts again.

## Security boundary

The HTTPS relay accepts JSON POSTs at `/reader/v1/login`, `/reader/v1/page`, `/reader/v1/status` and `/reader/v1/logout`. A reader token cannot authenticate a browser session. On an enrolled phone, an access token lives in memory for up to seven days from issue. Checking mail does not extend it. The relay can end access sooner. A legacy sign-in without a phone key still gets a 15-minute token. The reader checks its status every ten seconds in the foreground. A stolen token can read mail until rotation, expiry or revocation.

The Android reader registers a P-256 public key during owner sign-in. The private key stays on the phone. With biometrics enabled Android Keystore requires a strong biometric for each signature. Password-only lock mode uses a temporary key discarded on exit. The relay keeps the registration in memory for up to 30 days. A fresh one-minute challenge from `/reader/v1/challenge` must be signed to rotate the access token via `/reader/v1/resume`. Changing lock mode also requires a signature from the current key. `/reader/v1/pause` retires a locked reader's access token without removing its device registration. A network outage can delay server-side invalidation. No owner password, authenticator code or reader token is saved to disk.

Use a trusted TLS endpoint. Keep request bodies, Authorization, X-Reader-Arrival and X-Reader-Token out of proxy logs. The optional extra browser sync encryption does not cover these routes. The release app uses system certificate trust, blocks cleartext and refuses redirects. Debug builds use a temporary test certificate with a fixed emulator origin.

The reader allows screenshots and screen recordings. Visible messages and verification codes may appear in captures. Check the image or recording before sharing it. It excludes app data from backups. Copied codes are flagged sensitive. Clearing the clipboard after a minute is best effort and only applies to an unchanged copy. Other software may retain clipboard data.
