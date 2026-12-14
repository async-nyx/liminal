// Liminal Desktop UI Playground (Phase 3.1 PoC): DEVELOPMENT ONLY.
//
// The same Compose screens as the iOS app (common/src), compiled for the desktop JVM, in an
// iPhone 14 frame (390 x 844 points) with offline mock data: no network, no account, no server.
//   ./gradlew :playground:run           a window to look at
//   ./gradlew :playground:hotRun --autoReload   the same with Compose Hot Reload (edit, save, see)
//   ./gradlew :playground:shots          PNGs of each screen, light and dark, without a window
//
// Never a dependency of :ios and never in the IPA: verify/ checks that ios/build.gradle.kts and
// ios/app/project.yml don't name it. common/jvm (the JVM side of the engine) comes from upstream's
// android-app branch, commit 5931b63562f75e6c4445a73859b26610ea8272bd (see playground/README.md).
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
    id("org.jetbrains.compose.hot-reload") version "1.0.0"
}

// common/jvm's Net.kt with one line added: the playground's Offline interceptor first, which answers
// every request itself (generated thumbnails, "offline" for the rest), so nothing reaches the network.
// Made at build time, so the playground never drifts from the app's own client.
val offlineNet = layout.buildDirectory.dir("generated/offline-net")
val makeOfflineNet = tasks.register("makeOfflineNet") {
    val src = rootProject.file("common/jvm/app/tubehaus/engine/Net.kt")
    val out = offlineNet.get().file("app/tubehaus/engine/Net.kt").asFile
    inputs.file(src)
    outputs.dir(offlineNet)
    doLast {
        val text = src.readText()
        val anchor = "OkHttpClient.Builder()"
        check(text.split(anchor).size == 2) { "Net.kt changed: expected exactly one $anchor" }
        out.parentFile.mkdirs()
        out.writeText(text.replace(anchor, "$anchor\n        .addInterceptor(app.liminal.playground.Offline)"))
    }
}
tasks.named("compileKotlin") { dependsOn(makeOfflineNet) }

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        optIn.addAll("androidx.compose.material3.ExperimentalMaterial3Api", "androidx.compose.foundation.layout.ExperimentalLayoutApi")
    }
    sourceSets["main"].kotlin.srcDirs("src", "../common/src", "../common/jvm", "../common/core", offlineNet)
    // the app's own Net.kt is replaced by the copy made below, which answers every request offline
    sourceSets["main"].kotlin.exclude { it.file.invariantSeparatorsPath.endsWith("common/jvm/app/tubehaus/engine/Net.kt") }
}

sourceSets["main"].resources.srcDir("../common/fonts")
sourceSets["main"].resources.srcDir("../ios/licenses")

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:5.4.0")
    // QuickJS: only because common/jvm's JsSabr refers to it; the playground never plays a stream
    implementation("io.github.dokar3:quickjs-kt:1.0.5")
    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    implementation("com.squareup.okio:okio:3.10.2")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.2.0")
    implementation("net.java.dev.jna:jna:5.17.0")
}

compose.desktop {
    application {
        mainClass = "app.liminal.playground.MainKt"
        jvmArgs += listOf("-Xmx1024m")
    }
}

// PNGs of each screen in the iPhone 14 frame, light and dark, rendered off screen (no window, no GPU)
tasks.register<JavaExec>("shots") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.liminal.playground.ShotsKt")
    args(layout.buildDirectory.dir("shots").get().asFile.absolutePath)
    jvmArgs("-Djava.awt.headless=true", "-Xmx1024m")
}

// Phase 3.5: the state written on leaving the app comes back in a new one (headless, offline)
tasks.register<JavaExec>("restoreTest") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.liminal.playground.RestoreTest")
    jvmArgs("-Djava.awt.headless=true")
}

// Phase 3.5: what one person, or a paused history, keeps apart (headless, offline)
tasks.register<JavaExec>("privacyTest") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.liminal.playground.PrivacyTest")
    jvmArgs("-Djava.awt.headless=true")
}

// Hot Reload's recompiler starts `cmd /c gradlew.bat` in the project folder. With
// NoDefaultCurrentDirectoryInExePath set (some shells and agents set it), cmd doesn't look in the current
// folder and auto-reload never runs. Development only: the playground's own run tasks clear it.
tasks.withType<JavaExec>().configureEach { environment.remove("NoDefaultCurrentDirectoryInExePath") }
