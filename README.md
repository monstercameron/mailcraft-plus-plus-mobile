# MailCraft++ Mobile

[![Android checks](https://github.com/monstercameron/mailcraft-plus-plus-mobile/actions/workflows/android.yml/badge.svg)](https://github.com/monstercameron/mailcraft-plus-plus-mobile/actions/workflows/android.yml) · **Android 13+** · **ARM64** · **Private filing**

**Which email needs me right now?** A flight moved up an hour. A quote expires tomorrow. A sign-in code arrived two minutes ago. MailCraft++ Mobile puts those answers at the top of your inbox and lets you open the original message for context.

[Set up the server](https://github.com/monstercameron/mailcraft-plus-plus#deploy-on-your-own-host) · [Build the app](#build-the-app) · [Try fictional mail](docs/testing.md) · [Privacy and app lock](docs/reader.md) · [Contribute](CONTRIBUTING.md)

| Inbox | Message | Search | Codes |
|:--:|:--:|:--:|:--:|
| [![Inbox with two urgent deadlines](docs/personal-mail/android-inbox.png)](docs/personal-mail/android-inbox.png) | [![Quote with a deadline and saved summary](docs/personal-mail/android-detail.png)](docs/personal-mail/android-detail.png) | [![Bank and bookstore results for Harbor](docs/personal-mail/android-search.png)](docs/personal-mail/android-search.png) | [![Recent verification codes with copy buttons](docs/personal-mail/android-codes.png)](docs/personal-mail/android-codes.png) |

[All Mail](docs/personal-mail/android-all.png) · [Private folders](docs/personal-mail/android-folders.png) · [Settings in light mode](docs/personal-mail/android-settings.png) · [Settings in dark mode](docs/personal-mail/android-settings-dark.png)

These screens come from the Compose gallery on an ARM64 emulator. The messages, addresses and verification codes are fictional.

## One mailbox, two projects

| Project | What it does |
| --- | --- |
| [MailCraft++ web app and Go relay](https://github.com/monstercameron/mailcraft-plus-plus) | Connects to Gmail, serves the reader API and stores the synced mailbox. Use the web app to manage categories, AI filtering, summaries and reminders. |
| **MailCraft++ Mobile** | Reads that mailbox over HTTPS. Kotlin and Compose draw the interface. Rust parses MIME and HTML and finds verification codes on the phone. |

Follow the timeline down the left side of the list. A filled blue dot marks unread mail, a hollow gray dot marks read mail, and amber highlights urgent deadlines. Pull down at the top to check Gmail. **All Mail** combines Inbox, private folders and Archive in one newest-first list. Its timeline always shows when mail arrived, even for messages with deadlines. **Unread** finds older unread Inbox messages as you scroll. Both views use the same mailbox as the web app.

Use relay **v0.17.0** or newer for All Mail and on-demand sync. The app works with one synced Gmail account. It uses the relay's `/reader/v1` API and pins its shared Rust libraries to [MailCraft++ v0.12.1](https://github.com/monstercameron/mailcraft-plus-plus/tree/v0.12.1). The app and server can have different release numbers. Use this repository for Android changes and the [server repository](https://github.com/monstercameron/mailcraft-plus-plus/tree/main/relay) for API changes.

### Compose and manage mail

Use the pencil for a new message. In an open message, the star and envelope are at the top. Reply, reply all, forward and move to Gmail Trash are within thumb reach at the bottom. Use Previous and Next to step through the list in reading order. On smaller screens with large text, arrows take their place. The star is private to MailCraft. Opening an unread message marks it read in Gmail. Tap the envelope to mark it unread again. List previews and copies opened from **Saved on device** leave Gmail unchanged. Delete moves mail to Gmail Trash. Saved offline copies stay on the phone until you remove them.

These controls require relay **v0.20.0** or later. Connect Gmail sending from the web client first. On relay **v0.21.0** or later, add Bcc recipients and attach up to five files (5 MiB total). Replies can include the original text. Forwarding includes the visible text. Choose any files you want to send explicitly. Find unsent messages under **Folders → Drafts** on this phone.

### Learned Filing

With relay **v0.19.0** or later, long-press an Inbox message or tap **File similar** while reading. Choose a private category or keep the message in Inbox. Preview the sender, subject phrase or conversation before confirming. You can include other Inbox matches and remember the decision for new arrivals independently. In a private category, use **Move to Inbox** to return just the open message and keep the rule for future mail. Open **Folders → Learned Filing** to undo the latest batch or forget a future match.

The phone signs each change with its enrolled key. The relay shows approved changes immediately. The web editing tab applies the existing MailCraft category rule when it syncs and handles future matches with automatic filtering. Gmail stays unchanged. No Jev credits are used for the preview.

### What you can do

- **Catch deadlines.** See overdue mail, today's deadlines and tomorrow's commitments first. Important includes filed mail. Swipe back or tap the arrow to return to your list. Opening All Mail from Folders takes you back to Folders.
- **Find something fast.** Search senders, subjects, folders, categories, summaries and previews. Combine filters like `from:team subject:quote is:unread` on relay v0.21.0 or later. Copy a recent code in one tap. A **Check expiry** hint appears when the phone recognizes a time limit in minutes that may have passed. You can still copy the code. Never-scan exclusions also apply on the phone.
- **Check private folders.** See unread and read counts below each folder name, including messages outside the visible list. Choose **All** or **Unread** inside a folder. Unread covers the entire folder and stays selected through refresh and opening a message. Folder filtering requires relay v0.18.0 or later.
- **Read comfortably.** Choose system, light or dark mode. Read formatted email with images hidden. Show them once or remember a choice for that message.
- **Manage this phone.** The Settings gear opens appearance, mail alerts, app lock, updates and sign-out. Back returns to the same message or list.
- **Keep alerts discreet.** Optional background checks use Android's scheduler. Notifications hide the sender, subject, body and codes. Delivery can be delayed by power management.

Scroll continuously through mail lists. Android loads the next batch as you approach the end and reloads earlier messages as you scroll back. Inside an open message, **Previous** and **Next** move between adjacent messages in the list. **Save to device** keeps an encrypted copy in **Folders → Saved on device** until you remove it. See [local storage and retention](docs/reader.md#local-storage). Search covers the indexed fields and previews. The phone makes no model requests.

## Build the app

**Already run MailCraft++?** If your operator offers a signed APK on the web lock screen, you can install that build. Check its signing certificate with your operator. Each release build is tied to one relay.

**Building your own?** Install Git, JDK 21, Rust stable with rustup, and Android SDK command-line tools. Set `ANDROID_HOME` to the SDK directory and put `sdkmanager` on your path. The Gradle wrapper builds the Rust library for you. No separate checkout, Gmail credentials or AI keys are needed to compile.

```sh
git clone https://github.com/monstercameron/mailcraft-plus-plus-mobile.git
cd mailcraft-plus-plus-mobile
rustup target add aarch64-linux-android
sdkmanager "platforms;android-37.0" "build-tools;36.0.0" "ndk;27.2.12479018"
./gradlew assembleRelease -PreaderOrigin=https://mail.example.org
```

Replace `https://mail.example.org` with your own HTTPS origin. Omit the trailing slash, path, credentials and query. On Windows use `.\gradlew.bat` in place of `./gradlew`. The relay address is visible in the APK.

The unsigned package is at `build/outputs/apk/release/PersonalReader-release-unsigned.apk`. [Sign it and make it available on your relay](docs/distribution.md). Then sign in with the relay owner's password and any required second factor.

### Update without Google Play

Tap the gear in the top right and select **Settings → Check for updates**. This also works before sign-in. On versions 0.13.x and 0.14.x, use **Folders → Check for updates**. The app asks your own relay for the available version and download size. Tap **Download** to fetch it. MailCraft++ checks that it is a newer build of the same app with the same signing certificate.

If Android prompts for permission, tap **Open settings**, enable **Allow from this source** for MailCraft++ and return. Tap **Install update** and confirm in Android. You can turn the permission off again afterward. No background downloads or automatic installs run.

On an older version, install the latest signed APK from your relay's web lock screen once, over your existing app. If the signing keys do not match, contact your operator before proceeding. Uninstalling removes local settings and device keys.

### Before you put mail on a phone

**Lock on exit is off by default.** Anyone who can open your unlocked phone can read your signed-in mailbox. Enable **Settings → App lock** for a supported strong fingerprint, face unlock or owner sign-in. If the phone goes missing, revoke both the reader and alert sessions in the web app's Security settings.

Remote images can reveal your IP address and open time to the image host after approval. [Read about images, credentials and session lifetimes](docs/reader.md).

## Development

Start with [testing](docs/testing.md) or the [contribution guide](CONTRIBUTING.md). Share only synthetic examples in issues. [Report security issues privately](SECURITY.md).

This independent Android companion builds on [MailCraft](https://github.com/UCSLabs/mailcraft) and [MailCraft++](https://github.com/monstercameron/mailcraft-plus-plus). It is maintained separately from UCS Labs. Code is available under [MIT](LICENSE-MIT) or [Apache 2.0](LICENSE-APACHE). See [NOTICE](NOTICE) for authorship and third-party credits.
