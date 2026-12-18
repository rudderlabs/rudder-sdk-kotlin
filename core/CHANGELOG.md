# Changelog

All notable changes to this project will be documented in this file.

# [1.11.1](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@v1.11.0...com.rudderstack.sdk.kotlin.core@v1.11.1) (2026-12-16)

## Bug Fixes

- **core:** Keep the call order of gated store jobs ([2591ef7](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/2591ef775f6b5348e16f314fd2b4d2fe8dda04ef))
- **core:** Wait for whole store jobs and copy identity only from a shared store ([a2bb169](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/a2bb169ec021cdb9fbf2030bdcbe429f4b5918f7))
- **core:** Keep gated writes when a waiting instance shuts down ([2e17da4](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/2e17da4454e8eb488b04371950a93637bc1d9072))
- **core:** Gate store writes until the previous instance closes it ([a5f9df9](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/a5f9df9b9df0a582c003dcf8ead7c9d239498ed2))
- **core:** Keep the old constructor signature for binary compatibility ([e6654a5](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/e6654a554aed3745497d248438d8df97c742c3b0))
- **core:** Store queued events before shutdown cancels the scope ([6aa1587](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/6aa1587b70670eb3029677c10faf26ad6b166d63))
- **core:** Release the write key only after the store closes ([df1e6c4](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/df1e6c49e3fe98e2cc8b07c5754ef86204ed8feb))

## Refactors

- **core:** Simplify the write-key wait and shutdown drain ([e175f6b](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/e175f6b45e435a22e89d9e66799fb1c5ecc0d2ec))


# [1.11.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@v1.10.0...com.rudderstack.sdk.kotlin.core@v1.11.0) (2026-11-26)

## Features

- **core:** Mark source config refresh requests with a query parameter ([#395](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/395)) ([481d195](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/481d195bb5b2e0556543b515a01011911782206b))


# [1.10.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@v1.9.0...com.rudderstack.sdk.kotlin.core@v1.10.0) (2026-11-19)

## Features

- Refuse a second running instance for a write key ([#392](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/392)) ([2721793](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/27217935693c9d3074d9521c91b2a45d0df9a3eb))
- **core:** Add context.wrapperLibrary for wrapper sdks ([#391](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/391)) ([9969d06](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/9969d06fef052ab3176886b590efa8a506f8b2eb))


# [1.9.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@v1.8.0...com.rudderstack.sdk.kotlin.core@v1.9.0) (2026-11-12)

## Features

- **android:** Refresh the source config while the app is in the foreground ([#386](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/386)) ([ee93729](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/ee93729985f795ad85e932dbcda8c4e59e84785d))

## Bug Fixes

- **core:** Pause uploads on a 404 and flush on re-enable ([#387](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/387)) ([2cd33b8](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/2cd33b8c301454036b5791b889d2e8c5cbbc42be))


# [1.8.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@v1.7.0...com.rudderstack.sdk.kotlin.core@v1.8.0) (2026-09-29)

## Features

- **core:** Record whether the app was in the foreground when an event was created ([#361](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/361)) ([951c160](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/951c16033b9ca489a366403fb541f0aa2d9888d4))


# [1.7.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@v1.6.1...com.rudderstack.sdk.kotlin.core@v1.7.0) (2026-09-22)

## Features

- **core:** Guard sdk-managed context keys via a reserved-key registry ([#346](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/346)) ([614fabf](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/614fabf3bf6ca67289c41bfae1dbca143d3723bb))
- **android:** Gate device-mode destinations on user consent ([#343](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/343)) ([bf3ace4](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/bf3ace43a80d6e012ac35213771d14e35e7c44b9))


# [1.6.1](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@v1.6.0...com.rudderstack.sdk.kotlin.core@v1.6.1) (2026-07-20)

## Bug Fixes

- Prevent duplicate Application Installed events from background SDK init ([#326](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/326)) ([58bec87](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/58bec87119f0b18be7b178c267720746157dbf07))
- **device-mode:** Apply event filtering for late-subscribing plugins ([#325](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/325)) ([3fa0ee2](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/3fa0ee278ae720bcec1cbaf00a6f6e9e987be9bd))

## Chores

- Relicense under MIT ([#328](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/328)) ([5a3e230](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/5a3e23092430fd8da7c421abcb87800b420cc4a8))


# [1.6.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@v1.5.0...com.rudderstack.sdk.kotlin.core@v1.6.0) (2026-04-02)

## Features

- Update and add logs ([#294](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/294)) ([2d86bb9](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/2d86bb978c5500940d602f08f37e663ad174ee0a))

## Refactors

- Update deprecation messages in LoggerAnalytics ([#303](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/303)) ([ddc090e](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/ddc090ed3e1450c8a58b9a29e39f4b2300cded4a))


# [1.5.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@1.4.0...com.rudderstack.sdk.kotlin.core@1.5.0) (2026-03-17)

## Features

- Add per-module CHANGELOG.md files ([#291](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/291))
- Implement instance based logging ([#276](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/276))
- Use local project modules with unified publishing script and Gradle build cache ([#272](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/272))

## Refactors

- Remove open modifier from storageType param ([#289](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/289))

# [1.4.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@1.3.0...com.rudderstack.sdk.kotlin.core@1.4.0) (2026-03-03)

## Features

- Make storage dependencies injectable with expanded tests ([#265](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/265))

# [1.3.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@1.2.0...com.rudderstack.sdk.kotlin.core@1.3.0) (2026-02-17)

## Features

- Add retry headers with persisted state for improved reliability of event delivery ([#260](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/260))
- Add timeout error type and SSL exception handling ([#259](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/259))

# [1.2.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@1.1.2...com.rudderstack.sdk.kotlin.core@1.2.0) (2026-02-03)

## ⚠ Breaking Changes

- Default storage type changed from FILE to IN_MEMORY ([#253](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/253))

## Features

- Add configurable in-memory storage implementation ([#253](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/253))
- Refactor error handling nomenclature for retryable and non-retryable errors ([#249](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/249))

## Bug Fixes

- Correct PropertiesFile.clear(key) to remove only specified key ([#254](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/254))
- Fix event ordering issue in server-side environment ([#252](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/252))

# [1.1.2](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@1.1.1...com.rudderstack.sdk.kotlin.core@1.1.2) (2026-01-06)

## Bug Fixes

- Restrict source config to mobile platforms only ([#235](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/235))

# [1.1.1](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.core@1.1.0...com.rudderstack.sdk.kotlin.core@1.1.1) (2025-12-23)

## Bug Fixes

- Fix last activity time greater than current monotonic time in session issue ([#237](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/237))

# [1.1.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/v1.0.0...com.rudderstack.sdk.kotlin.core@1.1.0) (2025-09-29)

## Features

- Add new reset API overload ([#215](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/215))
- Add writeKey in query params for sourceConfig request ([#219](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/219))
- Update library package name in context.library.name in event payload ([#221](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/221))

## Bug Fixes

- Fix LoggerAnalytics error method ([#220](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/220))

# [1.0.0](https://github.com/rudderlabs/rudder-sdk-kotlin/releases/tag/v1.0.0) (2025-05-14)

- Initial stable release
