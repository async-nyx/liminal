// Liminal security regression tests (Phase 3.1). Runs on any OS with a JDK, no Mac and no iPhone:
//   ./gradlew :verify:test
// It compiles common/core (the pure-Kotlin security code the iOS app also compiles) and checks the
// security boundaries: the engine bridge allowlist, the pinned engine and patch, PIN hashing and
// lockout, the (inactive) signed update channel, and static rules over the iOS sources, Info.plist,
// the privacy manifest and the CI workflow. Never part of the iOS app.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) }
    sourceSets["main"].kotlin.srcDirs("../common/core")
    sourceSets["test"].kotlin.srcDirs("test")
}

dependencies {
    testImplementation(kotlin("test-junit"))
}

tasks.test {
    // the static checks read the repository's files
    systemProperty("liminal.root", rootProject.projectDir.absolutePath)
    testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
