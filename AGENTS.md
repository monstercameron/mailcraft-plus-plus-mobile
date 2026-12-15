# MailCraft++ Mobile

- Read README.md and CONTRIBUTING.md before editing. Keep the app buildable without a sibling checkout.
- Bump SemVer once per change set. Update VERSION and Cargo.toml together, refresh Cargo.lock, and keep release tags immutable.
- Keep provider keys and Gmail credentials on the relay. Never commit a personal relay address, mailbox data, live screenshots, local properties, signing keys or APKs.
- Preserve the read-only reader contract. Run Rust and Android checks in docs/testing.md. Test UI or session changes on a dedicated emulator with synthetic mail.
- Review and secret-scan the complete staged tree before publication. Never sign a public build with an operator's key or publish a configured APK without explicit authorization.
