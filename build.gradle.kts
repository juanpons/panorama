// The plugins both modules use, each at a fixed version, declared once here so that `core` and
// `app` share one Kotlin: the app's Kotlin is the Kotlin Gradle plugin on this classpath
// (the Android plugin 9 compiles Kotlin itself, with the plugin it finds here).
plugins {
    kotlin("jvm") version "2.4.21" apply false
    id("com.android.application") version "9.5.3" apply false
}
