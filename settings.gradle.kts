// panorama: `core` is the service of part 1 on the plain JVM; `app`, the Android app of part 2,
// puts the same service behind its screens.
pluginManagement {
    repositories {
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google()
    }
}

rootProject.name = "panorama"
include("core")
include("app")
