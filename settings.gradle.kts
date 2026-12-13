pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "liminal-native"
// security regression tests (any OS): ./gradlew :verify:test
include(":verify")
// the Windows/desktop UI playground: development only, never part of the iOS app (playground/README.md)
include(":playground")
// the iPhone/iPad app needs Xcode, so it is only part of the build on a Mac
// -Pliminal.iosCheck=true on Windows/Linux: compile (not link) the iOS Kotlin as klibs to catch
// errors without a Mac (Kotlin/Native cross-compilation); the IPA is still built on the Mac CI
val iosCheck = providers.gradleProperty("liminal.iosCheck").orNull == "true"
if ((iosCheck || System.getProperty("os.name").startsWith("Mac")) && file("ios/build.gradle.kts").exists()) {
    include(":ios")
    // TubePatch's compiler plugin, used by the iOS build (ios/patch)
    include(":tubepatch-plugin")
    project(":tubepatch-plugin").projectDir = file("ios/patch/plugin")
}
