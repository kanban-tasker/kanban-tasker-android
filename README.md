# Kanban Tasker for Android

**Boards (Self-hosted)** is the Android client for your own Kanban Tasker server. You can build the app and run unit tests without a server or a Play account. To sign in, use the [local demo](#connect-to-a-local-installation) or [your own HTTPS server](#connect-to-your-own-https-server).

The default app opens the server's sign-in page in a browser. You can also [register Microsoft, Google or Apple](docs/independent-providers.md). The server decides whether Billing is in use. Independent builds omit Google Play checkout and Firebase push registration.

[One-time Android Studio setup](docs/setup.md) covers the default build, saving your own server settings, publishing an independent app and keeping private publisher settings out of a fork or pull request. Check [sign-in by profile](docs/setup.md#sign-in-by-profile) before registering a provider.

## Build locally

Use JDK 21 and install Android SDK Platform 37 (`platforms;android-37.0`) and NDK `27.2.12479018` in Android Studio's SDK Manager. For a terminal build, point `JAVA_HOME` at the JDK and `ANDROID_HOME` at the SDK. Run the included Gradle wrapper from the repository root.

```sh
./gradlew :app:assembleCommunityDebug
```

On Windows use `.\gradlew.bat :app:assembleCommunityDebug`. Find the debug-signed APK in `app/build/outputs/apk/community/debug/`. It runs on Android 8.0 (API 26) or newer.

Run `./gradlew :app:testCommunityDebugUnitTest` for a quick check without an emulator. See the [test guide](docs/testing.md) for the shared modules and device tests.

## Connect to a local installation

Follow **Container quick start** in the `kanban-tasker` repository on the same computer. Wait for `http://127.0.0.1:51470/health/ready` to return HTTP 200. The demo uses ports 51470 for the API, 51471 for sign-in and 51472 for the web app.

Choose a clean browser-enabled emulator from `adb devices` and replace the example serial below. Run these commands in Bash from the Android project root.

    export ANDROID_SERIAL=emulator-5554
    adb -s "$ANDROID_SERIAL" reverse tcp:51470 tcp:51470
    adb -s "$ANDROID_SERIAL" reverse tcp:51471 tcp:51471
    adb -s "$ANDROID_SERIAL" reverse tcp:51472 tcp:51472
    adb -s "$ANDROID_SERIAL" install -t app/build/outputs/apk/community/debug/*.apk

Open **Boards (Self-hosted)** and choose **Continue with single sign-on**. Use the demo account from the API setup guide. Save a task in Boards and check it in the web app using the same account and workspace.

If the emulator cannot reach the demo after reconnecting, check `adb -s "$ANDROID_SERIAL" reverse --list` and repeat the missing forwards. Keep the default `127.0.0.1` origins for this setup. Install only one handler for the self-hosted login scheme per device. The Gradle flavor name `community` preserves existing build commands and application IDs.

## Connect to your own HTTPS server

```sh
./gradlew :app:assembleCommunityDebug -PBOARDS_API=https://api.example.org -PBOARDS_WEB=https://boards.example.org
```

Replace both origins before building. A different API or authentication mode can install as a separate app. For a release, set both HTTPS origins, run `:app:assembleCommunityRelease` and sign the unsigned APK with your own key. Keep that key for updates.

## Work on the app

- [Architecture and module map](docs/architecture.md) traces a task from the UI to the data and network layers.
- [Private publisher setup](docs/setup.md#private-publisher-checkout) covers the optional managed variants for authorized maintainers.
- [Configuration reference](docs/configuration.md) covers Gradle properties, environment variables, sign-in, operator links and plan visibility.
- [Local tests and emulator acceptance](docs/testing.md) covers both server Billing modes and upgrade checks.

## Forks and branding

Local builds include the official Kanban Tasker icons. You can clone, fork, test and contribute with them in place. Before distributing your own app or offering your own service, choose a distinct name and replace the official artwork. The [artwork terms](ARTWORK.md) list the files to replace. You may describe your project as “based on Kanban Tasker.”

Use your own application ID, signing key, sign-in registrations, app links and store listing. Give users a support contact for your build.

The [MIT license](LICENSE.txt) covers original code and neutral sample artwork. Keep its copyright and license notices. The official icons and logos have separate terms.

## Project guides

[Compatibility and upgrades](COMPATIBILITY.md) · [Contributing](CONTRIBUTING.md) · [Getting help](SUPPORT.md) · [Private reporting](SECURITY.md) · [Changes](CHANGELOG.md)


[License](LICENSE.txt) · [Third-party notices](THIRD_PARTY_NOTICES.md)
