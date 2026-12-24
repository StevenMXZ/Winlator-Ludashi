package com.winlator.cmod.core

import android.content.Context
import android.os.Build
import android.os.PerformanceHintManager
import android.os.PowerManager
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Adaptive ADPF (PerformanceHintManager) controller for Wine/DXVK/VKD3D game threads.
 *
 * Works across non-DisplayX renderers (Vulkan, EGL) and any Android 12+ (API 31+) SoC
 * without hardcoded chipset allowlists. Identifies busy game and graphics submission threads,
 * uses closed-loop frame-rate pacing with thermal headroom protection, and updates thread
 * sets in-place on Android 14+ (API 34+) via [PerformanceHintManager.Session.setThreads].
 */
class GamePerformanceBooster(
    context: Context,
    private val telemetry: TelemetrySource
) {
    interface TelemetrySource {
        fun getFrameCount(): Long
        fun getRefreshRateHz(): Float
        fun getFpsLimit(): Int
        fun getActiveWindowPid(): Int
    }

    private val appContext = context.applicationContext
    private val paused = AtomicBoolean(false)
    @Volatile
    private var running = false
    private var worker: Thread? = null

    @Synchronized
    fun start() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Log.i(TAG, "Skipped: requires Android 12+ (current API ${Build.VERSION.SDK_INT})")
            return
        }
        if (running) return
        val hintManager = appContext.getSystemService(PerformanceHintManager::class.java)
        if (hintManager == null) {
            Log.w(TAG, "Failed to start: PerformanceHintManager unavailable on this device")
            return
        }
        val powerManager = appContext.getSystemService(PowerManager::class.java)
        if (powerManager == null) {
            Log.w(TAG, "Failed to start: PowerManager unavailable on this device")
            return
        }
        running = true
        paused.set(false)
        Log.i(TAG, "Started (API ${Build.VERSION.SDK_INT}, preferredUpdateMs=${computeReportIntervalMs(hintManager)})")
        worker = Thread({ loop(hintManager, powerManager) }, "ludashi-adpf-boost").apply {
            isDaemon = true
            start()
        }
    }

    fun pause() {
        paused.set(true)
    }

    fun resume() {
        paused.set(false)
    }

    @Synchronized
    fun stop() {
        if (running) Log.i(TAG, "Stopped")
        running = false
        paused.set(false)
        worker?.interrupt()
        worker = null
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun loop(hintManager: PerformanceHintManager, powerManager: PowerManager) {
        val preferredRateMs = computeReportIntervalMs(hintManager)
        val scanIntervalTicks = max(1, (SCAN_INTERVAL_MS / preferredRateMs).toInt())
        val sampler = ThreadLoadSampler(Process.myPid(), Process.myUid())

        var session: PerformanceHintManager.Session? = null
        var currentTargetNs = DEFAULT_TARGET_NS
        var activeTids: IntArray = IntArray(0)
        var activeTidSet: Set<Int> = emptySet()

        val frameSamples = ArrayDeque<FrameSample>(PACE_WINDOW_SAMPLES + 2)
        var idleNoFramesScans = 0
        var lastSeenFrames = -1L
        var consecutiveSessionFailures = 0
        var lastHeadroomCheckMs = 0L
        var cachedHeadroom = Float.NaN
        var reportDurationNs = (currentTargetNs * BOOST_GAIN_DEFAULT).roundToLong()
        var tick = 0

        try {
            while (running && !Thread.currentThread().isInterrupted) {
                if (paused.get()) {
                    if (session != null) {
                        closeQuietly(session)
                        session = null
                        activeTids = IntArray(0)
                        activeTidSet = emptySet()
                    }
                    idleNoFramesScans = 0
                    Thread.sleep(PAUSED_SLEEP_MS)
                    continue
                }

                if (tick++ % scanIntervalTicks == 0) {
                    val nowMs = android.os.SystemClock.elapsedRealtime()

                    // Query predictive thermal headroom at most once every 10s (Android API guidance).
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        (lastHeadroomCheckMs == 0L || nowMs - lastHeadroomCheckMs >= HEADROOM_POLL_MS)
                    ) {
                        lastHeadroomCheckMs = nowMs
                        cachedHeadroom = readThermalHeadroom(powerManager)
                    }

                    val thermalStatus = powerManager.currentThermalStatus
                    val thermalThrottled = powerManager.isPowerSaveMode ||
                        thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE ||
                        (!cachedHeadroom.isNaN() && cachedHeadroom >= HEADROOM_CUTOFF)

                    // Measure recent frame rate from the active renderer.
                    val frames = telemetry.getFrameCount()
                    if (frames >= 0L) {
                        if (lastSeenFrames >= 0L && frames == lastSeenFrames) {
                            idleNoFramesScans++
                        } else {
                            idleNoFramesScans = 0
                        }
                        lastSeenFrames = frames
                        if (frameSamples.isNotEmpty() && frames < frameSamples.last().frames) {
                            frameSamples.clear()
                        }
                        frameSamples.addLast(FrameSample(nowMs, frames))
                        while (frameSamples.size > PACE_WINDOW_SAMPLES + 1) {
                            frameSamples.removeFirst()
                        }
                    } else {
                        idleNoFramesScans = 0
                    }

                    val refreshHz = sanitizeRefreshHz(telemetry.getRefreshRateHz())
                    val fpsLimit = telemetry.getFpsLimit()
                    val effectiveGoalFps = if (fpsLimit > 0) min(fpsLimit.toDouble(), refreshHz) else refreshHz
                    val measuredFps = computeMeasuredFps(frameSamples)
                    val holdingPace = frameSamples.size >= PACE_WINDOW_SAMPLES &&
                        isHoldingPace(measuredFps, refreshHz, fpsLimit)

                    val desiredTargetNs = computeTargetNs(effectiveGoalFps)
                    val threadLoads = sampler.sample(telemetry.getActiveWindowPid())

                    // Drop session on thermal/power-save or prolonged idle with no presented frames.
                    // When holding pace, keep existing boosted threads inside budget (no sawtooth drop).
                    val nextTids = when {
                        thermalThrottled -> IntArray(0)
                        idleNoFramesScans >= IDLE_NO_FRAMES_SCANS -> IntArray(0)
                        holdingPace -> selectThreads(activeTidSet, threadLoads.filterKeys { it in activeTidSet })
                        else -> selectThreads(activeTidSet, threadLoads)
                    }

                    val nextSet = nextTids.toSet()
                    if (nextSet != activeTidSet) {
                        val hadSession = session != null
                        val updated = applyThreads(hintManager, session, nextTids, desiredTargetNs, currentTargetNs)
                        if (nextTids.isNotEmpty() && updated == null) {
                            consecutiveSessionFailures++
                            session = null
                            activeTids = IntArray(0)
                            activeTidSet = emptySet()
                            if (consecutiveSessionFailures >= MAX_SESSION_FAILURES) {
                                Log.w(TAG, "ADPF rejected child-process TIDs on this device ($consecutiveSessionFailures failures); disabling booster for session")
                                break
                            }
                        } else {
                            consecutiveSessionFailures = 0
                            session = updated
                            activeTids = nextTids
                            activeTidSet = nextSet
                            currentTargetNs = desiredTargetNs
                            if (nextTids.isNotEmpty()) {
                                val summary = nextTids.joinToString { tid ->
                                    val load = threadLoads[tid]
                                    val pct = ((load?.share ?: 0.0) * 100.0).toInt()
                                    "${load?.name ?: "?"}/$tid:$pct%"
                                }
                                Log.i(TAG, "Boosting [$summary] target=${currentTargetNs / 1_000_000}ms fps=${measuredFps.toInt()}${if (holdingPace) " (holding pace)" else ""}")
                            } else if (hadSession) {
                                val reason = when {
                                    thermalThrottled -> "thermal/power-save"
                                    idleNoFramesScans >= IDLE_NO_FRAMES_SCANS -> "idle"
                                    else -> "low thread load"
                                }
                                Log.i(TAG, "Released ADPF session ($reason)")
                            }
                        }
                    } else if (session != null && abs(desiredTargetNs - currentTargetNs) >= TARGET_CHANGE_TOLERANCE_NS) {
                        try {
                            session.updateTargetWorkDuration(desiredTargetNs)
                            currentTargetNs = desiredTargetNs
                        } catch (t: RuntimeException) {
                            Log.w(TAG, "updateTargetWorkDuration failed", t)
                        }
                    }

                    reportDurationNs = computeReportWorkNs(
                        targetNs = currentTargetNs,
                        measuredFps = measuredFps,
                        goalFps = effectiveGoalFps,
                        holdingPace = holdingPace,
                        thermalHeadroom = cachedHeadroom
                    )
                }

                val activeSession = session
                if (activeSession != null && activeTids.isNotEmpty()) {
                    try {
                        activeSession.reportActualWorkDuration(reportDurationNs)
                    } catch (t: RuntimeException) {
                        Log.w(TAG, "reportActualWorkDuration failed; closing session", t)
                        closeQuietly(activeSession)
                        session = null
                        activeTids = IntArray(0)
                        activeTidSet = emptySet()
                    }
                }

                Thread.sleep(preferredRateMs)
            }
        } catch (_: InterruptedException) {
            // Normal shutdown.
        } catch (t: Throwable) {
            Log.w(TAG, "Booster loop stopped unexpectedly", t)
        } finally {
            closeQuietly(session)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun applyThreads(
        hintManager: PerformanceHintManager,
        existing: PerformanceHintManager.Session?,
        nextTids: IntArray,
        desiredTargetNs: Long,
        currentTargetNs: Long
    ): PerformanceHintManager.Session? {
        if (nextTids.isEmpty()) {
            closeQuietly(existing)
            return null
        }

        // Android 14+ supports in-place thread updates without resetting PowerHAL PID controller history.
        if (existing != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                existing.setThreads(nextTids)
                if (abs(desiredTargetNs - currentTargetNs) >= TARGET_CHANGE_TOLERANCE_NS) {
                    existing.updateTargetWorkDuration(desiredTargetNs)
                }
                return existing
            } catch (t: RuntimeException) {
                Log.d(TAG, "setThreads failed, recreating session: ${t.message}")
            }
        }

        closeQuietly(existing)
        return try {
            hintManager.createHintSession(nextTids, desiredTargetNs)
        } catch (t: RuntimeException) {
            Log.w(TAG, "createHintSession failed: ${t.message}")
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun closeQuietly(session: PerformanceHintManager.Session?) {
        if (session == null) return
        try {
            session.close()
        } catch (_: Throwable) {
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun computeReportIntervalMs(hintManager: PerformanceHintManager): Long {
        val preferredNs = try {
            hintManager.preferredUpdateRateNanos
        } catch (_: Throwable) {
            -1L
        }
        if (preferredNs <= 0L) return DEFAULT_REPORT_MS
        return (preferredNs / 1_000_000L).coerceIn(MIN_REPORT_MS, MAX_REPORT_MS)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun readThermalHeadroom(powerManager: PowerManager): Float {
        return try {
            powerManager.getThermalHeadroom(HEADROOM_FORECAST_SEC)
        } catch (_: Throwable) {
            Float.NaN
        }
    }

    private data class FrameSample(val timeMs: Long, val frames: Long)

    internal data class ThreadLoad(val tid: Int, val name: String, val share: Double, val graphicsBonus: Double)

    /**
     * Lightweight /proc thread CPU sampler targeting Wine/game processes belonging to this app UID.
     */
    private class ThreadLoadSampler(private val selfPid: Int, private val selfUid: Int) {
        private val ticksPerSecond = Os.sysconf(OsConstants._SC_CLK_TCK).coerceAtLeast(1L).toDouble()
        private var lastSampleNs = 0L
        private var lastProcTicks = HashMap<Int, Long>()
        private var lastThreadTicks = HashMap<Int, Long>()

        fun sample(preferredGamePid: Int): Map<Int, ThreadLoad> {
            val nowNs = System.nanoTime()
            val elapsedSec = if (lastSampleNs == 0L) 0.0 else (nowNs - lastSampleNs) / 1e9
            lastSampleNs = nowNs

            val currentProcTicks = HashMap<Int, Long>()
            val procEntries = File("/proc").list() ?: return emptyMap()
            for (entry in procEntries) {
                val pid = parsePositiveInt(entry)
                if (pid <= 0 || pid == selfPid) continue
                // Skip other-UID processes before opening /proc/<pid>/stat to avoid EACCES exception churn.
                val procPath = "/proc/$pid"
                val uid = try {
                    Os.stat(procPath).st_uid
                } catch (_: Throwable) {
                    continue
                }
                if (uid != selfUid) continue
                val ticks = readStatCpuTicks("$procPath/stat")
                if (ticks >= 0L) currentProcTicks[pid] = ticks
            }

            if (elapsedSec <= 0.05 || lastProcTicks.isEmpty()) {
                lastProcTicks = currentProcTicks
                return emptyMap()
            }

            // Rank candidate child processes by CPU delta, giving the active window PID first consideration.
            val candidates = ArrayList<Pair<Int, Long>>(8)
            for ((pid, ticks) in currentProcTicks) {
                val prev = lastProcTicks[pid] ?: ticks
                val delta = ticks - prev
                if (delta > 0L || pid == preferredGamePid) {
                    candidates.add(pid to delta)
                }
            }
            lastProcTicks = currentProcTicks

            candidates.sortWith(compareByDescending<Pair<Int, Long>> { it.first == preferredGamePid }
                .thenByDescending { it.second })

            val targetPids = ArrayList<Int>(TOP_PROCESSES)
            for ((pid, _) in candidates) {
                if (targetPids.size >= TOP_PROCESSES) break
                val comm = readShortText("/proc/$pid/comm").lowercase()
                if (comm.isEmpty() || isIgnoredProcess(comm)) continue
                targetPids.add(pid)
            }

            val currentThreadTicks = HashMap<Int, Long>()
            val results = HashMap<Int, ThreadLoad>()
            val maxTicks = elapsedSec * ticksPerSecond

            for (pid in targetPids) {
                val taskEntries = File("/proc/$pid/task").list() ?: continue
                for (tidStr in taskEntries) {
                    val tid = parsePositiveInt(tidStr)
                    if (tid <= 0) continue
                    val ticks = readStatCpuTicks("/proc/$pid/task/$tid/stat")
                    if (ticks < 0L) continue
                    currentThreadTicks[tid] = ticks
                    val prev = lastThreadTicks[tid] ?: continue
                    val delta = ticks - prev
                    if (delta <= 0L) continue
                    val share = (delta / maxTicks).coerceIn(0.0, 1.0)
                    if (share < LEAVE_THRESHOLD) continue
                    val name = readShortText("/proc/$pid/task/$tid/comm")
                    val bonus = if (isGraphicsPipelineThread(name) && share >= GRAPHICS_MIN_SHARE) GRAPHICS_BONUS else 0.0
                    results[tid] = ThreadLoad(tid, name, share, bonus)
                }
            }

            lastThreadTicks = currentThreadTicks
            return results
        }
    }

    companion object {
        private const val TAG = "GamePerfBooster"
        const val EXTRA_ENABLED = "performanceBoost"

        private const val DEFAULT_TARGET_NS = 10_000_000L
        private const val MIN_TARGET_NS = 4_000_000L
        private const val MAX_TARGET_NS = 16_666_666L
        private const val TARGET_CHANGE_TOLERANCE_NS = 500_000L

        private const val DEFAULT_REPORT_MS = 45L
        private const val MIN_REPORT_MS = 30L
        private const val MAX_REPORT_MS = 60L
        private const val PAUSED_SLEEP_MS = 250L
        private const val SCAN_INTERVAL_MS = 900L

        private const val ENTER_THRESHOLD = 0.55
        private const val LEAVE_THRESHOLD = 0.18
        private const val GRAPHICS_MIN_SHARE = 0.28
        private const val GRAPHICS_BONUS = 0.12
        private const val MAX_THREADS = 3
        private const val TOP_PROCESSES = 3

        private const val PACE_WINDOW_SAMPLES = 3
        private const val IDLE_NO_FRAMES_SCANS = 5
        private const val PACE_TOLERANCE = 0.07

        private const val BOOST_GAIN_DEFAULT = 1.45
        private const val BOOST_GAIN_MIN = 1.15
        private const val BOOST_GAIN_MAX = 1.60
        private const val HOLD_BUDGET_RATIO = 0.92

        private const val HEADROOM_POLL_MS = 10_000L
        private const val HEADROOM_FORECAST_SEC = 5
        private const val HEADROOM_RAMP_START = 0.84f
        private const val HEADROOM_CUTOFF = 0.95f
        private const val MAX_SESSION_FAILURES = 3

        // Linux /proc/<pid>/comm is truncated to 15 bytes, so match prefixes for long helper names.
        private val IGNORED_PROCESS_PREFIXES = arrayOf(
            "wineserver", "explorer.exe", "services.exe", "rpcss.exe",
            "plugplay.exe", "svchost.exe", "conhost.exe", "tabtip.exe",
            "winedevice", "steamwebhelper", "steamservice", "steam.exe",
            "pulseaudio", "virgl_test_serv"
        )

        private val GRAPHICS_THREAD_PREFIXES = arrayOf(
            "dxvk-submit", "dxvk-cs", "dxvk-queue", "vkd3d_queue", "vkd3d_swapchain"
        )

        internal fun sanitizeRefreshHz(hz: Float): Double {
            return if (hz.isFinite() && hz in 24f..240f) hz.toDouble() else 60.0
        }

        internal fun computeTargetNs(goalFps: Double): Long {
            val safeFps = goalFps.coerceIn(30.0, 240.0)
            return (1_000_000_000.0 / safeFps).roundToLong().coerceIn(MIN_TARGET_NS, MAX_TARGET_NS)
        }

        private fun computeMeasuredFps(samples: ArrayDeque<FrameSample>): Double {
            if (samples.size < 2) return 0.0
            val first = samples.first()
            val last = samples.last()
            val elapsedMs = last.timeMs - first.timeMs
            if (elapsedMs < 250L) return 0.0
            val deltaFrames = last.frames - first.frames
            if (deltaFrames <= 0L) return 0.0
            return deltaFrames * 1000.0 / elapsedMs
        }

        internal fun isHoldingPace(measuredFps: Double, refreshHz: Double, fpsLimit: Int): Boolean {
            if (measuredFps < 10.0) return false
            if (fpsLimit > 0) {
                val target = min(fpsLimit.toDouble(), refreshHz)
                return abs(measuredFps - target) <= target * PACE_TOLERANCE
            }
            if (refreshHz <= 0.0) return false
            // Full display refresh (e.g. 60/90/120 Hz)
            if (measuredFps >= refreshHz * (1.0 - PACE_TOLERANCE)) return true
            // Half-rate VSync on high-refresh panels (e.g. 60 FPS on 120 Hz, 72 FPS on 144 Hz),
            // without falsely treating CPU-bottlenecked 30/40 FPS on 120 Hz as "holding pace".
            if (refreshHz >= 100.0) {
                val halfRate = refreshHz / 2.0
                if (halfRate >= 50.0 && abs(measuredFps - halfRate) <= halfRate * PACE_TOLERANCE) return true
            }
            return false
        }

        internal fun computeReportWorkNs(
            targetNs: Long,
            measuredFps: Double,
            goalFps: Double,
            holdingPace: Boolean,
            thermalHeadroom: Float
        ): Long {
            if (holdingPace) {
                // Keep session alive inside budget so PowerHAL holds current clocks without sawtooth drops.
                return max(1L, (targetNs * HOLD_BUDGET_RATIO).roundToLong())
            }
            val deficit = if (measuredFps > 1.0 && goalFps > 1.0) {
                ((goalFps - measuredFps) / goalFps).coerceIn(0.0, 1.0)
            } else {
                0.5
            }
            var gain = (BOOST_GAIN_MIN + deficit * (BOOST_GAIN_MAX - BOOST_GAIN_MIN))
                .coerceIn(BOOST_GAIN_MIN, BOOST_GAIN_MAX)

            if (!thermalHeadroom.isNaN() && thermalHeadroom > HEADROOM_RAMP_START) {
                val t = ((thermalHeadroom - HEADROOM_RAMP_START) / (HEADROOM_CUTOFF - HEADROOM_RAMP_START))
                    .coerceIn(0f, 1f)
                gain = gain - (gain - 1.05) * t
            }
            return max(1L, (targetNs * gain).roundToLong())
        }

        internal fun selectThreads(currentBoosted: Set<Int>, loads: Map<Int, ThreadLoad>): IntArray {
            if (loads.isEmpty()) return IntArray(0)
            val eligible = ArrayList<ThreadLoad>(loads.size)
            for (load in loads.values) {
                val threshold = if (load.tid in currentBoosted) LEAVE_THRESHOLD else ENTER_THRESHOLD
                if (load.share + load.graphicsBonus >= threshold) {
                    eligible.add(load)
                }
            }
            if (eligible.isEmpty()) return IntArray(0)
            eligible.sortWith(
                compareByDescending<ThreadLoad> { it.tid in currentBoosted }
                    .thenByDescending { it.share + it.graphicsBonus }
            )
            val count = min(MAX_THREADS, eligible.size)
            return IntArray(count) { eligible[it].tid }
        }

        internal fun isIgnoredProcess(commLower: String): Boolean {
            if (commLower == "steam") return true
            for (prefix in IGNORED_PROCESS_PREFIXES) {
                if (commLower.startsWith(prefix)) return true
            }
            return false
        }

        private fun isGraphicsPipelineThread(comm: String): Boolean {
            if (comm.isEmpty()) return false
            val lower = comm.lowercase()
            for (prefix in GRAPHICS_THREAD_PREFIXES) {
                if (lower.startsWith(prefix)) return true
            }
            return false
        }

        private fun parsePositiveInt(s: String): Int {
            if (s.isEmpty() || s.length > 9) return -1
            var value = 0
            for (i in s.indices) {
                val c = s[i]
                if (c < '0' || c > '9') return -1
                value = value * 10 + (c - '0')
            }
            return value
        }

        private fun readShortText(path: String): String {
            return try {
                File(path).readText().trim()
            } catch (_: Exception) {
                ""
            }
        }

        /**
         * Reads utime + stime (fields 14 and 15 of /proc/.../stat) without regex/split allocations.
         */
        private fun readStatCpuTicks(path: String): Long {
            val line = try {
                File(path).readText()
            } catch (_: Exception) {
                return -1L
            }
            val rparen = line.lastIndexOf(')')
            if (rparen < 0 || rparen + 2 >= line.length) return -1L
            var idx = rparen + 2
            var field = 0 // 0 = state (field 3), 11 = utime (field 14), 12 = stime (field 15)
            var utime = -1L
            var stime = -1L
            val len = line.length
            while (idx < len && field <= 12) {
                while (idx < len && line[idx] == ' ') idx++
                val start = idx
                while (idx < len && line[idx] != ' ' && line[idx] != '\n') idx++
                if (field == 11) {
                    utime = parseLongSlice(line, start, idx)
                } else if (field == 12) {
                    stime = parseLongSlice(line, start, idx)
                    break
                }
                field++
            }
            return if (utime >= 0L && stime >= 0L) utime + stime else -1L
        }

        private fun parseLongSlice(s: String, start: Int, end: Int): Long {
            if (start >= end) return -1L
            var value = 0L
            for (i in start until end) {
                val c = s[i]
                if (c < '0' || c > '9') return -1L
                value = value * 10L + (c - '0')
            }
            return value
        }
    }
}
