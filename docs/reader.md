# Reading mail on Android

[Back to setup](../README.md)

Tap the gear at the top right to open **Settings**. Before sign-in you can change the appearance or check for updates. Unlock to manage notifications, app lock and sign-out. Use Back to return to your mail.

Short Android toasts confirm changes to mail alerts, app lock and appearance without moving the message list. A copy confirmation never includes the verification code. Errors that need attention stay on screen.

## Local storage

Scroll through mail lists in either direction. The app loads 30 messages at a time and keeps up to 120 rows in the active list. Use **Previous** and **Next** inside an open message to step to its neighbors, even across a batch boundary. Pull down to refresh. MailCraft uses one card in Android’s Recent Apps. Opening the app repairs a hidden card left by an external launch. With App lock off, you can switch back to the current screen. With App lock on, the card hides the mail preview and returning requires unlocking. Android can still reclaim the process.

Android caches ordinary list pages for 15 minutes and opened messages for 24 hours. Up to 128 temporary records or 32 MiB are retained. Expired records are pruned during cache use. A change in mailbox revision invalidates cached results for that view. Search and Codes list pages bypass the cache.

**Save to device** stores the rendered message independently of the temporary cache. Find it under **Folders → Saved on device**. To remove just that copy, open it and tap **Saved** and then **Remove copy**. Saving includes the text and supported formatting available to the reader. It does not download attachments or external images. Copies remain even if the original is removed. The database is private to the app and excluded from Android backup and transfer. Clearing app data, uninstalling the app or losing the device key can make saved copies unrecoverable.

The app encrypts record contents with AES-256-GCM before writing SQLite, using an Android Keystore key. Timing, length and opaque lookup values are database metadata. Sign-out clears temporary mail. Saved copies stay on the device behind owner sign-in. Local mail remains available during brief outages within an unlocked session. Starting a new session requires the relay.

## HTML and images

The Android reader uses MailCraft’s Rust MIME and HTML readers to turn the visible message into native text, headings, emphasis, lists and quotes. It stacks table cells for narrow screens. Scripts, forms, sender fonts, remote backgrounds and embedded web pages cannot run. Unsupported or oversized formatting falls back to readable text. Tap an HTTPS link to inspect the destination before opening it outside MailCraft.

Images start hidden, including pictures embedded in the message. **Show once** lasts only for this view. **Image settings** lets you always show or keep blocking images for this email, or return to **Ask every time**. The choice stays on this device, keyed to the message and image sources. It never grants permission to the entire sender. Opening another message requires its own choice.

An approved remote image is fetched directly by the phone. The host may learn your IP address and when you opened the message. The reader uses a separate cookie-free HTTPS client, filters network destinations and rejects redirects. It skips tiny declared tracking pixels, but larger images can still track opens. Only bounded PNG, JPEG, GIF and WebP pictures are eligible. Some inline pictures, large downloads and complex layouts may be omitted.

## App lock

**Lock on exit** starts off. After a successful sign-in, anyone who can open the unlocked phone can read the mailbox. Open **Settings → App lock** to change this. With the switch on, leaving the app hides the mail. **Lock now** also becomes available. Android chooses an enrolled strong fingerprint or face sensor. A phone without a supported biometric uses the owner password and any required second factor. The app never receives a fingerprint or face image.

**Sign out** removes the phone key and stops local mail alerts. To disconnect a lost phone, revoke **Android reader** and any separate **Android mail alerts** entry in web Security. Reconnect with owner sign-in if you change biometrics, revoke the device or reach the 30-day device limit.

## Appearance

Open **Settings → Appearance**. **System default** follows Android as it changes. **Light** and **Dark** override the phone setting until you choose another option. The choice stays on this device across locks and restarts.

## Back navigation

Swipe inward from either edge, press Android Back or tap the back arrow to return one screen. Opening **All Mail** from **Folders** brings you back to **Folders**. Switching tabs remembers the previous list, including a folder’s **Unread** selection or a search term. Opening **Inbox** resets the path. Back at Inbox sends MailCraft to the background.

Back closes the keyboard or the top dialog first. Leaving an edited draft asks before discarding it. The app keeps up to eight recent list locations in its encrypted task state.

## Background mail alerts

Unlock the reader, turn on **Settings → Mail alerts** and allow Android notifications. Use the same switch to turn them off. The initial list follows changes to Gmail flags, filing and saved mailbox settings. Pull down from the top of the list to check Gmail immediately. If a scan is already underway, requests share it. When browsing older messages, refresh to return to the latest results. If the underlying mailbox changes, the reader keeps your current results until you refresh. Open messages stay in place.

