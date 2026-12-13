package app.liminal.playground

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File

/**
 * PNGs of each playground screen in the iPhone 14 frame, light and dark, rendered off screen at 3x (as an
 * iPhone 14's display): ./gradlew :playground:shots → playground/build/shots. No window and no GPU, so it
 * also runs in CI or a container. Each screen gets a few seconds of frames so lists and animations settle.
 */
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "build/shots").apply { mkdirs() }
    val scale = 3f
    val w = (390 * scale).toInt()
    val h = (844 * scale).toInt()
    val timings = StringBuilder()
    for ((dark, theme) in listOf(1 to "light", 2 to "dark")) {
        for (page in Page.entries) {
            val state = newState(dark = dark)
            val t0 = System.nanoTime()
            ImageComposeScene(w, h, Density(scale)) {
                CompositionLocalProvider { PhoneFrame(state, systemDark = dark == 2) }
            }.use { scene ->
                var t = 0L
                // a first frame so the app's effects start, then the page, then time for loading and animations
                scene.render(t)
                open(state, page)
                repeat(90) { t += 33_000_000L; scene.render(t); Thread.sleep(15) }
                val img: Image = scene.render(t + 33_000_000L)
                val png = img.encodeToData(EncodedImageFormat.PNG) ?: error("no PNG")
                File(out, "${page.ordinal + 1}-${page.name.lowercase()}-$theme.png").writeBytes(png.bytes)
            }
            val ms = (System.nanoTime() - t0) / 1_000_000
            timings.appendLine("${page.name} $theme: ${ms} ms")
            println("shot ${page.name} $theme (${ms} ms, offline requests so far ${Offline.requests})")
        }
    }
    File(out, "timings.txt").writeText(timings.toString() + "offline requests answered locally: ${Offline.requests}\n")
    // nothing else is running: end the JVM (the app's coroutines would keep it alive)
    kotlin.system.exitProcess(0)
}

