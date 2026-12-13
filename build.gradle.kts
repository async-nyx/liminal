// Liminal Native: one set of Kotlin sources (common/src) compiled with Kotlin/Native into the iOS
// app (:ios, built on a Mac). common/core holds the pure-Kotlin security code (tested on any OS by
// :verify); :playground compiles the same screens for the desktop JVM, for UI work on Windows only.
// Forked from TubeHaus (biolend83/tubehaus, GPL-3.0); see NOTICE.md.
plugins {
    id("org.jetbrains.kotlin.jvm") version "2.2.0" apply false
    id("org.jetbrains.kotlin.multiplatform") version "2.2.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.0" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.0" apply false
    id("org.jetbrains.compose") version "1.8.2" apply false
}
