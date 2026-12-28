package com.micov.wxxyshall.diagnostics

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.ViewTreeObserver
import com.micov.wxxyshall.domain.SchoolException
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

/** Opt-in, app-private, bounded diagnostics. No tokens, account/room/order IDs or HTTP bodies. */
object Diagnostics {
    private const val SAMPLE_INTERVAL_MS = 30_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fileMutex = Mutex()
    private val commands = Channel<Command>(512)
    private val dropped = AtomicLong()
    private val enabledState = MutableStateFlow(false)
    val enabled = enabledState.asStateFlow()
    private val dataRecordingState = MutableStateFlow(false)
    val dataRecordingEnabled = dataRecordingState.asStateFlow()
    private val errorState = MutableStateFlow<String?>(null)
    val storageError = errorState.asStateFlow()
    @Volatile private var app: Application? = null
    @Volatile private var dataExporter: (suspend () -> Map<String, ByteArray>)? = null
    private var startedAt = 0L
    private var resumed = WeakReference<Activity>(null)
    private var frameThread: HandlerThread? = null
    @Volatile private var monitor: FrameMonitor? = null
    private var sampleJob: Job? = null
    @Volatile private var frameSnapshot: Map<String, Any?> = emptyMap()
    @Volatile private var currentScreen = "unknown"

    private sealed interface Command {
        data class Event(val json: String) : Command

        data class Flush(val done: CompletableDeferred<Unit>) : Command

        data class Clear(val done: CompletableDeferred<Unit>) : Command
    }

    fun registerDataExporter(exporter: suspend () -> Map<String, ByteArray>) {
        dataExporter = exporter
    }

    fun initialize(application: Application) {
        if (app != null) return
        app = application
        startedAt = SystemClock.elapsedRealtime()
        enabledState.value = prefs().getBoolean("enabled", false)
        dataRecordingState.value = prefs().getBoolean("data_recording_enabled", false)
        scope.launch {
            for (command in commands) {
                when (command) {
                    is Command.Event ->
                        try {
                            fileMutex.withLock { append(command.json) }
                        } catch (_: Exception) {
                            errorState.value = "诊断日志写入失败，请检查存储空间"
                        }
                    is Command.Flush -> command.done.complete(Unit)
                    is Command.Clear -> {
                        try {
                            fileMutex.withLock {
                                logDirectory().listFiles()?.forEach { check(it.delete()) }
                                File(checkNotNull(app).cacheDir, "exports")
                                    .listFiles()
                                    ?.filter { it.name.startsWith("diagnostics-") }
                                    ?.forEach { check(it.delete()) }
                            }
                            dropped.set(0)
                            errorState.value = null
                            command.done.complete(Unit)
                        } catch (error: Exception) {
                            command.done.completeExceptionally(error)
                        }
                    }
                }
            }
        }
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, state: Bundle?) {
                    val createdAt = SystemClock.elapsedRealtime()
                    event("activity.created", mapOf("operation" to activity.javaClass.simpleName))
                    if (enabledState.value) {
                        val view = activity.window.decorView
                        val listener =
                            object : ViewTreeObserver.OnDrawListener {
                                private var seen = false

                                override fun onDraw() {
                                    if (seen) return
                                    seen = true
                                    val now = SystemClock.elapsedRealtime()
                                    event(
                                        "ui.first_draw",
                                        mapOf(
                                            "since_activity_create_ms" to (now - createdAt),
                                            "since_app_init_ms" to (now - startedAt),
                                        ),
                                    )
                                    view.post {
                                        if (view.viewTreeObserver.isAlive)
                                            view.viewTreeObserver.removeOnDrawListener(this)
                                    }
                                }
                            }
                        view.viewTreeObserver.addOnDrawListener(listener)
                    }
                }

                override fun onActivityResumed(activity: Activity) {
                    resumed = WeakReference(activity)
                    if (enabledState.value) startMonitoring(activity)
                }

                override fun onActivityPaused(activity: Activity) {
                    if (resumed.get() === activity) {
                        stopMonitoring()
                        resumed.clear()
                    }
                }

                override fun onActivityStarted(activity: Activity) {}

                override fun onActivityStopped(activity: Activity) {}

