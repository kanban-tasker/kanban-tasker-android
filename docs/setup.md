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

### Connect an external configuration repository once

Keep the Android source and the private configuration repository in separate directories. The names here are examples. Self-hosted builds can skip this step.

```text
projects/
  android-client/
    settings.gradle.kts
    local.properties
  publisher-config/
    android/
      managed.properties
```

1. Clone your organization’s private configuration repository beside a **trusted** Android checkout. Check out the reviewed revision containing the [registration fields](configuration.md#managed-development-in-android-studio). Use a dedicated Gradle user home for publisher builds. Keep Firebase client keys and signing material outside both repositories.
2. Keep the existing `sdk.dir` in the Android root `local.properties`. Add one pointer to the **directory** containing `managed.properties`. Use an absolute path outside the app checkout and forward slashes on Windows.

   ```properties
   kanban.managedProfileDir=C:/projects/publisher-config/android
   ```

3. Leave `BOARDS_OFFICIAL`, `CI` and `GITHUB_ACTIONS` unset locally. Supply the [matching Firebase client keys](configuration.md#managed-development-in-android-studio) in the dedicated Gradle user home or process environment. Restart Studio after changing its process environment, sync and select the intended variant.
4. Start with `developmentDebug` for the local API or `stagingDebug` for hosted testing. Confirm the installed signer matches the registered callback. Use [the release checks](configuration.md#managed-development-in-android-studio) before signing. A successful build does not upload an app or prove a provider accepted a login.

Studio and the wrapper read the same pointer. To pick up a reviewed registration change, update the private checkout, sync and rebuild. The app build reads the file locally and never fetches the configuration repository. If the path moves, change the pointer. A missing file stops the managed build.

To switch back, remove only the pointer, clear any publisher environment variables and sync again. Keep a dedicated credential-free checkout for reviews.

## Sign-in by profile

The table describes what each build can use. An enabled button still requires a matching API configuration, provider registration and permitted account. Verify the **installed** signer's certificate for Microsoft and Google. Test an Apple browser return on a device that can open the app’s callback.

| Profile | Microsoft | Google | Apple |
| --- | --- | --- | --- |
| `community`, default `oidc` | Server sign-in page | Server sign-in page | Server sign-in page |
| `community`, `providers` | Optional Android client, delegated scope and signer hash | Optional Android registration and web client audience | Optional API web flow with verified HTTPS links on Android 12 or later |
| `developmentDebug` | Development registration and debug callback | Development web client and debug signer | Local API browser flow with the Development return scheme |
| `stagingDebug` | Staging tenant and local debug callback | Staging web client and authorized debug signer | Staging HTTPS return link must open the installed app |
| `stagingPlayLocalDebug` | Uses the Staging tenant and scope. A Development-only audience will reject the token. | Intended local purchase test path. Allow the Staging web client and local Android client on the test API. | No Staging HTTPS return filter in this variant. Use `stagingDebug` for Apple testing. |
| `productionDebug` | Hidden in the Studio profile because no debug callback is registered | Requires separate authorization for this signer | Requires the Production HTTPS return link to open this build |
| `stagingRelease`, `productionRelease` via Play | Each environment’s Play callback | Matching web client and Play app signing certificate | Matching hosted return link and domain association |

- For independent OIDC, the server chooses the available providers. Native provider settings are ignored. For direct sign-in, [configure at least one provider](independent-providers.md) on the client and API.
- For Development, forward device loopback ports 5002 and 5173 to the local API and web server as needed. Play Local requires a [separate public HTTPS API origin](configuration.md#which-settings-win).
- Production debug targets live services. Use Staging for account tests. Keep debug and Play installs with the same package on separate devices. See [callback and signer selection](configuration.md#microsoft-callbacks-by-installation-method) for direct APK and bundle differences.

## Before sharing a fork or pull request

Keep private profiles, registration files, callback values, API keys, signing material, credentials and local machine paths out of commits and attachments. Keep generated `BuildConfig` files, Gradle caches, build archives and diagnostic logs private too. They can contain client configuration. Use placeholders in examples. Never pass signing passwords or private keys on the command line.

Check the ignore rules from the repository root. These commands do not require creating any of the named files.

```sh
git check-ignore -v -- local.properties app/google-services.json upload.jks app/build/generated/BuildConfig.java
git status --short --untracked-files=all
git diff --cached
```

The first command should show an ignore rule for each path. Ignore rules do not protect tracked files, renamed copies or forced additions. The app does not use `.env` or arbitrary `*.local` files as settings sources. See [configuration precedence](configuration.md#which-settings-win) if the wrong variants appear.
