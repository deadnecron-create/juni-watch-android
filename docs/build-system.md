# Build system

## Current toolchain

- Android Gradle Plugin: 9.5.3
- Gradle: 9.9.3
- Built-in Kotlin support: enabled by AGP
- Kotlin Compose compiler plugin: 2.5.0
- Compose BOM: 2026.09.00
- Android compileSdk / targetSdk: 36 (API 37 package is not yet available in the configured SDK repository)
- JDK: 17

AGP 9.5 provides built-in Kotlin support. Do not apply `org.jetbrains.kotlin.android` alongside the Android plugin. The Compose compiler remains a separate Kotlin plugin and must use the same Kotlin version as the Kotlin compiler.

AGP 9.5 requires Gradle 9.6.0 or newer; CI currently pins Gradle 9.9.3.

## CI

GitHub Actions installs Gradle 9.9.3 using `gradle/actions/setup-gradle` and invokes Gradle directly. The repository does not yet contain the Gradle Wrapper scripts and wrapper JAR; adding a verified wrapper distribution is tracked as a follow-up before relying on local `./gradlew` builds.