**All Mail** shows synced Inbox messages including those filed into private folders or Archive. Newest comes first, even when an older message has a deadline or importance mark. Junk, drafts and deleted mail are excluded. This view does not import additional Gmail folders. **Unread** covers the entire synced Inbox. Inside **Folders**, open a folder and select **Unread** to see only its unread messages across all pages. Refresh and Back from a message keep that choice. Each newly opened folder starts on **All**. Opening an unread message, including with **Previous** or **Next**, sends a signed Mark read action to the relay. Once Gmail confirms it, the message leaves the Unread list when you return. Tap the envelope to mark it unread again. Scrolling past a preview, restoring a screen and opening a copy from **Saved on device** leave read flags unchanged. If the action fails, the app keeps the message unread and shows a notice. On a phone using a biometric signing key, Android asks for confirmation. Switching apps stops the foreground timer. Background alerts follow the same privacy rules with either lock setting.

The Go relay checks Gmail. Android schedules a small check roughly every 15 minutes when connected and battery allows. Sleep and power management can delay delivery. Multiple arrivals produce one private notification without sender, subject, body or codes. Opening the reader loads current mail after sign-in. There is no always-on phone connection or third-party push service.

The signed-in reader can request a separate grant at `/reader/v1/alerts`. Android Keystore protects the locally stored grant and random cursor. The grant can only check `/reader/v1/arrival` and log itself out. A new Gmail UID advances the cursor, so restoring messages into Gmail Inbox can also trigger an alert. Revoke **Android mail alerts** under Security on the web. Grants expire after 90 days or a relay restart. When prompted, unlock and enable alerts again.

## Security boundary

The HTTPS relay accepts JSON POSTs at `/reader/v1/login`, `/reader/v1/page`, `/reader/v1/status` and `/reader/v1/logout`. A reader token cannot authenticate a browser session. On an enrolled phone, an access token lives in memory for up to seven days from issue. Checking mail does not extend it. The relay can end access sooner. A legacy sign-in without a phone key still gets a 15-minute token. The reader checks its status every ten seconds in the foreground. A stolen token can read mail until rotation, expiry or revocation.

The Android reader registers a P-256 public key during owner sign-in. The private key stays on the phone. With biometrics enabled Android Keystore requires a strong biometric for each signature. Password-only lock mode uses a temporary key discarded on exit. Device registration lasts up to 30 days. Relay v0.18.1 and later can restore enrolled public keys after restart when configured with a mounted password verifier and an unsealed startup. Other configurations require owner sign-in after restarting. A fresh one-minute challenge from `/reader/v1/challenge` must be signed to rotate the access token via `/reader/v1/resume`. Changing lock mode also requires a signature from the current key. `/reader/v1/pause` retires a locked reader's access token without removing its device registration. A network outage can delay server-side invalidation. No owner password, authenticator code or reader token is saved to disk.

Use a trusted TLS endpoint. Keep request bodies, Authorization, X-Reader-Arrival and X-Reader-Token out of proxy logs. The optional extra browser sync encryption does not cover these routes. The release app uses system certificate trust, blocks cleartext and refuses redirects. Debug builds use a temporary test certificate with a fixed emulator origin.

The reader allows screenshots and screen recordings. Visible messages and verification codes may appear in captures. Check the image or recording before sharing it. It excludes app data from backups. Copied codes are flagged sensitive. Clearing the clipboard after a minute is best effort and only applies to an unchanged copy. Other software may retain clipboard data.

## Correct a missed category

Choose **File similar** on an Inbox message. Preview up to five subjects and the total before applying. Use a phrase of three or more characters to narrow the results to a subset of the same sender. Each batch is limited to 500 messages. Thread matching needs message IDs. If the mailbox changes while reviewing a preview, reload and check the new results.

On Mobile v0.23.0 with relay v0.21.0, open a categorized message and choose **Move to Inbox** to preview and return just that message. This keeps the rule for future mail and leaves Gmail unchanged.

Filing requires an enrolled phone on relay v0.19.0 or newer. The reader token cannot change mail by itself. Android signs the exact request with the enrolled key and requires biometric confirmation for biometric keys. The relay keeps corrections in its encrypted database. Independent background notifications have no filing or message access.

## Writing and changing messages

With v0.20.0 or newer on both sides, use the pencil on a mail list or the action row above an open message. The phone asks for the visible reply addresses and shows them for review. Reply all omits your account, duplicates and hidden recipients. A reply can include the original text. A forward contains the text shown by the reader. Original files and inline images stay out of the new message. With Mobile v0.23.0 and relay v0.21.0, you can add Bcc and choose up to five files totalling 5 MiB. Review the filenames before sending.

Find encrypted drafts under **Folders → Drafts** on the same device. This includes files added to a draft. A saved draft is local to this installation and does not appear in Gmail Drafts. Sending successfully or discarding the draft removes the local copy.

Combine search terms with `from:`, `subject:`, `is:read`, `is:unread`, `after:2026-03-01` and `before:2026-04-01`. Dates use UTC and include the start day up to the beginning of the end day. Search covers the synced Inbox and private folders.

Mail actions use a separate request signed by the enrolled phone. The relay checks freshness and consumes each signed request once. If delivery is uncertain, check Gmail Sent before composing the same message again. Marking important updates MailCraft. Marking read or unread changes Gmail. Confirming Delete moves the message to Gmail Trash. A permanent saved copy can still be opened from Saved on device.
