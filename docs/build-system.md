# Build system

## Current toolchain

- Android Gradle Plugin: 9.5.3
- Gradle: 9.9.3
- Built-in Kotlin support: enabled by AGP (Kotlin Gradle Plugin 2.2.10)
- Kotlin Compose compiler plugin: 2.2.10
- Compose BOM: 2025.10.01
- Android compileSdk / targetSdk: 36
- JDK: 17

AGP 9.5 provides built-in Kotlin support. Do not apply `org.jetbrains.kotlin.android` alongside the Android plugin. The Compose compiler plugin version is aligned with the Kotlin Gradle Plugin version. Kotlin 2.2.10 is within the Kotlin range supported by the current CodeQL extractor.

The Compose BOM is pinned to a release whose AndroidX artifacts are compatible with compileSdk 36.

AGP 9.5 requires Gradle 9.6.0 or newer; CI currently pins Gradle 9.9.3.

## CI

GitHub Actions installs Gradle 9.9.3 using `gradle/actions/setup-gradle` and invokes Gradle directly. The repository does not yet contain the Gradle Wrapper scripts and wrapper JAR; adding a verified wrapper distribution is tracked as a follow-up before relying on local `./gradlew` builds.
