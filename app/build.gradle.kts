// The Android app of part 2: core's service behind the phone's screens. `./gradlew
// :app:assembleDebug` gives app/build/outputs/apk/debug/app-debug.apk; its own tests run on the
// JVM with `./gradlew test`, as the core's do. The Android plugin compiles its Kotlin with the
// Kotlin of the root build.
plugins {
    id("com.android.application")
}

android {
    namespace = "panorama.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "panorama.app"
        // Android 13, the test phone's: the first with the on-device speech recogniser.
        minSdk = 33
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The coder's own tests are under src/unit, as the core's are: the implementing session's
    // rules refuse an edit under any folder named `test`.
    sourceSets {
        named("test") {
            kotlin.directories.add("src/unit/kotlin")
        }
    }

    testOptions {
        unitTests.all { it.useJUnitPlatform() }
    }
}

dependencies {
    // The service of part 1, whole. SQLite through JDBC is a desktop's: the app gives Android's.
    implementation(project(":core")) {
        exclude(group = "org.xerial", module = "sqlite-jdbc")
    }

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5:2.4.21")
}
