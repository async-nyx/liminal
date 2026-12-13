package app.tubehaus.perf

import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import platform.Foundation.NSBundle
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSRunLoop
import platform.Foundation.NSRunLoopCommonModes
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSThread
import platform.Foundation.thermalState
import platform.QuartzCore.CADisplayLink
import platform.UIKit.UIDevice
import platform.darwin.KERN_SUCCESS
import platform.darwin.NSObject
import platform.darwin.TASK_VM_INFO
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.mach_task_self_
import platform.darwin.natural_tVar
import platform.darwin.task_info
import platform.darwin.task_vm_info_data_t
import platform.darwin.vm_address_tVar
import platform.darwin.vm_kernel_page_size
import platform.darwin.vm_region_recurse_64
import platform.darwin.vm_region_submap_info_64
import platform.darwin.vm_size_tVar
import platform.posix.RUSAGE_SELF
import platform.posix.getrusage
import platform.posix.rusage
import platform.posix.uname
import platform.posix.utsname
import kotlin.concurrent.Volatile

/** the display link's target: one call per frame the screen shows, on the main thread */
private class FrameTicker : NSObject() {
    private var last = 0.0

    @ObjCAction
    fun tick(link: CADisplayLink) {
        val now = link.timestamp
        val budget = (link.targetTimestamp - now) * 1000.0
        if (last > 0.0) Perf.frame((now - last) * 1000.0, budget)
        last = now
    }
}

/**
 * The iPhone's side of the performance recorder (Perf), all on the device and only while it records:
 *
 * - a CADisplayLink on the main run loop: the time between two of its calls is the frame time the user
 *   sees; a late call means the main thread (where Compose draws) was busy;
 * - a watchdog on a background thread that pings the main thread every 10 ms: no answer for 50 ms is a
 *   stall, noted with the Perf span the main thread was in;
 * - once a second: getrusage (CPU of every thread), task_vm_info.phys_footprint (the memory iOS counts
 *   against the app), the thermal state, the battery level, Kotlin/Native's last GC pause.
 */
object PerfProbe {
    fun diagnosticsBuild(): Boolean =
        (NSBundle.mainBundle.objectForInfoDictionaryKey("LiminalDiagnostics") as? String)?.uppercase() == "YES"

    fun isMain(): Boolean = NSThread.isMainThread

    fun device(): String = memScoped {
        val u = alloc<utsname>()
        uname(u.ptr)
        u.machine.toKString() + " iOS " + UIDevice.currentDevice.systemVersion
    }

    private var link: CADisplayLink? = null
    private var ticker: FrameTicker? = null
    private var job: Job? = null

    @Volatile private var pingAt = 0L
    @Volatile private var ackAt = 0L
    @Volatile private var battery = -1.0
    @Volatile private var wantBattery = true

    fun start() {
        onMain {
            if (link == null) {
                val t = FrameTicker()
                ticker = t
                link = CADisplayLink.displayLinkWithTarget(t, NSSelectorFromString("tick:")).also {
                    it.addToRunLoop(NSRunLoop.mainRunLoop, NSRunLoopCommonModes)
                }
            }
            UIDevice.currentDevice.batteryMonitoringEnabled = true
        }
        if (job == null) job = CoroutineScope(Dispatchers.Default).launch { watch() }
    }

    fun stop() {
        job?.cancel(); job = null
        onMain {
            link?.invalidate(); link = null; ticker = null
            UIDevice.currentDevice.batteryMonitoringEnabled = false
        }
    }

    private fun onMain(block: () -> Unit) {
        if (NSThread.isMainThread) block() else dispatch_async(dispatch_get_main_queue()) { block() }
    }

    private fun ping() {
        pingAt = Perf.nanos()
        dispatch_async(dispatch_get_main_queue()) {
            ackAt = Perf.nanos()
            if (wantBattery) {
                wantBattery = false
                battery = UIDevice.currentDevice.batteryLevel.toDouble()
            }
        }
    }

    private suspend fun watch() {
        var stalled = false
        val during = HashMap<String, Int>()
        var lastCpu = cpuMicros()
        var lastWall = Perf.nanos()
        var nextSample = lastWall + 1_000_000_000L
        var lastEpoch = gc()?.first ?: -1L
        ackAt = 0L; pingAt = 0L
        var seconds = 0
        while (currentCoroutineContext().isActive) {
            delay(10)
            val now = Perf.nanos()
            val p = pingAt
            val a = ackAt
            if (a >= p) {
                if (stalled) {
                    Perf.stall((a - p) / 1_000_000.0, during.maxByOrNull { it.value }?.key)
                    stalled = false
                    during.clear()
                }
                ping()
            } else if (now - p > 50_000_000L) {
                stalled = true
                val inSpan = Perf.mainSpan ?: "(no span)"
                during[inSpan] = (during[inSpan] ?: 0) + 1
            }
            if (now >= nextSample) {
                val cpu = cpuMicros()
                val pct = (cpu - lastCpu) * 100.0 / ((now - lastWall) / 1000.0).coerceAtLeast(1.0)
                lastCpu = cpu; lastWall = now
                val pauses = ArrayList<Double>()
                gc()?.let { (epoch, pause) ->
                    if (epoch != lastEpoch) {
                        if (lastEpoch >= 0) {
                            pauses += pause
                            repeat((epoch - lastEpoch - 1).toInt().coerceIn(0, 50)) { Perf.count("gc not seen") }
                        }
                        lastEpoch = epoch
                    }
                }
                Perf.sample(pct, footprintMb(), NSProcessInfo.processInfo.thermalState.value.toInt(), battery, pauses)
                wantBattery = true
                if (++seconds % 10 == 1) Perf.memorySample(footprintMb(), memory())
                nextSample = now + 1_000_000_000L
            }
        }
    }

