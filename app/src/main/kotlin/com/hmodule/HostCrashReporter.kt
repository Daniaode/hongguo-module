package com.hmodule

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 宿主（红果）Java/Kotlin 未捕获异常记录。
 *
 * 移植自上游 1.0.8，按用户要求加开关：只有 [enabled] 为 true 时才读写日志。
 * 记录后**继续原异常处理链**，不吞异常、不改变宿主自身崩溃行为。
 */
internal object HostCrashReporter {
    /** 由 reloadPreferences 同步；默认关闭。 */
    @Volatile internal var enabled = false

    private val hooked = HashSet<String>()
    private val captured = ConcurrentHashMap.newKeySet<Int>()
    private val capturing = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "HM-CrashWriter").apply { isDaemon = true }
    }
    @Volatile private var pkg = ""
    @Volatile private var process = ""
    @Volatile private var context: Context? = null
    @Volatile private var lastError: Throwable? = null
    private var current = WeakReference<Activity>(null)
    private var fallbackInstalled = false
    private val main by lazy { Handler(Looper.getMainLooper()) }

    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: android.os.Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityResumed(activity: Activity) { if (enabled) current = WeakReference(activity) }
        override fun onActivityPaused(activity: Activity) { if (current.get() === activity) current.clear() }
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, state: android.os.Bundle) {}
        override fun onActivityDestroyed(activity: Activity) { if (current.get() === activity) current.clear() }
    }

    private fun directories(): List<File> {
        val external = runCatching { context?.externalMediaDirs?.firstOrNull() }.getOrNull()
        val priv = runCatching { context?.filesDir?.let { File(it, "HMlogs/crash") } }.getOrNull()
        return listOfNotNull(
            external?.let { File(it, "HMlogs/crash") }
                ?: File("/storage/emulated/0/Android/media/$pkg/HMlogs/crash"),
            priv,
        )
    }

    private fun bind(app: Application) {
        if (context === app.applicationContext || context === app) return
        context = app.applicationContext ?: app
        runCatching { app.registerActivityLifecycleCallbacks(lifecycle) }
    }

    /** 写入一条崩溃记录；返回落盘路径（失败为 null）。 */
    internal fun capture(thread: Thread, error: Throwable): String? {
        if (!enabled || pkg.isEmpty() || lastError === error || !capturing.compareAndSet(false, true)) return null
        lastError = error
        return try {
            val version = runCatching { context?.packageManager?.getPackageInfo(pkg, 0) }.getOrNull()
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
            val header = buildString {
                appendLine("HM 宿主异常记录")
                appendLine("时间=$time")
                appendLine("宿主=$pkg | 版本=${version?.versionName ?: "未知"}(${version?.longVersionCode ?: -1})")
                appendLine("进程=$process | 线程=${thread.name} | pid=${Process.myPid()}")
                appendLine("模块=${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE})")
                appendLine("系统=Android ${Build.VERSION.RELEASE} | SDK=${Build.VERSION.SDK_INT}")
                appendLine("设备=${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("────────────────────────")
            }
            val body = header + error.toString() + "\n\n" + error.stackTraceToString()
            val name = "crash-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date())}-${Process.myPid()}.log"
            var saved: String? = null
            for (dir in directories()) {
                runCatching {
                    dir.mkdirs()
                    val file = File(dir, name)
                    file.writeText(body)
                    saved = file.absolutePath
                }
                if (saved != null) break
            }
            if (saved != null) LogUtil.warn("宿主异常已记录: $saved")
            saved
        } catch (t: Throwable) {
            LogUtil.warn("宿主异常记录失败: ${t.message}")
            null
        } finally {
            capturing.set(false)
        }
    }

    private fun record(thread: Thread, error: Throwable) {
        if (!enabled) return
        if (!captured.add(System.identityHashCode(error))) return
        val path = capture(thread, error)
        if (path != null) markPending(path)
    }

    fun install(module: MainHook, targetPackage: String, processName: String) {
        if (targetPackage !in setOf("com.phoenix.read", "com.phoenix.read.oversea.gp")) return
        pkg = targetPackage
        process = processName

        fun hook(type: Class<*>, name: String, vararg params: Class<*>,
                 action: (XposedInterface.Chain) -> Any?): Boolean {
            val id = "crash_${type.name}_${name}_${params.size}"
            if (id in hooked) return true
            return runCatching {
                module.hook(type.getDeclaredMethod(name, *params)).setId(id)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(XposedInterface.Hooker { action(it) })
                hooked.add(id)
                true
            }.getOrDefault(false)
        }

        val dispatch = hook(Thread::class.java, "dispatchUncaughtException", Throwable::class.java) { chain ->
            val thread = chain.thisObject as? Thread
            val error = chain.getArg(0) as? Throwable
            if (thread != null && error != null) record(thread, error)
            chain.proceed()
        }
        if (!dispatch && !fallbackInstalled) {
            runCatching {
                hook(Thread::class.java, "setDefaultUncaughtExceptionHandler",
                    Thread.UncaughtExceptionHandler::class.java) { chain ->
                    val handler = chain.getArg(0) as? Thread.UncaughtExceptionHandler
                    val args = chain.args.toTypedArray()
                    args[0] = if (handler is ForwardingHandler) handler else ForwardingHandler(handler)
                    chain.proceed(args)
                }
                val handler = Thread.getDefaultUncaughtExceptionHandler()
                if (handler !is ForwardingHandler) Thread.setDefaultUncaughtExceptionHandler(ForwardingHandler(handler))
                fallbackInstalled = true
            }
        }
        hook(Application::class.java, "attach", Context::class.java) { chain ->
            val result = chain.proceed()
            runCatching { (chain.thisObject as? Application)?.let { bind(it) } }
            result
        }
        hook(Instrumentation::class.java, "callApplicationOnCreate", Application::class.java) { chain ->
            runCatching { (chain.getArg(0) as? Application)?.let { bind(it) } }
            chain.proceed()
        }
        runCatching {
            (Class.forName("android.app.ActivityThread").getDeclaredMethod("currentApplication")
                .invoke(null) as? Application)?.let { bind(it) }
        }
        LogUtil.info("  ✓ 宿主崩溃记录（开关=${enabled}）")
    }

    private class ForwardingHandler(private val delegate: Thread.UncaughtExceptionHandler?) :
        Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            record(t, e)
            delegate?.uncaughtException(t, e)
        }
    }

    // ── 下次启动提醒 ──
    private fun markPending(path: String) {
        runCatching {
            directories().forEach { dir ->
                runCatching {
                    dir.mkdirs()
                    File(dir, ".pending").writeText(path)
                }
            }
        }
    }

    /** 主进程启动时调用：有未提示的崩溃记录则提示一次并清除标记。 */
    internal fun showPendingOnStartup(activity: Activity) {
        if (!enabled) return
        runCatching {
            val marker = directories().map { File(it, ".pending") }.firstOrNull { it.isFile } ?: return
            val path = marker.readText().trim()
            directories().forEach { File(it, ".pending").delete() }
            if (path.isEmpty()) return
            main.post {
                runCatching {
                    android.widget.Toast.makeText(activity.applicationContext,
                        "上次红果发生过异常，日志已保存：\n$path", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            LogUtil.info("启动提醒：上次宿主异常日志 $path")
        }
    }
}
