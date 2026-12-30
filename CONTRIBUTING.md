# Contributing to Android client

The [official icons and logos](ARTWORK.md) have their own terms. Keep this notice with copies of the artwork. Use a distinct name and artwork for an independent release or hosted service.

Start with the [local setup](README.md). Work from the current development revision and keep the change focused. For a fix, include a regression test that fails on the previous behavior. For a UI change, include a fictional example and check keyboard access and text scaling.

## Local checks

Use JDK 21, SDK 37 and the NDK listed in the setup guide. Use the checked-in Gradle wrapper. The self-hosted debug build uses its own package on a disposable device.

```sh
./gradlew :app:assembleCommunityDebug :app:assembleCommunityDebugAndroidTest :app:testCommunityDebugUnitTest testDebugUnitTest :build-logic:test
```

Check initial sign-in, cancel, retry and restoration after process death. Compare Today in both layouts, including an all-day task and a task across midnight. Exercise an account switch while a read is pending. Validate that a temporary access conflict may repeat the unanchored Today read once and that a denial never triggers a purchase or opens a workspace. Use simulated responses for payment tests.

## Contribution rights

Submit only material you can offer under the [MIT license](LICENSE.txt). It covers the project's original code, neutral icons and sample screenshots. Hosted branding and third-party assets have separate terms. For borrowed material, record the source, author, terms and modifications in the change, preserve notices and check that redistribution is permitted. Keep official store identities and signing materials out of independent releases.

The two Google sign-in buttons in `feature/auth/src/main/res/{drawable,drawable-night}/google_sign_in_button.png` match the light and dark PNGs in [Google's button archive](https://developers.google.com/static/identity/images/signin-assets.zip) byte for byte. Both come from Android + Web, PNG @4x, pill with text. Use these images only for Google sign-in and follow the [Google branding guidelines](https://developers.google.com/identity/branding-guidelines).

## Check packaged notices

Open **Settings → About → Licenses and notices** without network access. The project license, dependency list and third-party terms must all open. The account module packages these three files from the repository root into `assets/notices/` for every variant. Check those entries in the APK or `base/assets/notices/` in the release bundle after changing dependencies or packaging.

## Sending a change

Use a [community checkout](docs/setup.md#independent-checkout) when reviewing a fork or pull request. Gradle runs project code during sync. Open unfamiliar code with a clean Gradle user home and no publisher environment, profiles or signing credentials.

Review `git status --short --untracked-files=all` and `git diff --cached` locally. Stage only the intended files. Never force-add ignored settings, keystores, Firebase files, build outputs or IDE state. The project’s `gradle.properties` **is tracked**. A file named `managed.properties`, a renamed download or a copied credential may also be visible to Git. See [what to keep private](docs/setup.md#before-sharing-a-fork-or-pull-request).

Explain the behavior before and after the change and list which checks ran. Call out any required configuration, migration or rollback steps. Keep local settings, provider registrations, store files and real user data out of the diff. List the source and redistribution terms of new dependencies and assets. Use the [private process](SECURITY.md) for sensitive reports.
