# Contributing to Android client

Start with the [local setup](README.md). Work from the current development revision and keep the change focused. For a fix, include a regression test that fails on the previous behavior. For a UI change, include a fictional example and check keyboard access and text scaling.

## Local checks

Use JDK 21, SDK 37 and the NDK listed in the setup guide. Use the checked-in Gradle wrapper. The self-hosted debug build uses its own package on a disposable device.

```sh
./gradlew :app:assembleCommunityDebug :app:assembleCommunityDebugAndroidTest :app:testCommunityDebugUnitTest testDebugUnitTest :build-logic:test
```

Check initial sign-in, cancel, retry and restoration after process death. Compare Today in both layouts, including an all-day task and a task across midnight. Exercise an account switch while a read is pending. Validate that a temporary access conflict may repeat the unanchored Today read once and that a denial never triggers a purchase or opens a workspace. Use simulated responses for payment tests.

## Sending a change

Explain the behavior before and after the change and list which checks ran. Call out any required configuration, migration or rollback steps. Keep local settings, provider registrations, store files and real user data out of the diff. List the source and redistribution terms of new dependencies and assets. Use the [private process](SECURITY.md) for sensitive reports.
