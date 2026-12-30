# Android configuration

## Pick your inputs

The app reads these settings at **build time**. Rebuild and install the new APK after a change. For self-hosted `BOARDS_*` settings, `-P` or your user-level Gradle properties take precedence over environment variables. `BOARDS_OFFICIAL` is an exception. Leave it unset. Keep client secrets, server keys and signing passwords out of the APK and the repository.

| Input | Default | When to change it |
| --- | --- | --- |
| `BOARDS_API` | `http://127.0.0.1:51470` | API origin. The package identity depends on this value. |
| `BOARDS_WEB` | `http://127.0.0.1:51472` | Web origin. Apple requires a lowercase HTTPS domain without a port and an HTTPS API. |
| `BOARDS_AUTH_MODE` | `oidc` | Browser sign-in via the server. Choose `providers` with one or more configured registrations for direct sign-in. |
| `BOARDS_ENTRA_CLIENT_ID`, `BOARDS_ENTRA_TENANT_ID` | Empty | Microsoft Android application GUID and tenant GUID or `common`. Supply all four Microsoft settings together. |
| `BOARDS_ENTRA_SCOPE`, `BOARDS_ENTRA_SIGNATURE_HASH` | Empty | Delegated API scope and standard Base64 SHA-1 fingerprint of the installed signing certificate. |
| `BOARDS_GOOGLE_SERVER_CLIENT_ID` | Empty | Google's web client ID for the API audience. Register the package and certificate separately. |
| `BOARDS_APPLE_ENABLED` | `false` | Set to `true` for your server's Apple web flow. Register the matching callback first. |
| `BOARDS_SUPPORT_URL`, `BOARDS_PRIVACY_URL` | Empty | Optional public HTTPS pages in Account settings. Empty hides the respective link. |
| `KANBAN_VERSION_CODE`, `KANBAN_VERSION_NAME` | `1`, `1.0.3-local` | Process environment for independent and managed CI builds. A local managed profile reads `release-versions.json` instead. Increase the integer code for an update and set its display version. The independent flavor appends `-community` to the version name. |

## Use another server

Set `BOARDS_API` and `BOARDS_WEB` at build time. Gradle project properties take precedence over environment variables. Keep local values outside the repository. For a hosted installation use your own HTTPS origins, without a path, credentials, query string or fragment. The managed service domains are reserved. Only `127.0.0.1` accepts HTTP for debugging. The `communityRelease` variant appears only when **both** origins use HTTPS.

    ./gradlew :app:assembleCommunityDebug \
        -PBOARDS_API=https://api.example.org -PBOARDS_WEB=https://boards.example.org

Changing the API origin or switching from server sign-in to direct providers creates a separate app. See [upgrades and data continuity](../COMPATIBILITY.md) before changing these settings.

Optional public `BOARDS_SUPPORT_URL` and `BOARDS_PRIVACY_URL` values enable your own links under Account settings. Supply absolute HTTPS URLs on your own host, without credentials, query strings or fragments. If these settings are absent, their links are omitted. These values are visible in the app. Do not use credentials in any URL.

The app shares SDK libraries with the managed build. Its independent manifests remove the Play Billing and push registration permissions and the Firebase startup provider. This build does not register for Firebase or prompt for push permission. The reminder preference is account-wide and still applies to other devices. With a connected Billing service, review the current plan, limits and balances in the app. Contact your operator for subscription changes. The independent build has no Google Play checkout.

### Independent server plans

The app reads your own plan names, prices, billing intervals and limits from the authenticated Billing overview. You do not need to bundle plan codes or store product identifiers. The displayed usage and current limits come from the account's effective entitlements, which may differ from a newly published catalog. One-time products and credit refills stay out of the comparison.

To verify a custom catalog, sign into a disposable account. Open **More → Billing** and compare the current plan, other server plans and effective limits with the overview. Try a monthly and a yearly plan with different names and limits. Check that there is no purchase or restore action. Use the operator's own billing process to change the test account's plan and refresh the app to check the new limits. With Billing off these controls stay hidden.

The API authorizes every session. Verify that a server with Billing disabled shows neither Billing under More nor a billing contact in account settings. On a connected server verify the plan and quota and a denied create. Check session restoration, logout and account changes. Independent builds keep Play purchases and Firebase registration disabled.

The default `BOARDS_AUTH_MODE=oidc` uses your server's OIDC login. You can instead choose [direct provider registrations](independent-providers.md) for Microsoft, Google or Apple. This works with either Billing mode. Each API origin gets its own direct-provider package, separate from the OIDC and Play apps.

## Official build inputs

Leave the `BOARDS_OFFICIAL` environment variable unset for both self-hosted sign-in modes. Only an exact value of `true` in the process environment selects managed variants. Setting it in `gradle.properties` or with `-P` has no effect. The two editions build separately.

