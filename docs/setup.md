# One-time Android Studio setup

Use the **independent checkout** for local development, self-hosting, contributions and your own published fork. The [private publisher checkout](#private-publisher-checkout) is for maintainers of the existing managed application identities.

## Independent checkout

1. Install [the required JDK, Android SDK and NDK](../README.md#build-locally). Open the repository root containing `settings.gradle.kts`. Select JDK 21 for Gradle and use the included wrapper.
2. Leave `BOARDS_OFFICIAL` unset in the process environment. Android Studio can keep its SDK path in the ignored root `local.properties`. Omit `kanban.managedProfileDir` from that file.
3. Sync and select `communityDebug` for **app** in **Build Variants**. Run on a disposable browser-enabled emulator. The app builds without a backend. For sign-in, [connect the local demo](../README.md#connect-to-a-local-installation) or configure your own server below.

For a terminal check, run from the repository root. In PowerShell use `.\gradlew.bat` in place of `./gradlew`.

```sh
./gradlew :app:assembleCommunityDebug :app:testCommunityDebugUnitTest
```

### Remember your server

For the local demo, keep the defaults. To use another server regularly, put your own **public** settings in `GRADLE_USER_HOME/gradle.properties` outside Git. The default location is `~/.gradle/gradle.properties` or `%USERPROFILE%\.gradle\gradle.properties` on Windows. Choose the same Gradle user home in Studio and your terminal. The settings apply to every build using that home.

```properties
BOARDS_API=https://api.example.org
BOARDS_WEB=https://boards.example.org
BOARDS_AUTH_MODE=oidc
```

Replace the two example origins. To use native providers, [register your package and certificate](independent-providers.md) before switching to `providers`. Sync, rebuild and install after changing settings. A different API origin or sign-in mode creates a separate package with its own data.

For a single build, pass the public settings as `-PBOARDS_API=…` and `-PBOARDS_WEB=…`. A Gradle property wins over the corresponding environment variable. Remove stale entries from the selected Gradle user home to restore environment variables or defaults.

### Publish an independent app

Use HTTPS for both origins to enable `communityRelease`. Keep your own name, [artwork](../ARTWORK.md), application identity, provider registrations and external signing key. Follow the [independent release and upgrade procedure](../COMPATIBILITY.md#sign-a-self-hosted-release) to set an increasing version code, sign the unsigned APK and test an update. Independent builds use the server’s Billing configuration and omit Play checkout and Firebase push registration.

## Private publisher checkout

1. Use a separate, trusted checkout and a dedicated Gradle user home. Obtain the approved external registration directory, restricted Android Firebase client keys and any required signing access through your organization’s private process. The public repository cannot recover those values.
2. Keep the existing `sdk.dir` in the root `local.properties`. Add one pointer to the directory containing `managed.properties`, using an absolute path **outside** the checkout. Use forward slashes on Windows.

   ```properties
   kanban.managedProfileDir=C:/private/android-profile
   ```

3. Leave `BOARDS_OFFICIAL`, `CI` and `GITHUB_ACTIONS` unset locally. Supply the [matching Firebase client keys](configuration.md#managed-development-in-android-studio) outside the checkout. Restart Studio after changing its process environment, sync and select the intended variant.
4. Start with `developmentDebug` for the local API or `stagingDebug` for hosted testing. Confirm the installed signer matches the registered callback. Use [the release checks](configuration.md#managed-development-in-android-studio) before signing. A successful build does not upload an app or prove a provider accepted a login.

| Variant | What to check |
| --- | --- |
| `developmentDebug` | Forward device loopback ports 5002 and 5173 to the local API and web server when needed. These ports differ from the independent demo. |
| `stagingDebug` | Use the approved debug certificate on a separate test device. A Play installation has a different signer. |
| `stagingPlayLocalDebug` | Supply a separate public HTTPS API origin. The app keeps Staging registrations. For Google, check the server audience and the Android client authorized for the debug signer. Microsoft also requires an API that accepts its Staging scope. |
| `productionDebug` | This variant targets Production. Studio hides Microsoft sign-in because the debug signer has no registered Production callback. Use Staging for sign-in tests. |
| `stagingRelease`, `productionRelease` | Check the approved version and upload certificate. Verify the installed Play certificate separately. |

To switch back, remove only the pointer, clear any publisher environment variables and sync again. Keep a dedicated credential-free checkout for reviews.

## Before sharing a fork or pull request

Keep private profiles, registration files, callback values, API keys, signing material, credentials and local machine paths out of commits and attachments. Keep generated `BuildConfig` files, Gradle caches, build archives and diagnostic logs private too. They can contain client configuration. Use placeholders in examples. Never pass signing passwords or private keys on the command line.

Check the ignore rules from the repository root. These commands do not require creating any of the named files.

```sh
git check-ignore -v -- local.properties app/google-services.json upload.jks app/build/generated/BuildConfig.java
git status --short --untracked-files=all
git diff --cached
```

The first command should show an ignore rule for each path. Ignore rules do not protect tracked files, renamed copies or forced additions. The app does not use `.env` or arbitrary `*.local` files as settings sources. See [configuration precedence](configuration.md#which-settings-win) if the wrong variants appear.
