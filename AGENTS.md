# Working on Kanban Tasker for Android

Read and follow the [Android architecture](docs/architecture.md) before editing. Trace a change through the affected Gradle modules. Keep Compose presentation in `feature`, workspace refresh and paging in `core/data`, and transport contracts in `core/network`. Check module dependencies in the relevant build files.

- For sign-in, install identity or configuration changes, review [build inputs](docs/configuration.md) and [upgrade compatibility](COMPATIBILITY.md). Keep local overrides out of version control. The `community` flavor name is part of existing build commands.
- For account and workspace changes, test a sign-out or account switch during a pending read. Results from the previous account must never populate the next one.
- Follow [contribution guidance](CONTRIBUTING.md). Use the [Android testing skill](.agents/skills/kanban-android-testing/SKILL.md) to choose local checks. State which variant and test suites ran and whether a device was involved.