Managed CI builds take provider registrations and upload signing settings from the process environment only. For local use see [Managed development in Android Studio](#managed-development-in-android-studio). They ignore self-hosted settings and reject Android signing and version overrides injected through Gradle. The separate Play Local debug endpoint applies only to that test variant. Staging and Production retain their bundled service addresses and Play Billing settings. Publishing and store authority remain outside this checkout.

The following environment names document the contract used by the [app build](../app/build.gradle.kts). Self-hosted installations leave these empty. The variants use separate registrations. Do not put any private signing material in a developer override.

For Android developers, `DEVELOPMENT`, `STAGING` and `PRODUCTION` are separate suffixes for the same kind of setting. An official release must use the matching provider registration and certificate for that variant. Missing managed provider values start as empty strings and still have to satisfy the variant checks.

| Purpose | Environment names |
| --- | --- |
| Microsoft directory | `KANBAN_ENTRA_TENANT_ID` for Staging and Play Local. Development and Production use an empty tenant setting. |
| Extra local callback | `KANBAN_ENTRA_REDIRECT_URI_STAGING_LOCAL`, falling back to the Staging redirect when blank. |
| Upload signing, private | `KANBAN_ANDROID_KEYSTORE_PATH`, `KANBAN_ANDROID_KEYSTORE_PASSWORD`, `KANBAN_ANDROID_KEY_ALIAS`, `KANBAN_ANDROID_KEY_PASSWORD` |
| Play Local debugging | `KANBAN_PLAY_LOCAL_API_BASE_URL`, overridden by the Gradle property `kanban.playLocalApiBaseUrl`. Defaults to empty. The Play Local check requires a separate public HTTPS origin. |
| Microsoft client ID | `KANBAN_ENTRA_CLIENT_ID_DEVELOPMENT`, `KANBAN_ENTRA_CLIENT_ID_STAGING`, `KANBAN_ENTRA_CLIENT_ID_PRODUCTION` |
| Microsoft callback URI | `KANBAN_ENTRA_REDIRECT_URI_DEVELOPMENT`, `KANBAN_ENTRA_REDIRECT_URI_STAGING`, `KANBAN_ENTRA_REDIRECT_URI_PRODUCTION` |
| Microsoft delegated scopes | `KANBAN_ENTRA_SCOPES_DEVELOPMENT`, `KANBAN_ENTRA_SCOPES_STAGING`, `KANBAN_ENTRA_SCOPES_PRODUCTION` |
| Google sign-in enabled | `KANBAN_GOOGLE_SIGN_IN_ENABLED_DEVELOPMENT` and `KANBAN_GOOGLE_SIGN_IN_ENABLED_STAGING` default to `true`. Play Local uses the Staging flag. `KANBAN_GOOGLE_SIGN_IN_ENABLED_PRODUCTION` defaults to `false`. |
| Google server client ID | `KANBAN_GOOGLE_SERVER_CLIENT_ID_DEVELOPMENT`, `KANBAN_GOOGLE_SERVER_CLIENT_ID_STAGING`, `KANBAN_GOOGLE_SERVER_CLIENT_ID_PRODUCTION` |
| Firebase API key | `KANBAN_FIREBASE_API_KEY_DEVELOPMENT`, `KANBAN_FIREBASE_API_KEY_STAGING`, `KANBAN_FIREBASE_API_KEY_PRODUCTION` |
| Firebase project ID | `KANBAN_FIREBASE_PROJECT_ID_DEVELOPMENT`, `KANBAN_FIREBASE_PROJECT_ID_STAGING`, `KANBAN_FIREBASE_PROJECT_ID_PRODUCTION` |
| Firebase application ID | `KANBAN_FIREBASE_APPLICATION_ID_DEVELOPMENT`, `KANBAN_FIREBASE_APPLICATION_ID_STAGING`, `KANBAN_FIREBASE_APPLICATION_ID_PRODUCTION` |
| Firebase sender ID | `KANBAN_FIREBASE_SENDER_ID_DEVELOPMENT`, `KANBAN_FIREBASE_SENDER_ID_STAGING`, `KANBAN_FIREBASE_SENDER_ID_PRODUCTION` |

Official credentials come from a private runner. Injected `android.injected.signing.*` and `android.injected.version.*` overrides are rejected for the keys listed in [AndroidBuildInputs](../build-logic/src/main/kotlin/AndroidBuildInputs.kt). These include store type, file and password, key alias and password, v1 and v2 signing flags, version code and name. The public build can be signed independently with your own key.

## Development tools

- Set `JAVA_HOME` to JDK 21 and `ANDROID_HOME` to the SDK. Android Studio may provide `sdk.dir` through an ignored `local.properties` instead. Add platform tools to `PATH` for `adb`. Use `ANDROID_SERIAL` for an explicit disposable target.
- `GRADLE_USER_HOME` and `ANDROID_AVD_HOME` locate Gradle caches and emulator data. [Gradle defaults](../gradle.properties) set `org.gradle.jvmargs`, `org.gradle.configuration-cache` and `kotlin.code.style`. Prefer user-level adjustments to editing tracked settings for one machine.
- The [verification workflow](../.github/workflows/ci.yml) uses runner paths and writes tool setup to `GITHUB_ENV`. The [device checks](testing.md) show the GPU and instrumentation runner properties.

## Attachments

Independent builds send files through the upload session issued by your API. The server controls per-file size, account quotas and plan access. The client needs enough free storage to stage each file or prepare a copy for sharing. A picker batch is limited to 20 items. Upload sessions always include a numeric `maxFileSizeBytes`, even when your installation has no configured file limit.

Official builds retain the 150 MiB local upload and sharing limit. Azure block transfers must fit [Azure's block list](https://learn.microsoft.com/en-us/rest/api/storageservices/put-block-list). When storing very large files on Azure, choose a server block size that produces at most 50,000 blocks. Filesystem and S3-compatible uploads use a single request.

[Register providers](independent-providers.md) · [Architecture](architecture.md) · [Overview](../README.md)

### Managed development in Android Studio

The default checkout is self-hosted. Official maintainers can opt in on **one trusted checkout** by adding a line to the ignored `local.properties` beside `settings.gradle.kts`. Preserve Android Studio’s existing `sdk.dir` entry.

```properties
kanban.managedProfileDir=C:/private/android-profile
```

Use an absolute path outside this checkout. The external directory must contain the approved `managed.properties`. Do not copy it into the project, place the pointer in shared Gradle properties or commit machine-specific paths. Use forward slashes on Windows. Sync the project after adding, removing or changing the pointer. Remove it and sync again to restore the independent variants. A missing or malformed profile stops the build.

- The profile supplies public registration metadata for Development, Staging and Production. It contains no signing key, password, OAuth client secret or Firebase client key. [StudioProfile](../build-logic/src/main/kotlin/StudioProfile.kt) defines the accepted fields. The registered release callbacks match the certificates installed by Play. A local Staging debug install uses its separately registered debug callback.
- For this local workflow only, provide each restricted Android Firebase client key through its `KANBAN_FIREBASE_API_KEY_*` environment variable or the corresponding entry in your **Gradle user home** `gradle.properties`. The environment wins. Never provide it through `-P` or a project file. Credentials and server permissions still belong outside the client. A missing client key disables Firebase initialization in debug and blocks release packaging for that environment.
- Studio reads the Android display version and integer code from [release-versions.json](../release-versions.json). Choose a code above the latest known uploads and reserved counters for both packages. Keep the private profile’s two counters current. Setting either one to the proposed code before signing will block the build. A signing attempt checks the chosen keystore’s public certificate against the matching upload identity. Use the existing external keystore and alias in **Build → Generate Signed Bundle / APK**. Select **Android App Bundle** and the matching release variant for Play. Never distribute a locally signed upload APK as a Play-signed update.
- The local path does not enable a hosted deployment or an upload. Explicit `BOARDS_OFFICIAL=true` keeps the environment-only build path and rejects Studio signing and version overrides. CI never activates a local profile. Independent distributions continue using their own package IDs, origins and signing keys as explained in [Compatibility](../COMPATIBILITY.md).

#### Microsoft callbacks by installation method

Microsoft’s Android redirect combines the application ID and the Base64 SHA-1 fingerprint of the **installed** signing certificate. The app passes the encoded URI to MSAL. The Android manifest matches the decoded path. Play checks the upload certificate on a bundle and signs the delivered APK with the Play app signing key.

| Studio variant and delivery | Microsoft registration |
| --- | --- |
| `developmentDebug` on a local device | Development package and the registered debug certificate |
| `stagingDebug` or `stagingPlayLocalDebug` on a local device | Staging package and the local debug callback |
| `stagingRelease` or `productionRelease` bundle delivered by Play | The corresponding Play package and app signing certificate |
| `productionRelease` APK assembled directly through the signing wizard | Production package and its separate upload certificate callback |
| `productionDebug` | No approved debug callback. Studio omits Microsoft sign-in and account linking for this variant. |

Use `apksigner verify --print-certs` on a test APK to identify the actual signer. If your debug certificate differs from the approved one, restore the original local identity or register the new debug certificate and update only the local callback. The Studio wizard rejects direct upload-signed Staging APKs. Keep debug, direct upload and Play installs on separate test devices or isolated emulators when they share a package ID and have different signers. Preserve existing app data.
