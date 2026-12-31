# Android architecture

The [Gradle settings](../settings.gradle.kts) include the app, shared libraries, feature modules, a widget and a benchmark project. [Build logic](../build-logic/) is a separate included build. It validates installation identity, provider settings and release configuration.

```mermaid
flowchart LR
    App[Application and MainActivity] --> Shell[Navigation]
    Shell --> Feature[Compose feature]
    Feature --> Data[Data and domain layer]
    Data --> Local[Room]
    Data --> Transport[Network]
    Transport --> API[Kanban API]
    Auth[Sign-in and session] --> Transport
```

This shows a typical request. Use each module's `build.gradle.kts` for exact compile dependencies.

## Module directory

| Module | Start here for |
| --- | --- |
| [`:app`](../app/) | Application, MainActivity, Hilt wiring, build flavors, manifest and navigation entry points |
| [`:core:common`](../core/common/) | Shared utilities used across modules |
| [`:core:model`](../core/model/) | Shared data types |
| [`:core:domain`](../core/domain/) | Domain contracts and business rules |
| [`:core:network`](../core/network/) | API interfaces, session requests and paged responses |
| [`:core:database`](../core/database/) | Room persistence and database migrations |
| [`:core:data`](../core/data/) | Repositories, workspace data, refresh and synchronization |
| [`:core:auth`](../core/auth/) | Sign-in, callbacks and session support |
| [`:core:billing`](../core/billing/) | Plan and purchase integration |
| [`:core:notifications`](../core/notifications/) | Device notification infrastructure |
| [`:core:designsystem`](../core/designsystem/) | Theme and shared design primitives |
| [`:core:ui`](../core/ui/) | Reusable UI behavior and components |
| [`:core:testing`](../core/testing/) | Shared fixtures and test utilities |
| [`:feature:auth`](../feature/auth/) | Sign-in screens and user-facing authentication state |
| [`:feature:shell`](../feature/shell/) | Top-level navigation and app shell |
| [`:feature:workspaces`](../feature/workspaces/) | Workspace selection and management |
| [`:feature:boards`](../feature/boards/) | Boards, columns, tasks and editing |
| [`:feature:agenda`](../feature/agenda/) | Today and Calendar |
| [`:feature:lists`](../feature/lists/) | Lists and list items |
| [`:feature:integrations`](../feature/integrations/) | Connected services and imports |
| [`:feature:ai`](../feature/ai/) | Assistant UI |
| [`:feature:billing`](../feature/billing/) | Plan, usage and purchase presentation |
| [`:feature:account`](../feature/account/) | Account and settings screens |
| [`:widget`](../widget/) | Home screen widget and its data presentation |
| [`:benchmark`](../benchmark/) | Performance and baseline profile harness |

## Trace a task from Today to the server

1. [KanbanTaskerApplication](../app/src/main/java/com/johnsontech/kanbantasker/KanbanTaskerApplication.kt) initializes application services. [MainActivity](../app/src/main/java/com/johnsontech/kanbantasker/MainActivity.kt) hosts the UI and receives links.
2. Start in [agenda](../feature/agenda/) for a Today or Calendar issue. Check [data](../core/data/) for refresh, cached state and paging behavior before changing a screen's filters.
3. Follow [agenda requests](../core/network/src/main/java/com/johnsontech/kanbantasker/core/network/AgendaPagingApiService.kt) or [the general API](../core/network/src/main/java/com/johnsontech/kanbantasker/core/network/KanbanApiService.kt) for HTTP contracts. For a local persistence change inspect [KanbanDatabase](../core/database/src/main/java/com/johnsontech/kanbantasker/core/database/KanbanDatabase.kt) and test an upgrade with existing data.
4. Verify sign-out, account changes and relaunch. An unavailable access check must not turn into unlimited access. Test a server with Billing off and a connected server independently.

## Build boundaries

[AndroidBuildInputs](../build-logic/src/main/kotlin/AndroidBuildInputs.kt) selects which settings are readable. [StudioProfile](../build-logic/src/main/kotlin/StudioProfile.kt) handles explicit checkout-local opt-in, external registration metadata and upload certificate checks. The private CI path ignores the pointer. [IndependentAuth](../build-logic/src/main/kotlin/IndependentAuth.kt) maps the API origin and auth mode to an application ID. The [app build](../app/build.gradle.kts) wires these values into the package. Changing a screen label never changes that identity.

[Configuration](configuration.md) · [Testing](testing.md) · [Compatibility](../COMPATIBILITY.md)
