# Contributing to MailCraft++ Mobile

Open Android UI, device security and native bridge changes here. File API, sync and shared parser changes in [MailCraft++](https://github.com/monstercameron/mailcraft-plus-plus). Include a matching API test when a change touches both projects.

## Code map

| Location | Responsibility |
| --- | --- |
| [Compose and Android](src/main/kotlin/work/mailcraft/personal) | Screens, transitions, device keys, image consent and private notifications |
| [Relay.kt](src/main/kotlin/work/mailcraft/personal/Relay.kt) | Bounded HTTPS requests and reader sessions |
| [PageDecoder.kt](src/main/kotlin/work/mailcraft/personal/PageDecoder.kt) | Typed records at the JNI boundary |
| [Rust bridge](src/lib.rs) and [HTML rendering](src/display.rs) | Validate relay responses, parse MIME, extract codes and convert HTML to native text runs |
| [Native tests](tests), [Kotlin tests](src/test) and [emulator tests](src/androidTest) | Regression checks with synthetic messages |
| [Gradle build](build.gradle.kts) | Builds the correct ARM64 library and version asset for each variant |

## Before you open a pull request

1. Keep mail, personal hosts, local configuration and signing material out of commits. Generate screenshots from [GalleryTest](src/androidTest/kotlin/work/mailcraft/personal/GalleryTest.kt).
2. Add a regression test. Run the [local checks](docs/testing.md) and exercise changed screens in light and dark modes.
3. Format Kotlin with ktfmt 0.59 in Kotlin language style and Rust with rustfmt.
4. Review `git diff --cached`, run `git diff --cached --check`, and scan the staged tree for secrets. Ignore rules cannot protect already tracked files.

When updating the shared libraries, pin all three Cargo dependencies to one reviewed server revision and commit the regenerated lockfile. Keep the version in `VERSION`, `Cargo.toml` and `Cargo.lock` in sync. A release tag is `v` followed by the version. The CI build uses an example origin and holds no signing credentials.
