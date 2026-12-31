# Android configuration

Start with [one-time setup](setup.md) to choose a checkout, save server settings or prepare a private publishing environment.

## Server profiles and build variants

Choose a [profile on the API](https://github.com/kanban-tasker/kanban-tasker/blob/main/docs/installation-profiles.md). The Android variant selects the app identity, sign-in settings and server addresses. Switching Billing on the same independent server does not require a new APK.

| API profile | Android build | Expected behavior after sign-in |
| --- | --- | --- |
| `SelfHosted` | `communityDebug` or `communityRelease` | Users with workspace access can work without a subscription. Billing, upgrade and credit controls are hidden. The server can still enforce storage and file limits. |
| `SelfHostedWithBilling` | Same independent variants | Plan names, balances and limits come from your server. Your service handles purchases. |
| `Managed` | [Provisioned publisher variants](setup.md#private-publisher-checkout) | The publisher supplies the matching registrations, signing identities and distribution settings. |

Both independent profiles support [server sign-in or direct providers](independent-providers.md). For [operator-funded Kora](https://github.com/kanban-tasker/kanban-tasker/blob/main/docs/configuration.md#operator-funded-kora), configure the provider on the API. Never put the model API key in Gradle or the app.

### Testing a second installation

For an independent test server, use `communityDebug` with a different pair of `BOARDS_API` and `BOARDS_WEB` origins. The publisher's `staging` flavor has fixed service endpoints and callback rules. You do not need it for a private test environment. The [variant filter](../app/build.gradle.kts) excludes publisher flavors in an independent checkout. A baseline profile warning about a disabled publisher benchmark is expected there. Check the result of the requested app build and tests.

After a build, open the generated `BuildConfig.java` for the selected variant under `app/build/generated/source/buildConfig/`. Inspect `ENVIRONMENT`, `API_BASE_URL`, `WEB_BASE_URL`, `SERVER_OIDC` and `PLAY_BILLING_ENABLED` locally. The local demo uses `community`, loopback ports 51470 and 51472, server sign-in and no Play checkout. If these differ, check the input order below and rebuild before signing in. Never attach the generated file to a report.

## Which settings win

The [app build](../app/build.gradle.kts) selects one family of variants before reading provider settings. Sync Studio and rebuild the APK after an input changes.

| Selection, checked in order | Result |
| --- | --- |
| Process environment contains `BOARDS_OFFICIAL=true` exactly | Managed environment build. The local profile is ignored. |
| `BOARDS_OFFICIAL` has any other defined value, or `CI` or `GITHUB_ACTIONS` is nonblank | Independent build. A value such as `BOARDS_OFFICIAL=false` also suppresses the Studio pointer. |
| Otherwise, root `local.properties` contains `kanban.managedProfileDir` | Managed Studio build. The external file must exist and pass validation. |
| Otherwise | Independent `community` build. |

Setting `BOARDS_OFFICIAL` with `-P` or in `gradle.properties` has no effect. Only the root `local.properties` supplies the profile pointer. Putting `BOARDS_API` or `BOARDS_WEB` there has no effect.

| Input | Source in priority order |
| --- | --- |
| Independent server and provider settings | Gradle project property, then the process variable with the same name, then the defaults below. Managed builds ignore these settings. |
| Studio managed registrations | External `managed.properties` only. Old provider variables and project properties cannot replace the registered identities. |
| Studio Firebase Android client keys | Matching `KANBAN_FIREBASE_API_KEY_*` process variable, then the same key in the Gradle **user home** `gradle.properties`. An empty process value masks the saved value. |
| Version | Studio uses [release-versions.json](../release-versions.json). Independent and managed environment builds use `KANBAN_VERSION_CODE` and `KANBAN_VERSION_NAME` from the process environment or the defaults below. |
| Play Local API only | Gradle property `kanban.playLocalApiBaseUrl`, then `KANBAN_PLAY_LOCAL_API_BASE_URL`. Neither changes the standard Staging or Production endpoint. |

## Pick your inputs

The app reads these settings at **build time**. Keep client secrets, server keys and signing passwords out of the APK and the repository.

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

Managed CI builds use `BOARDS_OFFICIAL=true` and take provider registrations and upload signing settings from the process environment only. They reject Android signing and version overrides injected through Gradle. For local use see [Managed development in Android Studio](#managed-development-in-android-studio).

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

In environment-only builds, [AndroidBuildInputs](../build-logic/src/main/kotlin/AndroidBuildInputs.kt) rejects injected overrides for store type, file and password, key alias and password, v1 and v2 signing flags, version code and name. Studio accepts the signing wizard for a verified upload identity and rejects injected version changes.

## Development tools

- Set `JAVA_HOME` to JDK 21 and `ANDROID_HOME` to the SDK. Android Studio may provide `sdk.dir` through an ignored `local.properties` instead. Add platform tools to `PATH` for `adb`. Use `ANDROID_SERIAL` for an explicit disposable target.
- `GRADLE_USER_HOME` and `ANDROID_AVD_HOME` locate Gradle caches and emulator data. [Gradle defaults](../gradle.properties) set `org.gradle.jvmargs`, `org.gradle.configuration-cache` and `kotlin.code.style`. Prefer user-level adjustments to editing tracked settings for one machine.
- The [verification workflow](../.github/workflows/ci.yml) uses runner paths and writes tool setup to `GITHUB_ENV`. The [device checks](testing.md) show the GPU and instrumentation runner properties.

## Attachments

Independent builds send files through the upload session issued by your API. The server controls per-file size, account quotas and plan access. The client needs enough free storage to stage each file or prepare a copy for sharing. A picker batch is limited to 20 items. Upload sessions always include a numeric `maxFileSizeBytes`, even when your installation has no configured file limit.

Official builds retain the 150 MiB local upload and sharing limit. Azure block transfers must fit [Azure's block list](https://learn.microsoft.com/en-us/rest/api/storageservices/put-block-list). When storing very large files on Azure, choose a server block size that produces at most 50,000 blocks. Filesystem and S3-compatible uploads use a single request.

## Managed development in Android Studio

Follow [private publisher setup](setup.md#private-publisher-checkout) to point the trusted checkout at the external directory. [StudioProfile](../build-logic/src/main/kotlin/StudioProfile.kt) validates `managed.properties` as one literal `NAME=value` per line. Blank lines and comments beginning with `#` are allowed. Unknown, missing and duplicate fields fail validation.

| Required external profile fields | What belongs there |
| --- | --- |
| For each of `DEVELOPMENT`, `STAGING` and `PRODUCTION` | Use the [environment names](#official-build-inputs) for Microsoft client ID, callback URI and scopes, Google enabled flag and server client ID, Firebase project, application and sender IDs. All three Google flags must be `true`. The Firebase application ID must start with `1:<sender ID>:android:`. |
| Additional Microsoft fields | `KANBAN_ENTRA_TENANT_ID`, `KANBAN_ENTRA_REDIRECT_URI_STAGING_LOCAL` and `KANBAN_ENTRA_REDIRECT_URI_PRODUCTION_UPLOAD` |
| Upload certificates | `KANBAN_UPLOAD_SHA256_STAGING` and `KANBAN_UPLOAD_SHA256_PRODUCTION` as distinct SHA-256 fingerprints, each 64 lowercase hex digits without separators |
| Prior build numbers | `KANBAN_LAST_CODE_STAGING` and `KANBAN_LAST_CODE_PRODUCTION` as positive integers |

Keep Firebase Android client keys, keystores and credentials outside this file. Recover each client key from the matching Firebase Android registration, checking project, package, app ID and allowed signer. Supply it through the [Studio key sources](#which-settings-win). The key ships in the app and needs provider-side restrictions. A missing key disables Firebase initialization in debug and blocks Studio release packaging for Staging or Production.

Run the relevant checks from the trusted checkout after sync. The Development Firebase check requires its client key. The release checks below verify generated settings and merged manifests without signing or uploading.

```sh
./gradlew :app:verifyDevelopmentFirebaseEnvironment :app:verifyDevelopmentDebugMsalRedirectManifest
./gradlew :app:verifyStagingDebugMsalRedirectManifest
./gradlew :app:verifyStagingReleaseReleaseEnvironment :app:verifyStagingReleaseMsalRedirectManifest
./gradlew :app:verifyProductionReleaseReleaseEnvironment :app:verifyProductionReleaseMsalRedirectManifest
```

Before signing, compare both private counters with current uploads and reserved builds. Set the candidate in [release-versions.json](../release-versions.json) to `X.Y.Z+code` with a code above both counters and at most 2,100,000,000. Setting either counter to the proposed code before signing blocks the build. Use **Build → Generate Signed Bundle / APK → Android App Bundle** with the matching external upload keystore, alias and release variant. The certificate must match exactly one approved profile fingerprint. If it differs, check the keystore and alias before proceeding. Preserve the existing signing lineage.

### Microsoft callbacks by installation method

Microsoft’s Android redirect combines the application ID and the Base64 SHA-1 fingerprint of the **installed** signing certificate. The app passes the encoded URI to MSAL. The Android manifest matches the decoded path. Play checks the upload certificate on a bundle and signs the delivered APK with the Play app signing key.

| Studio variant and delivery | Microsoft registration |
| --- | --- |
| `developmentDebug` on a local device | Development package and the registered debug certificate |
| `stagingDebug` or `stagingPlayLocalDebug` on a local device | Staging package and the local debug callback |
| `stagingRelease` or `productionRelease` bundle delivered by Play | The corresponding Play package and app signing certificate |
| `productionRelease` APK assembled directly through the signing wizard | Production package and its separate upload certificate callback |
| `productionDebug` | No approved debug callback. Studio omits Microsoft sign-in and account linking for this variant. |

Use `apksigner verify --print-certs` on a test APK to identify the actual signer. If your debug certificate differs from the approved one, restore the original local identity or register the new debug certificate and update only the local callback. The Studio wizard rejects direct upload-signed Staging APKs. Keep debug, direct upload and Play installs on separate test devices or isolated emulators when they share a package ID and have different signers. Preserve existing app data.

If the browser returns after Android has killed the app, the original authorization request can be lost even with the correct callback. Start a fresh sign-in from the app. Check memory pressure and activity timing before changing a registration. Never share a callback URL containing a code or state.

[Register providers](independent-providers.md) · [Architecture](architecture.md) · [Overview](../README.md)
