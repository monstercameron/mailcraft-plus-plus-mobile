# Security

Use [private vulnerability reporting](https://github.com/monstercameron/mailcraft-plus-plus-mobile/security/advisories/new) for this Android client. Include the app version, Android version, expected behavior and the smallest reproduction you can create with synthetic data.

Never post credentials, tokens, personal hostnames, messages, screenshots of live mail or raw logs. Keep signing and recovery keys outside the checkout. The only login used by the automated tests belongs to a local, temporary fixture.

If you exposed a secret, revoke or rotate it first. Removing the file from a later commit leaves earlier versions accessible. Review [the reader's trust boundaries](docs/reader.md#security-boundary) before testing.

For server issues, use [MailCraft++ security](https://github.com/monstercameron/mailcraft-plus-plus/security).
