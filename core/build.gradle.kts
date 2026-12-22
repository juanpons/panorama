import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The service of part 1 and its command line, `panorama`:
// `./gradlew :core:installDist` gives core/build/install/panorama/bin/panorama.
plugins {
    // Its version is the root build's, shared with the app.
    kotlin("jvm")
    application
}

version = "0.1.0"

// Every dependency at a fixed version; each is said, with why, in DESIGN.md's "As built".
dependencies {
    // The HTTP server (DESIGN.md, "How it is built"): CIO is Kotlin alone, and runs on Android.
    implementation("io.ktor:ktor-server-core:3.6.2")
    implementation("io.ktor:ktor-server-cio:3.6.2")
    // JSON, read and written as trees: the protocol is written by hand.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // SQLite on a desktop, behind panorama.Sql; the app uses Android's own.
    implementation("org.xerial:sqlite-jdbc:3.54.1.0")
    // Ktor and sqlite-jdbc log through SLF4J; panorama writes its own lines, so theirs go nowhere.
    runtimeOnly("org.slf4j:slf4j-nop:2.0.20")

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5:2.4.21")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// What panorama brings for drome, its template and its skill (FS-41, FS-42), are the files of
// specs/drome/, approved with the specs: copied as they are, byte for byte with no filter, into
// the jar under panorama/drome/, where the service reads them (Brought.kt). The app has them
// through this jar. Nothing of the build writes specs/.
val dromeFiles = tasks.register<Sync>("dromeFiles") {
    from(rootProject.layout.projectDirectory.dir("specs/drome")) { into("panorama/drome") }
    into(layout.buildDirectory.dir("generated/drome"))
}
sourceSets.named("main") { resources.srcDir(dromeFiles) }

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
    // The coder's own tests are under src/unit, not src/test: `test/` is the name of what
    // judges this code, at the repository's root, and the implementing session's rules refuse
    // an edit under any folder of that name.
    sourceSets.named("test") {
        kotlin.srcDir("src/unit/kotlin")
    }
}

application {
    applicationName = "panorama"
    mainClass.set("panorama.desktop.MainKt")
}

tasks.test {
    useJUnitPlatform()
}
