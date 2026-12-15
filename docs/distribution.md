# Sign and distribute an Android build

[Build for your own relay](../README.md#build-the-app) first. A release has the application ID `work.mailcraft.personal`. Updates need the same signing key and a higher version code. Keep a protected backup of your key. A release for another operator signed with another key cannot update this package in place.

Use the JDK and Android build tools on your path. The commands prompt for passwords. Generate a key only for the first release, in a private directory outside this checkout.

```sh
keytool -genkeypair -keystore /private/path/reader.p12 -alias reader -keyalg RSA -keysize 3072 -validity 10000
```

Sign the Gradle output and verify the certificate before distribution.

```sh
apksigner sign --ks /private/path/reader.p12 --ks-key-alias reader --out MailCraft.apk build/outputs/apk/release/PersonalReader-release-unsigned.apk
apksigner verify --verbose --print-certs MailCraft.apk
```

If you want a download on [your MailCraft++ site](https://github.com/monstercameron/mailcraft-plus-plus#deploy-on-your-own-host), mount a directory containing only the signed `MailCraft.apk` read-only at `/site/android` in the relay container. The APK is public. Access to mail still requires sign-in.

The relay reads `assets/mailcraft-version.txt` from the package and calculates its MD5. Replace the file by atomic rename. Both lock screens and the response headers should then show the new values.

```sh
curl -I https://mail.example.org/android/MailCraft.apk
```

Look for `X-APK-Version` and `X-APK-MD5`. Use MD5 only to check for transfer errors. Verify authenticity with the signing certificate fingerprint through a trusted channel.
