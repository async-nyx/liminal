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
import platform.darwin.TASK_POWER_INFO
import platform.darwin.task_power_info_data_t
import platform.MetricKit.MXMetricManager
import platform.MetricKit.MXMetricPayload
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import kotlinx.cinterop.BetaInteropApi
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.mach_task_self_
import platform.darwin.natural_tVar
import platform.darwin.task_info
import platform.darwin.task_threads
import platform.darwin.thread_info
import platform.darwin.thread_basic_info
import platform.darwin.THREAD_BASIC_INFO
import kotlinx.cinterop.UIntVar
import platform.darwin.mach_port_deallocate
import platform.darwin.vm_deallocate
import platform.posix.pthread_from_mach_thread_np
import platform.posix.pthread_getname_np
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.darwin.task_vm_info_data_t
import platform.darwin.vm_address_tVar
import platform.darwin.vm_kernel_page_size
import platform.darwin.vm_region_recurse_64
import platform.darwin.vm_region_submap_info_64
import platform.darwin.vm_size_tVar
import platform.posix.RUSAGE_SELF
import platform.posix.getrusage
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationState
import kotlinx.coroutines.withContext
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
 * - a frame 50 ms late counts as a stall (no thread polls for it);
 * - every 2 s (every 20 s in a heat test): getrusage (CPU of every thread), task_vm_info.phys_footprint (the memory iOS counts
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

    @Volatile private var battery = -1.0

    /** [heatOnly]: no display link, a reading every 20 s; else frames, and a reading every 2 s */
    fun start(heatOnly: Boolean) {
        stop()
        onMain {
            if (!heatOnly) {
                val t = FrameTicker()
                ticker = t
                link = CADisplayLink.displayLinkWithTarget(t, NSSelectorFromString("tick:")).also {
                    it.addToRunLoop(NSRunLoop.mainRunLoop, NSRunLoopCommonModes)
                }
            }
            UIDevice.currentDevice.batteryMonitoringEnabled = true
        }
        vitalAt = 0L
        threadCpu = HashMap()
        job = CoroutineScope(Dispatchers.Default).launch { watch(heatOnly) }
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

    private suspend fun watch(heatOnly: Boolean) {
        val every = if (heatOnly) 20 else 2
        var lastCpu = cpuMicros()
        var lastWall = Perf.nanos()
        var lastEpoch = gc()?.first ?: -1L
        val until = lastWall + 30 * 60_000_000_000L
        var seconds = 0
        while (currentCoroutineContext().isActive) {
            delay(every * 1000L)
            seconds += every
            val now = Perf.nanos()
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
            // UIKit is asked on the main thread
            val line = if (seconds % 20 == 0) withContext(Dispatchers.Main) {
                battery = UIDevice.currentDevice.batteryLevel.toDouble()
                vitals() + " · " + Perf.screen + (if (Perf.playing) "+play" else "") +
                    (if (UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateBackground) " bg" else "")
            } else null
            if (!heatOnly) {
                Perf.sample(pct, footprintMb(), NSProcessInfo.processInfo.thermalState.value.toInt(), battery, pauses, every)
                if (seconds % 30 == every) Perf.memorySample(footprintMb(), memory())
            }
            line?.let { Perf.vital(it) }
            Perf.cost(Perf.nanos() - now)
            // left on, it would cost battery for nothing
            if (now > until) { Perf.note("recording stopped by itself"); Perf.stop(); break }
        }
    }

    private var vitalAt = 0L
    private var threadCpu = HashMap<UInt, Long>()

    /**
     * One reading for the temperature log, on the main thread: the app's processor use since the last one
     * (100 % = one core), the threads that used it, heat, battery and memory.
     */
    fun vitals(): String {
        UIDevice.currentDevice.batteryMonitoringEnabled = true
        val now = Perf.nanos()
        val byName = HashMap<String, Long>()
        val seen = HashMap<UInt, Long>()
        memScoped {
            val list = alloc<CPointerVar<UIntVar>>()
            val count = alloc<mach_msg_type_number_tVar>()
            if (task_threads(mach_task_self_, list.ptr, count.ptr) != KERN_SUCCESS) return@memScoped
            val ports = list.value ?: return@memScoped
            val name = allocArray<ByteVar>(64)
            for (i in 0 until count.value.toInt()) {
                val port = ports[i]
                val info = alloc<thread_basic_info>()
                val n = alloc<mach_msg_type_number_tVar>()
                n.value = (sizeOf<thread_basic_info>() / sizeOf<natural_tVar>()).convert()
                if (thread_info(port, THREAD_BASIC_INFO.convert(), info.ptr.reinterpret(), n.ptr) == KERN_SUCCESS) {
                    val us = info.user_time.seconds * 1_000_000L + info.user_time.microseconds +
                        info.system_time.seconds * 1_000_000L + info.system_time.microseconds
                    seen[port] = us
                    val used = us - (threadCpu[port] ?: 0L)
                    name[0] = 0
                    pthread_from_mach_thread_np(port)?.let { pthread_getname_np(it, name, 64u) }
                    val key = if (i == 0) "main" else name.toKString().ifEmpty { "unnamed" }.take(28)
                    byName[key] = (byName[key] ?: 0L) + used.coerceAtLeast(0L)
                }
                mach_port_deallocate(mach_task_self_, port)
            }
            vm_deallocate(mach_task_self_, ports.rawValue.toLong().toULong().convert(), (count.value.toLong() * sizeOf<UIntVar>()).convert())
        }
        val wall = ((now - vitalAt) / 1000L).coerceAtLeast(1L)
        val first = vitalAt == 0L
        vitalAt = now
        threadCpu = seen
        fun pct(us: Long) = (us * 100L / wall).toInt()
        val cpu = if (first) "first reading" else "cpu " + pct(byName.values.sum()) + "% [" +
            byName.entries.sortedByDescending { it.value }.take(4).filter { pct(it.value) > 0 }.joinToString(", ") { it.key + " " + pct(it.value) } + "]"
        val level = (UIDevice.currentDevice.batteryLevel * 100).toInt()
        return "thermal ${NSProcessInfo.processInfo.thermalState.value} · $cpu · ${footprintMb().toInt()} MB · battery $level% · wakeups ${wakeups()}"
    }

    /** [vitals] on demand (Perf.snapshot), with the processor time used since the app started; on the main thread */
    fun snapshot(): String {
        val line = vitals() + " · cpu total ${cpuMicros() / 1_000_000} s"
        // the battery is watched only while something records
        if (job == null) UIDevice.currentDevice.batteryMonitoringEnabled = false
        return line
    }

    /** how often the app has woken the processor since it started: from sleep by an interrupt, and the whole package from idle */
    private fun wakeups(): String = memScoped {
        val info = alloc<task_power_info_data_t>()
        val count = alloc<mach_msg_type_number_tVar>()
        count.value = (sizeOf<task_power_info_data_t>() / sizeOf<natural_tVar>()).convert()
        if (task_info(mach_task_self_, TASK_POWER_INFO.convert(), info.ptr.reinterpret(), count.ptr) != KERN_SUCCESS) return "?"
        "${info.task_interrupt_wakeups}/${info.task_platform_idle_wakeups}"
    }

    /**
     * What iOS itself measured, up to a day per entry, as MetricKit kept it: processor and GPU time, memory,
     * network bytes, disk writes, hangs and animation hitches. Empty on a new install: the first comes after a day.
     */
    fun system(): List<String> = MXMetricManager.sharedManager.pastPayloads.mapNotNull { p ->
        (p as? MXMetricPayload)?.JSONRepresentation()?.let { NSString.create(it, NSUTF8StringEncoding)?.toString() }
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