                override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}

                override fun onActivityDestroyed(activity: Activity) {}
            }
        )
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (enabledState.value) {
                    event("app.uncaught", diagnosticErrorFields(error))
                    runBlocking { withTimeoutOrNull(300) { flush() } }
                }
            } finally {
                if (previous != null) previous.uncaughtException(thread, error)
                else android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
        event("app.started", mapOf("enabled" to true))
    }

    private fun prefs() =
        checkNotNull(app).getSharedPreferences("diagnostics", Context.MODE_PRIVATE)

    private fun logDirectory() = File(checkNotNull(app).filesDir, "diagnostics").apply { mkdirs() }

    /** UI thread only, so activity/window listener ownership remains deterministic. */
    fun setEnabled(value: Boolean) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (enabledState.value == value) return
        if (!value) {
            stopMonitoring()
            event("diagnostics.disabled")
        }
        prefs().edit().putBoolean("enabled", value).apply()
        enabledState.value = value
        if (value) {
            event(
                "diagnostics.enabled",
                mapOf(
                    "sample_interval_seconds" to 30,
                    "data_recording" to dataRecordingState.value,
                ),
            )
            resumed.get()?.let(::startMonitoring)
        }
    }

    fun setDataRecordingEnabled(value: Boolean) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (dataRecordingState.value == value) return
        prefs().edit().putBoolean("data_recording_enabled", value).apply()
        dataRecordingState.value = value
        if (value && !enabledState.value) {
            setEnabled(true)
        }
        event("diagnostics.data_recording", mapOf("data_recording" to value))
    }

    fun screen(name: String) {
        val next = name.substringBefore('?').take(80)
        if (next != currentScreen) {
            emitWindowFrames(currentScreen)
            currentScreen = next
        }
        event("ui.screen", mapOf("screen" to currentScreen))
    }

    private fun emitWindowFrames(screenName: String) {
        val snap = monitor?.snapshotAndReset() ?: return
        val frameCount = (snap["frames"] as? Number)?.toLong() ?: 0L
        if (frameCount > 0L) {
            frameSnapshot = snap
            event("performance.frames", snap + ("screen" to screenName))
        }
    }

    fun event(name: String, fields: Map<String, Any?> = emptyMap()) {
        if (!enabledState.value || app == null) return
        if (!name.matches(Regex("[a-z][a-z0-9_.]{0,63}"))) return
        val json =
            buildJsonObject {
                    put("time_ms", System.currentTimeMillis())
                    put("elapsed_ms", SystemClock.elapsedRealtime() - startedAt)
                    put("event", name)
                    put("fields", diagnosticFields(fields))
                }
                .toString()
        if (commands.trySend(Command.Event(json)).isFailure) dropped.incrementAndGet()
    }

    fun dataEvent(name: String, fields: Map<String, Any?>) {
        if (!enabledState.value || !dataRecordingState.value) return
        event(name, fields)
    }

    suspend fun <T> trace(operation: String, block: suspend () -> T): T {
        if (!enabledState.value) return block()
        val start = SystemClock.elapsedRealtime()
        try {
            return block().also {
                event(
                    "operation.finished",
                    mapOf(
                        "operation" to operation,
                        "duration_ms" to SystemClock.elapsedRealtime() - start,
                        "outcome" to "success",
                    ),
                )
            }
        } catch (error: CancellationException) {
            event(
                "operation.finished",
                mapOf(
                    "operation" to operation,
                    "duration_ms" to SystemClock.elapsedRealtime() - start,
                    "outcome" to "cancelled",
                ),
            )
            throw error
        } catch (error: Exception) {
            event(
                "operation.failed",
                diagnosticErrorFields(error) +
                    mapOf(
                        "operation" to operation,
                        "duration_ms" to SystemClock.elapsedRealtime() - start,
                        "error_kind" to (error as? SchoolException)?.kind?.name,
                    ),
            )
            throw error
        }
    }

    private fun append(json: String) {
        DiagnosticLogFiles(logDirectory()).append(json)
    }

    private fun startMonitoring(activity: Activity) {
        stopMonitoring()
        if (!enabledState.value) return
        val thread = HandlerThread("wxxyshall-diagnostics-frames").apply { start() }
        frameThread = thread
        try {
            monitor = FrameMonitor(activity.window, Handler(thread.looper))
        } catch (error: Exception) {
            event("performance.unavailable", diagnosticErrorFields(error))
            thread.quitSafely()
            frameThread = null
        }
        event("activity.resumed", mapOf("operation" to activity.javaClass.simpleName))
        sampleJob =
            scope.launch {
                var cpu = android.os.Process.getElapsedCpuTime()
                var wall = SystemClock.elapsedRealtime()
                while (isActive) {
                    try {
                        val runtime = Runtime.getRuntime()
                        val nextCpu = android.os.Process.getElapsedCpuTime()
                        val nextWall = SystemClock.elapsedRealtime()
                        val battery =
                            checkNotNull(app)
                                .registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                        val charging =
                            (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
                        event(
                            "performance.sample",
                            mapOf(
                                "heap_used_bytes" to runtime.totalMemory() - runtime.freeMemory(),
                                "heap_max_bytes" to runtime.maxMemory(),
                                "native_heap_bytes" to Debug.getNativeHeapAllocatedSize(),
                                "pss_kb" to Debug.getPss(),
                                "cpu_percent" to
                                    if (nextWall > wall) (nextCpu - cpu) * 100.0 / (nextWall - wall)
                                    else 0.0,
                                "battery_percent" to
                                    if (scale > 0 && level >= 0) level * 100 / scale else null,
                                "charging" to charging,
                                "screen" to currentScreen,
                                "queue_dropped" to dropped.get(),
                            ),
                        )
                        emitWindowFrames(currentScreen)
                        cpu = nextCpu
                        wall = nextWall
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        event("performance.unavailable", diagnosticErrorFields(error))
                    }
                    delay(SAMPLE_INTERVAL_MS)
                }
            }
    }

    private fun stopMonitoring() {
        sampleJob?.cancel()
        sampleJob = null
        monitor?.let {
            emitWindowFrames(currentScreen)
            runCatching { it.close() }
        }
        monitor = null
        frameThread?.quitSafely()
        frameThread = null
    }

    private suspend fun flush() {
        val done = CompletableDeferred<Unit>()
        commands.send(Command.Flush(done))
        done.await()
    }

    suspend fun exportAnalytics(): ByteArray =
        withContext(Dispatchers.IO) {
            check(dataRecordingState.value) { "Readings and forecast data recording is disabled" }
            flush()
            val application = checkNotNull(app)
            val artifacts = checkNotNull(dataExporter) { "Analytics exporter is unavailable" }.invoke()
            val info = application.packageManager.getPackageInfo(application.packageName, 0)
            AnalyticsBundle.build(
                artifacts = artifacts,
                appVersion = info.versionName.orEmpty().ifBlank { "unknown" },
                packageName = application.packageName,
            )
        }

    suspend fun clear() {
        val done = CompletableDeferred<Unit>()
        commands.send(Command.Clear(done))
        done.await()
        frameSnapshot = emptyMap()
        event("diagnostics.cleared")
    }

    suspend fun export(): File =
        withContext(Dispatchers.IO) {
            flush()
            val application = checkNotNull(app)
            val directory = File(application.cacheDir, "exports").apply { mkdirs() }
            directory
                .listFiles()
                ?.filter { it.name.startsWith("diagnostics-") }
                ?.sortedByDescending { it.lastModified() }
                ?.forEachIndexed { index, old ->
                    if (
                        index >= 2 || System.currentTimeMillis() - old.lastModified() > 86_400_000L
                    ) {
                        check(old.delete()) { "Cannot remove old diagnostic export" }
                    }
                }
            val extraArtifacts =
                if (dataRecordingState.value) {
                    runCatching { dataExporter?.invoke().orEmpty() }.getOrDefault(emptyMap())
                } else {
                    emptyMap()
                }
            val file = File.createTempFile("diagnostics-", ".zip", directory)
            try {
                fileMutex.withLock {
                    ZipOutputStream(file.outputStream()).use { zip ->
                        val info =
                            application.packageManager.getPackageInfo(application.packageName, 0)
                        val metadata = buildJsonObject {
                            put("format_version", 2)
                            put("exported_at_ms", System.currentTimeMillis())
                            put("app_version", info.versionName)
                            put("package", application.packageName)
                            put("android_api", Build.VERSION.SDK_INT)
                            put("manufacturer", Build.MANUFACTURER)
                            put("model", Build.MODEL)
                            put("diagnostics_enabled", enabledState.value)
                            put("data_recording_enabled", dataRecordingState.value)
                            put("queue_dropped", dropped.get())
                            put("storage_error", errorState.value)
                            put(
                                "frame_stats_last_foreground",
                                diagnosticFields(monitor?.snapshot() ?: frameSnapshot),
                            )
                            put(
                                "privacy",
                                if (dataRecordingState.value) {
                                    "Anonymized reading series and forecast backtests included by user opt-in. No credentials, account/room/order identifiers, HTTP bodies or URL queries."
                                } else {
                                    "No credentials, account/room/order identifiers, HTTP bodies or URL queries are collected."
                                },
                            )
                        }
                        zip.putNextEntry(ZipEntry("summary.json"))
                        zip.write(metadata.toString().toByteArray())
                        zip.closeEntry()
                        logDirectory()
                            .listFiles()
                            ?.filter { it.extension == "jsonl" }
                            ?.sortedBy { it.name }
                            ?.forEach { log ->
                                zip.putNextEntry(ZipEntry(log.name))
                                log.inputStream().use { it.copyTo(zip) }
                                zip.closeEntry()
                            }
                        extraArtifacts.forEach { (entryName, bytes) ->
                            zip.putNextEntry(ZipEntry(entryName))
                            zip.write(bytes)
                            zip.closeEntry()
                        }
                        zip.putNextEntry(ZipEntry("README.txt"))
                        zip.write(
                            ("wxxyshall Android diagnostics\n" +
                                    "Logs rotate at 4 x 1 MiB and never upload automatically. Times use device wall clock plus monotonic elapsed time.\n" +
                                    "Frame over-budget counts and histogram p95 bounds are estimates, not official benchmark/jank scores. CPU is per-core equivalent and can exceed 100%.\n" +
                                    "Battery level is environmental context, not attributed app energy consumption.\n" +
                                    "Exception messages are intentionally omitted; stacks contain symbols only.\n" +
                                    (if (extraArtifacts.isNotEmpty()) {
                                        "Opt-in data recording is enabled: forecast_evaluation.json and readings_dataset.csv contain anonymized reading series and walk-forward forecast accuracy metrics.\n"
                                    } else {
                                        ""
                                    }) +
                                    "Please describe your test duration, screens/actions, network conditions, notification/background behavior and perceived problems when sharing.\n")
                                .toByteArray()
                        )
                        zip.closeEntry()
                    }
                }
                file
            } catch (error: Exception) {
                file.delete()
                throw error
            }
        }
}
