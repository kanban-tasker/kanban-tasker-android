# Android compatibility and upgrades

## Evaluation target

Use JDK 21, SDK 37 and the NDK listed in the setup guide. Use the checked-in Gradle wrapper. The self-hosted debug build uses its own package on a disposable device.

Test against the API and client revisions selected for the same installation. Record the revision of each component and the migration state before an upgrade. Test new versions first with a disposable copy of the installation. This candidate has no long-term support schedule.

## What preserves the installed app

The package ID depends on the exact API origin after stripping trailing slashes and on the authentication mode. The default loopback OIDC package is `org.example.boards.community`. Other origins use a suffix derived from the API address. Direct-provider builds use a separate `org.example.boards.providers` prefix. Changing provider selection within that mode does not create another package.

Use the same API address, mode, signing certificate and provider registrations for an update. Keep the signing key private and backed up. A disposable debug key is unsuitable for ongoing distribution. A different package starts with separate storage. It cannot import another app’s session, unfinished uploads or pending writes. Never reuse an existing API address for a different server with unrelated accounts.

## Sign a self-hosted release

Use your own HTTPS origins and a private signing key outside the checkout. The Community release task produces an unsigned APK. For example, with Android SDK Build Tools on your path and your own keystore path in `BOARDS_KEYSTORE`, run these commands in Bash. Choose a higher version code for each update.

    KANBAN_VERSION_CODE=101 KANBAN_VERSION_NAME=1.0.1 ./gradlew :app:assembleCommunityRelease \
        -PBOARDS_API=https://api.example.org -PBOARDS_WEB=https://boards.example.org
    apksigner sign --ks "$BOARDS_KEYSTORE" --out "$HOME/boards-release.apk" \
        app/build/outputs/apk/community/release/*unsigned*.apk
    apksigner verify --verbose --print-certs "$HOME/boards-release.apk"

Enter the password at the signing prompt. Check the package, version and signing certificate before distributing an update. A signed release cannot replace a debug install signed by a different key. For a test upgrade between two releases signed by the same key use `adb -s "$ANDROID_SERIAL" install -r "$HOME/boards-release.apk"` on your disposable emulator.

## Test an in-place upgrade

1. [Select a disposable emulator](README.md#connect-to-a-local-installation) and use a test server. Install the previous APK, sign in, edit a task and upload a small file. Confirm both reach the server. Keep a tested backup of the database and attachment storage.
2. Build the new APK with the same settings and a higher integer `KANBAN_VERSION_CODE` in the build environment. Confirm its package and signing certificate match the old APK.
3. Run `adb -s "$ANDROID_SERIAL" install -r -t app/build/outputs/apk/community/debug/app-community-debug.apk` for that debug installation. If Android refuses the update, check the certificate, package and version. Do not uninstall or clear storage to force it.
4. Reopen the app, check the signed-in account and workspace, then verify the edited task and open the file. Interrupt a test upload, restore connectivity and verify the file reaches only the intended workspace.

Keep the prior client in server acceptance tests. For recovery, first test a forward build of the last known good client against a copy of the upgraded installation. Verify local storage and API compatibility before distributing it with a higher version code. Reinstalling an older APK does not restore local data or reverse a server migration.

## Regression checks

Check initial sign-in, cancel, retry and restoration after process death. Compare Today in both layouts, including an all-day task and a task across midnight. Exercise an account switch while a read is pending. Validate that a temporary access conflict may repeat the unanchored Today read once and that a denial never triggers a purchase or opens a workspace. Use simulated responses for payment tests.

## Compatibility checks for v0.1.0

From a full clone of this repository, open the exact source used for these checks in a new sibling directory. Run in Bash with an unused destination.

```sh
git fetch --no-tags origin refs/tags/v0.1.0 &&
  test "$(git rev-parse 'FETCH_HEAD^{commit}')" = "d995a6e0a9d33441c0c1b0430fe9a806c7f24b9b" &&
  git worktree add --detach ../kanban-tasker-android-v0.1.0 d995a6e0a9d33441c0c1b0430fe9a806c7f24b9b
```

Version code 6360 describes the recorded app build. Check the installed code on your test device before attempting an in-place upgrade. Keep the package ID, signing certificate, API origin and sign-in mode stable.

| Client | Counterpart | What was verified |
| --- | --- | --- |
| Android 1.0.5, version code 6360 | Microsoft authority selection | Four local tests covered tenant selection, support for personal accounts where configured and rejection of malformed tenant settings. |
| Android 1.0.5, version code 6360 | Independent callback policy | Two local tests checked verification of known callback flows and the Microsoft To Do callback with Apple sign-in disabled. |

Another 31 build configuration tests passed. These tests used local configuration. Before distributing a signed build, test its actual redirect registration, sign-in, session recovery and workspace access against [API 2.1.54](https://github.com/kanban-tasker/kanban-tasker/tree/v0.1.0).
