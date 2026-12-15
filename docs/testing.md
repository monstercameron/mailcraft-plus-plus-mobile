# Test with fictional mail

The [build prerequisites](../README.md#build-the-app) are enough for the local checks. On Windows use `.\gradlew.bat`.

```sh
cargo fmt --all --check
cargo clippy --locked --all-targets -- -D warnings
cargo test --locked
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

Debug builds have a separate app ID and use only `https://localhost:18443`. Without the test server you can build the app and run the HTML and gallery instrumentation. Tests that require the fixture are skipped.

## Exercise sign-in and the inbox

Use a dedicated **ARM64 emulator** running Android 13 or later. The suite resets test preferences, interacts with the clipboard and changes the emulator's appearance. Install Go as specified by [the relay module](https://github.com/monstercameron/mailcraft-plus-plus/blob/v0.18.0/relay/go.mod). Start both terminals in the mobile project root.

**Terminal one** starts a local HTTPS server with sample mail, a temporary encrypted database and a public test certificate. The private key stays in memory. Reuse the corresponding server checkout if you have one.

```sh
git clone --depth 1 --branch v0.18.0 https://github.com/monstercameron/mailcraft-plus-plus.git ../mailcraft-plus-plus
export MAILCRAFT_READER_QA="$PWD/src/debug/res/raw"
cd ../mailcraft-plus-plus/relay
go test -timeout 65m -count=1 -v -run '^TestReaderEmulator$' .
```

In PowerShell, replace the export with `$env:MAILCRAFT_READER_QA = Join-Path $PWD "src/debug/res/raw"`.

**Terminal two** starts after the server prints `Synthetic reader ready`. Set `ANDROID_SERIAL` to the test emulator. Build after the certificate is created so the debug app trusts that specific test server.

```sh
adb reverse tcp:18443 tcp:18443
./gradlew assembleDebug assembleDebugAndroidTest
adb install -r build/outputs/apk/debug/PersonalReader-debug.apk
adb install -r build/outputs/apk/androidTest/debug/PersonalReader-debug-androidTest.apk
adb shell am instrument -w work.mailcraft.personal.qa.test/androidx.test.runner.AndroidJUnitRunner
adb reverse --remove tcp:18443
```

Delete the generated `src/debug/res/raw/reader_test_ca.pem` to stop the fixture. Rebuild the debug APK after each certificate change. Enrolled biometric testing requires an explicitly configured device and is skipped by default.

Only the debug variant can load this certificate. Release builds use the system trust store and require an explicit relay origin.
