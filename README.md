# Kanban Tasker for Android

Build the **Boards (Self-hosted)** Android client for your own Kanban API. The default app uses the server's browser sign-in. You can also [register Microsoft, Google or Apple](docs/independent-providers.md). The server decides whether Billing is in use. Independent builds have no Google Play checkout or Firebase push registration.

## Build locally

Use JDK 21, Android SDK 37, NDK 27.2.12479018 and the checked-in Gradle wrapper. The app runs on Android 8.0 (API 26) or newer. Use the default debug signing key. No Play publisher account is required.

```sh
./gradlew :app:assembleCommunityDebug
```

On Windows use `.\gradlew.bat :app:assembleCommunityDebug`. Find the APK in `app/build/outputs/apk/community/debug/`.

## Connect to a local installation

Start the local Compose example in the Kanban API repository. It exposes the API on port 51470, the demo identity provider on 51471 and the web client on 51472. Choose a clean browser-enabled emulator from `adb devices` and replace the example serial below. Run these commands in Bash from the project root.

    export ANDROID_SERIAL=emulator-5554
    adb -s "$ANDROID_SERIAL" reverse tcp:51470 tcp:51470
    adb -s "$ANDROID_SERIAL" reverse tcp:51471 tcp:51471
    adb -s "$ANDROID_SERIAL" reverse tcp:51472 tcp:51472
    adb -s "$ANDROID_SERIAL" install -t app/build/outputs/apk/community/debug/*.apk

Open **Boards (Self-hosted)** and choose **Continue with single sign-on**. The Gradle flavor is still named `community` so existing build commands and application IDs keep working. Install only one handler for the self-hosted login scheme per device.

## Connect to your own HTTPS server

```sh
./gradlew :app:assembleCommunityDebug -PBOARDS_API=https://api.example.org -PBOARDS_WEB=https://boards.example.org
```

Replace both origins before building. A different API or authentication mode can install as a separate app. For a release, set both HTTPS origins, run `:app:assembleCommunityRelease` and sign the unsigned APK with your own key. Keep that key for updates.

## Work on the app

- [Architecture and module map](docs/architecture.md) traces a task from the UI to the data and network layers.
- [Configuration reference](docs/configuration.md) covers Gradle properties, environment variables, sign-in, operator links and plan visibility.
- [Local tests and emulator acceptance](docs/testing.md) covers both server Billing modes and upgrade checks.

## Forks and branding

You can fork the repository, build locally and contribute without renaming anything. If you distribute your own app or offer a separate service, please use a distinct name and logo. You can say “based on Kanban Tasker” without presenting your version as official.

Use your own application ID, signing key, sign-in registrations, app links and store listing. Give users a support contact for your build.

The [MIT license](LICENSE.txt) covers the original code and neutral sample artwork. Keep the copyright and license notices. The official Kanban Tasker name and logo are separate from the sample artwork. This guidance does not add conditions to the MIT license.

## Project guides

[Compatibility and upgrades](COMPATIBILITY.md) · [Contributing](CONTRIBUTING.md) · [Getting help](SUPPORT.md) · [Private reporting](SECURITY.md) · [Changes](CHANGELOG.md)


[License](LICENSE.txt) · [Third-party notices](THIRD_PARTY_NOTICES.md)
