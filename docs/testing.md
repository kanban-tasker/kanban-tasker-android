# Verify an Android change

Use the [tool versions and setup](../README.md) first. Run from the repository root.

```sh
./gradlew :app:assembleCommunityDebug :app:testCommunityDebugUnitTest testDebugUnitTest :build-logic:test
```

On Windows, replace `./gradlew` with `.\gradlew.bat` in PowerShell. This command covers local tests. Use the emulator checks below for device behavior.

For a focused sign-in and configuration check, run `./gradlew :build-logic:test :app:testCommunityDebugUnitTest :core:auth:testDebugUnitTest :feature:auth:testDebugUnitTest`. Check the XML files under each module's `build/test-results/` for the number of tests and skips. Run once with network access before trying `--offline`. A cached Gradle distribution alone does not include the Kotlin plugins or app dependencies.

## Verify the Kotlin build plugin

Run this after changing Kotlin, Gradle, the Android Gradle plugin or the included build. Use a clean checkout, an isolated Gradle home and a trusted dependency cache. Add `--offline` if you already have the artifacts.

```sh
./gradlew --no-configuration-cache --no-build-cache -Dkotlin.caching.enabled=false \
  -I gradle/verify-kotlin.init.gradle \
  :verifyKotlinBuildPlugin :build-logic:verifyKotlinBuildPlugin :app:verifyKotlinBuildPlugin
```

The [check](../gradle/verify-kotlin.init.gradle) inspects the loaded plugin in all three projects, the resolved build classpaths and the enabled release runtime graphs. It fails on incomplete resolution, an unexpected plugin version or a build plugin in the app. The Android Gradle plugin may request an older version transitively. Check the selected version before drawing conclusions from that request.

Keep the reviewed version in the check, [version catalog](../gradle/libs.versions.toml) and [build logic](../build-logic/build.gradle.kts) aligned. Gradle's bundled Kotlin DSL plugin previously selected a separate version affected by [GHSA-r937-wjx7-w2jp](https://github.com/advisories/GHSA-r937-wjx7-w2jp). The included build now uses the Kotlin JVM plugin and Gradle's implicit receiver annotation directly. Preserve strict checksum verification, review the new artifact bytes and retest Hilt code generation, the unit suite and an optimized release after upgrades.

## Reproduce the device checks

The [verification workflow](../.github/workflows/ci.yml) uses a disposable Pixel 6 with the API 33 AOSP ATD x86_64 image. Enable hardware virtualization. From a Bash shell run the unit build above, then use this Gradle managed device command to exercise the same six test classes as CI.

```sh
tests=ApplicationIdentityInstrumentedTest,BillingAccessPresentationInstrumentedTest,AccountExperienceInstrumentedTest,SignInScreenInstrumentedTest,IndependentAppleLoginInstrumentedTest,DeleteAccountScreenInstrumentedTest
package=com.johnsontech.kanbantasker
./gradlew :app:pixel6Api33CommunityDebugAndroidTest \
    -Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader_indirect \
    "-Pandroid.testInstrumentationRunnerArguments.class=$package.${tests//,/,$package.}"
```

With the API Compose sandbox, reverse 51470 through 51472. Local file attachments travel through the API. Port 51474 is specific to the optional Azurite setup. Use an emulator with a browser for interactive sign-in. The managed test device runs isolated UI fixtures. Use separate development credentials and a fresh self-hosted install when testing a different server.

## Local acceptance

Use the API's independent disposable installation, with one browser-enabled emulator and the [reverse ports from setup](../README.md#connect-to-a-local-installation). Select the intended emulator with `ANDROID_SERIAL` before running adb commands. Do not use a personal device. Wait for the API and the identity issuer to be ready.

1. Use the demo member account to sign in through the browser. Check for exactly one default workspace. Create a board and a task due today with an all-day date. Compare Today, Calendar and the editor after a cold launch.
2. With Billing off, inspect More and Account settings. Payment, upgrade and credit controls should be absent. Upload a small test document, reload and compare the download with the original. Android's background scheduler can queue transfers while the emulator has no validated network even if adb can reach the API.
3. With the API's optional Billing example enabled, refresh account access. Verify that Billing shows the configured plan and limits. Reach the workspace limit in the disposable account and check that further creation is denied without offering Play checkout.
4. Sign out, check that the prior workspace is no longer displayed, and retire the isolated emulator and disposable server data when finished.

## Check an upgrade

Use an isolated device with test data. Install the same package signed with the same key and a higher version code using `adb -s "$ANDROID_SERIAL" install -r -t path/to/update.apk`. Confirm the existing workspace, attachment, filters and pending edits survive. Changing the API origin or sign-in mode can change the package. That tests a fresh installation. A locally signed build cannot establish Play upgrade compatibility.

Run `WhatsNewInstrumentedTest` and `AccountExperienceInstrumentedTest` on both a fresh and an upgraded community installation. The first checks Android’s actual installation timestamps with a test preferences file. The second verifies that both GitHub links open the Android repository without requiring billing or configured support links. Add `-e captureReleaseScreens true` to the instrumentation command for optional screenshots with fictional data in the app’s external files directory under `release-screens`.

For a signed-in upgrade, confirm that Today shows the current release notes once after other announcements clear. Dismiss the sheet and reopen the app. The sheet should stay closed. **More → Account settings → About → What's new** remains available on fresh and upgraded installations.

[Configure the client](configuration.md) · [Architecture](architecture.md)
