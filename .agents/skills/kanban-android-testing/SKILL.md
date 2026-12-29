---
name: kanban-android-testing
description: Choose and run local Kanban Tasker Android regression checks for Gradle flavors, sign-in, workspace changes, Today, Calendar, Billing or installation upgrades.
---

# Verify an Android change

Use the [module map](../../../docs/architecture.md) to identify the state owner and its callers. Work from the repository root with the [documented SDK and JDK](../../../README.md). Use a clean shell with `BOARDS_OFFICIAL` unset for independent builds. In PowerShell replace `./gradlew` with `.\gradlew.bat`. Add `--offline` when the wrapper, SDK and dependencies are cached.

## Select the checks

Run the relevant lines. The first covers installation identity, callbacks and session handling. The next two pair data or Billing behavior with presentation.

```sh
./gradlew :build-logic:test :app:testCommunityDebugUnitTest
./gradlew :core:data:testDebugUnitTest :feature:agenda:testDebugUnitTest
./gradlew :core:billing:testDebugUnitTest :feature:billing:testDebugUnitTest
```

For a cross-module change, run the [full local build](../../../docs/testing.md) and inspect the affected modules' `build/test-results/` reports. If a test selection ran zero cases, check the variant and filter before reporting success.

- **Startup and access.** In `TodayBillingRetryTest`, exercise one retry of the initial unanchored read for a temporary access refresh. A denial, rate limit or account switch must prevent that retry. Check both current and all workspaces.
- **Dates.** Compare the same all-day and timed tasks in Today, Calendar and the editor after relaunch. Keep the calendar date of an all-day task stable across time zones. For a timed task near midnight, check which day contains its due time in the viewer’s time zone.
- **Billing.** With Billing disabled, keep sign-in and workspace access available to authorized users and hide purchase controls. With Billing enabled, verify the configured quota and denial path. Independent builds never start Play checkout.

## Check device behavior separately

For UI fixtures use the disposable managed device in the [device guide](../../../docs/testing.md). Interactive sign-in needs a browser-enabled emulator and a ready API and issuer. Select its serial explicitly before reversing ports. Stop if the target is ambiguous. The [provider guide](../../../docs/independent-providers.md) covers callback registrations.

For an [upgrade rehearsal](../../../COMPATIBILITY.md), verify the same package and signing certificate with a higher version code. A changed API origin or login mode can create another package. Preserve the previous installation and report any untested migration or Play signing step.
