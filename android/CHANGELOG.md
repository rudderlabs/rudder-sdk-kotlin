# Changelog

All notable changes to this project will be documented in this file.

# [2.3.2](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@v2.3.1...com.rudderstack.sdk.kotlin.android@v2.3.2) (2026-12-16)

## Bug Fixes

- **core:** Wait for whole store jobs and copy identity only from a shared store ([a2bb169](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/a2bb169ec021cdb9fbf2030bdcbe429f4b5918f7))
- **core:** Gate store writes until the previous instance closes it ([a5f9df9](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/a5f9df9b9df0a582c003dcf8ead7c9d239498ed2))
- **core:** Release the write key only after the store closes ([df1e6c4](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/df1e6c49e3fe98e2cc8b07c5754ef86204ed8feb))

## Refactors

- **core:** Simplify the write-key wait and shutdown drain ([e175f6b](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/e175f6b45e435a22e89d9e66799fb1c5ecc0d2ec))

## Dependency Updates

- The following workspace dependencies were updated
  - dependencies
    - @rudderstack/core bumped from 1.11.0 to 1.11.1


# [2.3.1](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@v2.3.0...com.rudderstack.sdk.kotlin.android@v2.3.1) (2026-11-26)

## Dependency Updates

- The following workspace dependencies were updated
  - dependencies
    - @rudderstack/core bumped from 1.10.0 to 1.11.0


# [2.3.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@v2.2.0...com.rudderstack.sdk.kotlin.android@v2.3.0) (2026-11-19)

## Features

