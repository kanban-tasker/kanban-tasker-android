# Independent sign-in on Android

Choose one sign-in mode per installation. Neither mode depends on Billing. The API controls access, account linking, allowed users and plan enforcement.

* `oidc` is the default. The browser opens your server's OIDC flow, with one `boards-android` handler per device. This mode ignores direct-provider settings.
* `providers` uses your own Microsoft and Google registrations through the native SDKs and can use your API's Apple web flow. Configure the API with `Authentication:Mode=Providers`, the same provider registrations and the intended access policy. Configure only providers you have enabled on that API.

## Register the app

1. Set `BOARDS_API` and `BOARDS_WEB` to your HTTPS origins without paths, for example `https://api.example.org` and `https://boards.example.org`. Use shell variables or your own user-level Gradle properties. Keep `BOARDS_OFFICIAL` unset. Set `BOARDS_AUTH_MODE` only after step 2.
2. Run `./gradlew -q :app:printProviderPackage`. Register that exact package and the certificate that will sign the installed APK. The identifier is `org.example.boards.providers.h` followed by the first 24 lowercase hexadecimal characters of the SHA-256 digest of the API origin without the trailing slash. Use consistent spelling. Keep your signing identity for updates. Different servers and the two login modes cannot share sessions, queued writes or app data.
3. Set `BOARDS_AUTH_MODE=providers` and supply at least one of the registrations below. Use `./gradlew :app:assembleCommunityDebug` for debugging or `./gradlew :app:assembleCommunityRelease` for an unsigned release. Sign a release with your own Android signing tools. Changing the signing certificate requires updating the provider registrations.

All configuration below is public in the installed app. Keep private signing material, client secrets, service credentials and Apple keys on your server or in your private signing environment. Do not use someone else's Play, Firebase, or provider credentials.

### Microsoft

Use a public Android client registration and give it delegated access to your API. Set all four properties together.

| Setting | Value |
| --- | --- |
| `BOARDS_ENTRA_CLIENT_ID` | Your Android client application ID |
| `BOARDS_ENTRA_TENANT_ID` | The tenant GUID for a single-tenant registration, or explicitly `common` if both registrations allow that audience |
| `BOARDS_ENTRA_SCOPE` | The exposed API permission, such as `api://<API application GUID>/access_as_user` |
| `BOARDS_ENTRA_SIGNATURE_HASH` | The signing certificate's SHA-1 fingerprint encoded as standard Base64, including padding |

The build generates `msauth://<package>/<percent-encoded Base64 fingerprint>` for MSAL and verifies the decoded path and package in the merged manifest. Check these against the Android redirect shown for your registration. An incorrect certificate or an API configured for a different audience will prevent sign-in.

### Google

In the same Google project, register the Android package plus its signing certificate SHA-1 and create a web OAuth client. Set `BOARDS_GOOGLE_SERVER_CLIENT_ID` to the web client ID. Allow that same audience in the API. Credential Manager uses a one-time challenge from your API. No Firebase or Play setup is required for this flow.

### Verified mobile links for Microsoft To Do and Apple

Direct-provider builds with an HTTPS API and a lowercase HTTPS web domain without a port register `https://<your-web-host>/mobile/callback`. Native Microsoft and Google sign-in do not need this link.

Serve your package and installed certificate's SHA-256 fingerprint in `https://<your-web-host>/.well-known/assetlinks.json`. Follow the [Android App Links example in the web client](https://github.com/kanban-tasker/kanban-tasker-web-react/blob/main/examples/android-app-links/README.md). Do not log callback query strings or forward an unmatched callback to the SPA.

Install the app and check `adb shell pm get-app-links --user cur <package>` after [Android verifies the domain](https://developer.android.com/training/app-links/verify-applinks). Open the app again. These callbacks require Android 12 or later, OS verification and link handling enabled. A user-selected unverified domain is insufficient.

* Microsoft To Do uses a separate authorization flow. If the server offers this integration, add the exact return URL above to `MicrosoftTodo:OAuth:AllowedReturnUrls`. Apple sign-in can stay off. On builds without verified links, including OIDC builds, users can refresh their connection status and use existing connections. Starting a new connection is unavailable.
* Apple is opt-in. Register the API's Apple callback with your own Apple Services ID, allow the exact Android return URL above on the API and set `BOARDS_APPLE_ENABLED=true`. The API must preserve the login's one-time state. Keep server-side credentials off the phone. If the app process dies during login, start a fresh login. Offer Microsoft or Google as well when supporting older Android versions.

## Check the installation

Use only disposable accounts on your independent server. Check configured methods, the allowlist, cancellation, successful sign-in, account linking, sign-out and reopening. For Apple, check that an unmatched web callback is rejected without logging the query. With Billing disabled, confirm no subscription or billing contact is shown. With Billing enabled, verify your catalog and a denied over-limit operation. Play purchases, Firebase registration, official hosts and store listing actions stay separate in either mode.
