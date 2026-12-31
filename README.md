# Kanban Tasker for Android

**Boards (Self-hosted)** is the Android client for your own Kanban Tasker server. You can build the app and run unit tests without a server or a Play account. To sign in, use the [local demo](#connect-to-a-local-installation) or [your own HTTPS server](#connect-to-your-own-https-server).

<p>
  <img src="docs/images/android-checklist.png" alt="Alpine Journal on an Android tablet with inline checklists across three columns" width="68%">
  <img src="docs/images/android-phone-today.png" alt="Four tasks due today on an Android phone" width="27%">
</p>

[Prioritize work on Android (33 s, silent MP4)](docs/demos/android-priorities.mp4) · Finish the cover checklist, drag the card to Done and change another task’s priority. Filter Today to see high-priority tasks.

The examples use fictional data in dark mode. Both light and dark modes are supported. [Artwork terms](ARTWORK.md)

## Choose a starting point

| Goal | What you need |
| --- | --- |
| [Build and run tests](#build-locally) | The Android toolchain. A clean checkout selects `communityDebug` and needs no publisher settings. |
| [Try a board with a local API](#connect-to-a-local-installation) | The server demo, a browser-enabled emulator and three reverse port mappings. The default app opens the server's sign-in page. |
| [Use your own HTTPS server](#connect-to-your-own-https-server) | Your API and web origins. Choose server sign-in or [register Microsoft, Google or Apple](docs/independent-providers.md) directly. |
| [Set up Android Studio](docs/setup.md) | Save settings outside the checkout, select a variant and learn which files to keep out of pull requests. |

The [server profile](docs/configuration.md#server-profiles-and-build-variants) determines whether plans and quotas apply. Independent builds omit Google Play checkout and Firebase push registration.

## Build locally

Use JDK 21 and install Android SDK Platform 37 (`platforms;android-37.0`) and NDK `27.2.12479018` in Android Studio's SDK Manager. For a terminal build, point `JAVA_HOME` at the JDK and `ANDROID_HOME` at the SDK. Run the included Gradle wrapper from the repository root. Allow network access on the first build to download Gradle and resolve dependencies.

```sh
./gradlew :app:assembleCommunityDebug
```

On Windows use `.\gradlew.bat :app:assembleCommunityDebug`. Find the debug-signed APK in `app/build/outputs/apk/community/debug/`. It runs on Android 8.0 (API 26) or newer.

Run `./gradlew :app:testCommunityDebugUnitTest` for a quick check without an emulator. See the [test guide](docs/testing.md) for the shared modules and device tests.

## Connect to a local installation

Run the [API container quick start](https://github.com/kanban-tasker/kanban-tasker#container-quick-start) on the same computer. The demo uses ports 51470 for the API, 51471 for Keycloak and 51472 for the web app. Wait for [API readiness](http://127.0.0.1:51470/health/ready) to return HTTP 200.

Build `communityDebug` with the [default settings](docs/configuration.md#which-settings-win). Install **Android SDK Platform-Tools** in SDK Manager. If `adb version` fails, set `ANDROID_HOME` to your SDK directory and use the first command below to add `adb` to this terminal's path.

| Shell | Add Platform-Tools to the path | Select the emulator |
| --- | --- | --- |
| PowerShell | `$env:Path = "$env:ANDROID_HOME\platform-tools;$env:Path"` | `$ANDROID_SERIAL = "emulator-5554"` |
| Bash | `export PATH="$ANDROID_HOME/platform-tools:$PATH"` | `export ANDROID_SERIAL=emulator-5554` |

Start a clean browser-enabled emulator. Run `adb devices` and replace `emulator-5554` in the selection command with its serial. Open its browser once to complete any first-run screens.

Run these commands from the Android project root in either shell for a fresh installation. Keep `127.0.0.1` in the app and server settings. The reverse mappings let the app and browser reach the same origins as the host.

```sh
adb -s "$ANDROID_SERIAL" reverse --no-rebind tcp:51470 tcp:51470
adb -s "$ANDROID_SERIAL" reverse --no-rebind tcp:51471 tcp:51471
adb -s "$ANDROID_SERIAL" reverse --no-rebind tcp:51472 tcp:51472
adb -s "$ANDROID_SERIAL" install -t -R app/build/outputs/apk/community/debug/app-community-debug.apk
```

Open **Boards (Self-hosted)** and choose **Continue with single sign-on**. The local Keycloak page opens on `127.0.0.1:51471`. Sign in with a demo account from the API setup guide. When the browser returns to the app, confirm that **Today** opens.

1. Open **Boards**, select **Create board**, enter a name and select **Save**.
2. Open the new board and select **Task**. Enter a title. If the keyboard covers **Save task**, dismiss it before saving.
3. Reopen the app and check the task in **Boards**. Sign in to the [local web app](http://127.0.0.1:51472) with the same account and check the same workspace and board.

### Troubleshoot the local demo

- **A command reports an existing mapping or installation.** The commands protect existing mappings and apps. Check your selected emulator before proceeding. For an update, follow the [upgrade guide](COMPATIBILITY.md#test-an-in-place-upgrade).
- **The browser cannot reach sign-in.** Run `adb -s "$ANDROID_SERIAL" reverse --list`. Restore any missing mappings after reconnecting. Check the API and Keycloak containers on the host.
- **Sign-in opens the wrong app.** Keep one handler for `boards-android://auth/callback` per device. Different API origins give OIDC installations separate packages, but they register the same callback. Use separate emulators to test them.
- **The app reports an expired sign-in.** Start a new attempt from the app. The pending request lives in memory for up to ten minutes and disappears if Android ends the process. Keep callback URLs and generated demo credentials out of issues and logs.

## Connect to your own HTTPS server

```sh
./gradlew :app:assembleCommunityDebug -PBOARDS_API=https://api.example.org -PBOARDS_WEB=https://boards.example.org
```

Replace both origins before building. A different API or authentication mode can install as a separate app. For a release, set both HTTPS origins, run `:app:assembleCommunityRelease` and sign the unsigned APK with your own key. Keep that key for updates.

## Work on the app

- [Architecture and module map](docs/architecture.md) traces a task from the UI to the data and network layers.
- See [release versions](docs/releases.md) for repository tags and [version inputs](docs/configuration.md#which-settings-win) for the values packaged in your APK.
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