    /** CPU time of the whole app (every thread), microseconds */
    private fun cpuMicros(): Long = memScoped {
        val ru = alloc<rusage>()
        getrusage(RUSAGE_SELF, ru.ptr)
        ru.ru_utime.tv_sec * 1_000_000L + ru.ru_utime.tv_usec + ru.ru_stime.tv_sec * 1_000_000L + ru.ru_stime.tv_usec
    }

    /** the memory iOS counts against the app (what the jetsam limit applies to), MB */
    private fun footprintMb(): Double = memScoped {
        val info = alloc<task_vm_info_data_t>()
        val count = alloc<mach_msg_type_number_tVar>()
        count.value = (sizeOf<task_vm_info_data_t>() / sizeOf<natural_tVar>()).convert()
        val kr = task_info(mach_task_self_, TASK_VM_INFO.convert(), info.ptr.reinterpret(), count.ptr)
        if (kr == KERN_SUCCESS) info.phys_footprint.toDouble() / 1_048_576.0 else -1.0
    }

    /**
     * The footprint by owner: every region of the app's address space, its pages that count against the app
     * (dirty and swapped or compressed), added up by the tag its allocator gave it (mach/vm_statistics.h)
     */
    fun memory(): String = memScoped {
        val address = alloc<vm_address_tVar>()
        val size = alloc<vm_size_tVar>()
        val depth = alloc<natural_tVar>()
        val info = alloc<vm_region_submap_info_64>()
        val count = alloc<mach_msg_type_number_tVar>()
        val byOwner = HashMap<String, Long>()
        var at: ULong = 0u
        var level = 0u
        val page = vm_kernel_page_size.toLong()
        var regions = 0
        while (regions < 100_000) {
            address.value = at.convert()
            depth.value = level.convert()
            count.value = (sizeOf<vm_region_submap_info_64>() / sizeOf<natural_tVar>()).convert()
            if (vm_region_recurse_64(mach_task_self_, address.ptr, size.ptr, depth.ptr, info.ptr.reinterpret(), count.ptr) != KERN_SUCCESS) break
            if (info.is_submap != 0) { level++; continue }
            regions++
            val bytes = (info.pages_dirtied.toLong() + info.pages_swapped_out.toLong()) * page
            if (bytes > 0) {
                val owner = owner(info.user_tag.toInt())
                byOwner[owner] = (byOwner[owner] ?: 0L) + bytes
            }
            at = address.value.convert<ULong>() + size.value.convert<ULong>()
        }
        val heap = gcHeap()
        "footprint ${footprintMb().toInt()} MB" + (if (heap >= 0) " · Kotlin heap ${heap shr 20} MB" else "") + " · " +
            byOwner.entries.sortedByDescending { it.value }.filter { it.value >= 4L shl 20 }.joinToString(" · ") { "${it.key} ${it.value shr 20}" }
    }

    private fun owner(tag: Int): String = when (tag) {
        1, 2, 3, 4, 6, 7, 8, 9, 11, 12 -> "malloc"
        30 -> "stacks"
        52, 54, 55, 56, 58 -> "CoreGraphics/ImageIO"
        41, 42 -> "Foundation/CoreUI"
        62, 63, 64, 65 -> "JavaScript"
        88 -> "IOSurface"
        100 -> "GPU (IOAccelerator)"
        246 -> "Kotlin"
        0 -> "untagged"
        else -> "tag$tag"
    }

    @OptIn(kotlin.native.runtime.NativeRuntimeApi::class, ExperimentalStdlibApi::class)
    private fun gcHeap(): Long = kotlin.native.runtime.GC.lastGCInfo?.memoryUsageAfter?.get("heap")?.totalObjectsSizeBytes ?: -1L

    /** Kotlin/Native's last garbage collection: its number and how long it stopped the app's threads (ms) */
    @OptIn(kotlin.native.runtime.NativeRuntimeApi::class, ExperimentalStdlibApi::class)
    private fun gc(): Pair<Long, Double>? = kotlin.native.runtime.GC.lastGCInfo?.let {
        // Kotlin/Native 2.2 stops the threads twice per collection (mark start, mark end)
        val first = pause(it.firstPauseStartTimeNs, it.firstPauseEndTimeNs)
        val second = pause(it.secondPauseStartTimeNs, it.secondPauseEndTimeNs)
        it.epoch to (first + second) / 1_000_000.0
    }

    private fun pause(start: Long?, end: Long?): Long = if (start != null && end != null && end > start) end - start else 0L
}