- Refuse a second running instance for a write key ([#392](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/392)) ([2721793](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/27217935693c9d3074d9521c91b2a45d0df9a3eb))

## Dependency Updates

- The following workspace dependencies were updated
  - dependencies
    - @rudderstack/core bumped from 1.9.0 to 1.10.0


# [2.2.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@v2.1.0...com.rudderstack.sdk.kotlin.android@v2.2.0) (2026-11-12)

## Features

- **android:** Refresh the source config while the app is in the foreground ([#386](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/386)) ([ee93729](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/ee93729985f795ad85e932dbcda8c4e59e84785d))

## Bug Fixes

- **android:** Keep the empty list for an invalid first filter list ([#389](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/389)) ([858a3a8](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/858a3a8c42d2d45655a8472ea0d28d805b205655))
- **android:** Replace the event filter rule in one step ([#384](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/384)) ([48860ba](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/48860bae8c557cad2cd474fa21fdbe380025da3b))

## Dependency Updates

- The following workspace dependencies were updated
  - dependencies
    - @rudderstack/core bumped from 1.8.0 to 1.9.0


# [2.1.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@v2.0.0...com.rudderstack.sdk.kotlin.android@v2.1.0) (2026-10-26)

## Features

- **device-mode:** Answer late ready callbacks with the last result after setup ([#372](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/372)) ([ea10c94](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/ea10c9446431108204d33f521994c8ab58e6d9f2))
- **android:** Send the current activity to late lifecycle observers ([#368](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/368)) ([8188a2c](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/8188a2c3c8a9cd30c3155fdf3eadaa9c997c3bb6))
- **android:** Add lite mode to device-mode integrations ([#367](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/367)) ([947dc0f](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/947dc0fbb25d64e54d69f2edbbe4776018b0d56f))

## Bug Fixes

- **device-mode:** Keep delivering events when one destination throws ([#374](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/374)) ([2dd7e6d](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/2dd7e6d13c03a4eb0bd3a5cf310bba1233f61ad2))
- **device-mode:** Call create again while an integration holds no instance ([#377](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/377)) ([213c294](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/213c2940836c011bca3c868cb3add24c98695acd))


# [2.0.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@v1.8.0...com.rudderstack.sdk.kotlin.android@v2.0.0) (2026-09-29)

## ⚠ Breaking Changes

- **android:** Start a session and lifecycle events on the first foreground ([#358](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/358)) ([2cd7e14](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/2cd7e14149990a11d1e6af20e5c68dc0f8ff25d5))

## Features

- **android:** Start a session and lifecycle events on the first foreground ([#358](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/358)) ([2cd7e14](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/2cd7e14149990a11d1e6af20e5c68dc0f8ff25d5))

## Dependency Updates

- The following workspace dependencies were updated
  - dependencies
    - @rudderstack/core bumped from 1.7.0 to 1.8.0


# [1.8.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@v1.7.1...com.rudderstack.sdk.kotlin.android@v1.8.0) (2026-09-22)

## Features

- **core:** Guard sdk-managed context keys via a reserved-key registry ([#346](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/346)) ([614fabf](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/614fabf3bf6ca67289c41bfae1dbca143d3723bb))
- **android:** Gate device-mode destinations on user consent ([#343](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/343)) ([bf3ace4](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/bf3ace43a80d6e012ac35213771d14e35e7c44b9))
- **android:** Add consent management stamping plugin ([#341](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/341)) ([da09877](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/da0987743a56444ece171c58d0dc6f92cb938e43))
- **android:** Add consent management configuration and setConsent API ([#340](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/340)) ([cfa466e](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/cfa466e82a91ced74b58c4a03186e9af6344c707))

## Dependency Updates

- The following workspace dependencies were updated
  - dependencies
    - @rudderstack/core bumped from 1.6.1 to 1.7.0


# [1.7.1](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@v1.7.0...com.rudderstack.sdk.kotlin.android@v1.7.1) (2026-07-20)

## Bug Fixes

- Prevent duplicate Application Installed events from background SDK init ([#326](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/326)) ([58bec87](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/58bec87119f0b18be7b178c267720746157dbf07))
- **device-mode:** Apply event filtering for late-subscribing plugins ([#325](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/325)) ([3fa0ee2](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/3fa0ee278ae720bcec1cbaf00a6f6e9e987be9bd))

## Chores

- Relicense under MIT ([#328](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/328)) ([5a3e230](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/5a3e23092430fd8da7c421abcb87800b420cc4a8))

## Dependency Updates

- The following workspace dependencies were updated
  - dependencies
    - @rudderstack/core bumped from 1.6.0 to 1.6.1


# [1.7.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@v1.6.0...com.rudderstack.sdk.kotlin.android@v1.7.0) (2026-06-03)

## Features

- **session:** Add option to skip session activity updates for background events ([#317](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/317)) ([9beb4d4](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/9beb4d41a04d0d7554712996892e1d0a4bb603c5))


# [1.6.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@v1.5.0...com.rudderstack.sdk.kotlin.android@v1.6.0) (2026-04-02)

## Features

- Update and add logs ([#294](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/294)) ([2d86bb9](https://github.com/rudderlabs/rudder-sdk-kotlin/commit/2d86bb978c5500940d602f08f37e663ad174ee0a))

## Dependency Updates

- The following workspace dependencies were updated
  - dependencies
    - @rudderstack/core bumped from 1.5.0 to 1.6.0


# [1.5.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@1.4.0...com.rudderstack.sdk.kotlin.android@1.5.0) (2026-03-17)

## Features

- Add per-module CHANGELOG.md files ([#291](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/291))
- Implement instance based logging ([#276](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/276))
- Use local project modules with unified publishing script and Gradle build cache ([#272](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/272))

## Dependency Updates

- Update core dependency to 1.5.0

# [1.4.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@1.3.0...com.rudderstack.sdk.kotlin.android@1.4.0) (2026-03-03)

## Features

- Use system clock time instead of system uptime in session management ([#264](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/264))

## Bug Fixes

- Make storage more testable and add unit tests ([#265](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/265))

# [1.3.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@1.2.0...com.rudderstack.sdk.kotlin.android@1.3.0) (2026-02-17)

## Features

- Add retry headers with persisted state for improved reliability of event delivery ([#260](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/260))
- Add timeout error type and SSL exception handling ([#259](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/259))

# [1.2.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@1.1.2...com.rudderstack.sdk.kotlin.android@1.2.0) (2026-02-03)

## Features

- Refactor error handling nomenclature for retryable and non-retryable errors ([#249](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/249))

# [1.1.2](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@1.1.1...com.rudderstack.sdk.kotlin.android@1.1.2) (2026-01-06)

## Bug Fixes

- Restrict source config to mobile platforms only ([#235](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/235))

# [1.1.1](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/com.rudderstack.sdk.kotlin.android@1.1.0...com.rudderstack.sdk.kotlin.android@1.1.1) (2025-12-23)

## Bug Fixes

- Fix last activity time greater than current monotonic time in session issue ([#237](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/237))

# [1.1.0](https://github.com/rudderlabs/rudder-sdk-kotlin/compare/v1.0.0...com.rudderstack.sdk.kotlin.android@1.1.0) (2025-09-29)

## Features

- Add new reset API overload ([#215](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/215))
- Add writeKey in query params for sourceConfig request ([#219](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/219))
- Update library package name in context.library.name in event payload ([#221](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/221))

## Bug Fixes

- Fix LoggerAnalytics error method ([#220](https://github.com/rudderlabs/rudder-sdk-kotlin/pull/220))

# [1.0.0](https://github.com/rudderlabs/rudder-sdk-kotlin/releases/tag/v1.0.0) (2025-05-14)

- Initial stable release
