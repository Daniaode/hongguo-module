package com.hmodule.hooks

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import com.hmodule.LogUtil
import com.hmodule.MainHook

/**
 * 「打开后不自动播放」——冷启动后保持暂停，用户首次有效播放点击才恢复。
 *
 * 移植自上游 1.0.8 的 StartupPlaybackBlock，做了两点简化：
 * 1. 不依赖 DexKit 探测短剧播放器类名，改为 hook TTVideoEngine.setVideoEngineCallback
 *    在运行时捕获回调对象，再反射取 pause()；
 * 2. 不做首帧 DrawGuard 复杂时序，改为「首帧回调后立刻 pause + 静音」，同样能达到
 *    “打开不自动播放”的效果，副作用是在首帧前可能有极短一帧画面。
 *
 * 与上游一致的核心保证：临时静音只在本功能开启时生效；用户点击播放后立即恢复音量与播放。
 */
internal object StartupPlaybackGate {
    private val main = Handler(Looper.getMainLooper())
    private val players = Collections.synchronizedMap(WeakHashMap<Any, Player>())
    private val muted = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())
    private val writingMute = ThreadLocal<Boolean>()

    @Volatile private var released = true
    @Volatile private var armed = false
    /**
     * 一次性闸门：只处理「打开 APP 后默认界面」这一次暂停。
     * 用户点击/离开前台后置 true，之后进入剧集页、切页、新视频都不再暂停
     * （用户实测反馈：进剧集播放也会被暂停，属于过度布防）。
     */
    @Volatile private var consumed = false

    private class Player(val owner: WeakReference<Any>, val pause: Method)

    internal fun holding(): Boolean =
        Hooks.gMasterOn && Hooks.gAutoPlayOff && armed && !released && !consumed

    /** 冷启动时布防；已经解除过则忽略（不再重新布防）。 */
    internal fun arm() {
        if (consumed) return
        released = false
        armed = true
        main.post { applyHold("arm") }
    }

    /** 用户主动播放后解除（对应上游 releaseForManualPlayback）。 */
    internal fun release(reason: String) {
        if (!armed) return
        released = true
        consumed = true
        restoreAudio()
        try { StartupPauseOverlay.hide() } catch (_: Throwable) {}
        LogUtil.info("启动暂停已解除 | reason=$reason")
    }

    internal fun disarm() {
        armed = false
        released = true
        // 离开过前台，说明启动阶段已结束，此后不再拦截播放
        consumed = true
        restoreAudio()
    }

    /** 当前是否应保持暂停；供 UI/其他 hook 查询。 */
    internal fun shouldHold(): Boolean = holding()

    private fun call(obj: Any, name: String): Any? = runCatching {
        obj.javaClass.getMethod(name).invoke(obj)
    }.getOrNull()

    private fun writeMute(engine: Any, value: Boolean) {
        val prev = writingMute.get()
        try {
            writingMute.set(true)
            val m = engine.javaClass.getMethod("setIsMute", java.lang.Boolean.TYPE)
            m.invoke(engine, value)
        } catch (_: Throwable) {
        } finally {
            writingMute.set(prev)
        }
    }

    private fun muteEngine(engine: Any) {
        synchronized(muted) {
            if (muted[engine] == true) return
            writeMute(engine, true)
            muted[engine] = true
        }
    }

    private fun restoreAudio(only: Any? = null) {
        synchronized(muted) {
            val targets = if (only != null) listOf(only) else muted.keys.toList()
            for (t in targets) {
                if (muted.remove(t) != null) writeMute(t, false)
            }
        }
    }

    /** 首帧回调未触发时的兜底：延迟后暂停一次，避免持续播放。 */
    private fun scheduleFallbackPause(engine: Any) {
        main.postDelayed({
            runCatching {
                if (!holding()) return@postDelayed
                val entry = synchronized(players) { players[engine] } ?: return@postDelayed
                val owner = entry.owner.get() ?: return@postDelayed
                muteEngine(engine)
                entry.pause.invoke(owner)
                LogUtil.incr("startupFallbackPaused")
            }
        }, 900L)
    }

    /** 立即按当前状态对已知播放器施加暂停 + 静音。 */
    private fun applyHold(reason: String) {
        if (!holding()) {
            restoreAudio()
            return
        }
        synchronized(players) {
            for (entry in players.values.toList()) {
                val owner = entry.owner.get() ?: continue
                runCatching { entry.pause.invoke(owner) }.onSuccess {
                    LogUtil.incr("startupPauseApplied")
                }
            }
        }
        val engines = synchronized(players) { players.keys.toList() }
        for (e in engines) muteEngine(e)
        LogUtil.info("启动暂停已施加 | reason=$reason | players=${engines.size}")
    }

    /**
     * 安装。失败不抛异常，只记录日志——本功能不应影响模块其余部分。
     */
    fun install(module: MainHook, loader: ClassLoader) {
        runCatching {
            val engineClass = Class.forName("com.ss.ttvideoengine.TTVideoEngine", false, loader)
            val callbackClass = Class.forName("com.ss.ttvideoengine.VideoEngineCallback", false, loader)

            // 1) 捕获回调对象 → 拿到 pause()
            runCatching {
                val setter = engineClass.getDeclaredMethod("setVideoEngineCallback", callbackClass)
                module.hook(setter).setId("startupPlaybackOwnership")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        val engine = chain.thisObject
                        val owner = chain.getArg(0)
                        if (engine != null && owner != null && callbackClass.isInstance(owner)) {
                            runCatching {
                                val pause = owner.javaClass.getMethod("pause").apply {
                                    require(returnType == Void.TYPE)
                                }
                                players[engine] = Player(WeakReference(owner), pause)
                                if (holding()) {
                                    muteEngine(engine)
                                    runCatching { pause.invoke(owner) }
                                }
                            }
                        }
                        result
                    })
            }.onFailure { LogUtil.warn("启动暂停：回调捕获不可用 (${it.message})") }

            // 2) 放行引擎播放，但不让它停在「加载中」：
            //    先让它启动并渲染首帧，再在首帧回调里暂停（见第 5 步）。
            //    完全拦截 play() 会让引擎不启动，界面显示黑屏+转圈，故改为放行。
            runCatching {
                val play = engineClass.getDeclaredMethod("play")
                module.hook(play).setId("startupPlaybackPlayPass")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(XposedInterface.Hooker { chain ->
                        val engine = chain.thisObject
                        val result = chain.proceed()
                        if (engine != null && holding()) {
                            // 静音，并安排一次兜底暂停，避免个别机型首帧回调不触发时持续播放。
                            muteEngine(engine)
                            scheduleFallbackPause(engine)
                            LogUtil.incr("startupEnginePlayPassed")
                        }
                        result
                    })
            }

            // 3) 放行原生 resume（同 play：拦截会造成加载圈）
            runCatching {
                val resume = engineClass.getDeclaredMethod("resume")
                module.hook(resume).setId("startupPlaybackResumePass")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(XposedInterface.Hooker { chain ->
                        val engine = chain.thisObject
                        val result = chain.proceed()
                        if (engine != null && holding()) {
                            muteEngine(engine)
                            scheduleFallbackPause(engine)
                            LogUtil.incr("startupEngineResumePassed")
                        }
                        result
                    })
            }

            // 4) 静音开关守卫：holding 期间强制静音
            runCatching {
                val mute = engineClass.getDeclaredMethod("setIsMute", java.lang.Boolean.TYPE)
                module.hook(mute).setId("startupPlaybackMuteGuard")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(XposedInterface.Hooker { chain ->
                        if (writingMute.get() == true) return@Hooker chain.proceed()
                        val engine = chain.thisObject ?: return@Hooker chain.proceed()
                        if (holding()) {
                            val args = chain.args.toTypedArray()
                            args[0] = true
                            muted[engine] = true
                            return@Hooker chain.proceed(args)
                        }
                        chain.proceed()
                    })
            }

            // 5) 播放器回调：首帧/准备完成后立即暂停
            // 只在首帧级回调暂停：之前含 onPrepare/onPrepared，那会在渲染前暂停，
            // 画面仍是黑的只剩转圈。改为等首帧真正出来后暂停，可看到画面与暂停图标。
            val callbackNames = listOf("onRenderStart", "onVideoSecondFrame")
            for (name in callbackNames) {
                runCatching {
                    val m = findCallbackMethod(callbackClass, engineClass, name) ?: return@runCatching
                    module.hook(m).setId("startupPlayback_$name")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(XposedInterface.Hooker { chain ->
                            val result = chain.proceed()
                            val engine = chain.getArg(0)
                            val owner = chain.thisObject
                            if (engine != null && owner != null && holding()) {
                                runCatching {
                                    val entry = players[engine]
                                    if (entry == null || entry.owner.get() !== owner) {
                                        val pause = owner.javaClass.getMethod("pause")
                                        players[engine] = Player(WeakReference(owner), pause)
                                    }
                                    muteEngine(engine)
                                    players[engine]?.pause?.invoke(owner)
                                    LogUtil.incr("startupPausedOnCallback")
                                }
                            }
                            result
                        })
                }
            }

            // 6) 用户点击 → 解除
            runCatching {
                val dispatch = Activity::class.java.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java)
                module.hook(dispatch).setId("startupPlaybackTouch")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(XposedInterface.Hooker { chain ->
                        val activity = chain.thisObject as? Activity
                        val event = chain.getArg(0) as? MotionEvent
                        if (activity != null && event != null && holding() && activity === Hooks.gCurrentActivity) {
                            if (event.actionMasked == MotionEvent.ACTION_DOWN && !Hooks.isRightControlTouch(event)) {
                                release("用户点击播放")
                            }
                        }
                        chain.proceed()
                    })
            }

            LogUtil.info("  ✓ 打开后不自动播放（简化实现，enabled=${Hooks.gAutoPlayOff}）")
        }.onFailure { LogUtil.warn("启动暂停安装失败: ${it.message}") }
    }

    /** 在回调类里找接收 (engine) 或 (engine,int) 的方法，兼容不同混淆版本。 */
    private fun findCallbackMethod(callback: Class<*>, engine: Class<*>, name: String): Method? {
        var c: Class<*>? = callback
        while (c != null) {
            val hit = c.declaredMethods.firstOrNull { m ->
                m.name == name && !Modifier.isStatic(m.modifiers) &&
                    (m.parameterTypes.contentEquals(arrayOf(engine)) ||
                        m.parameterTypes.contentEquals(arrayOf(engine, Integer.TYPE)))
            }
            if (hit != null) return hit.apply { isAccessible = true }
            c = c.superclass
        }
        // 兜底：按名字找任意单参方法
        var c2: Class<*>? = callback
        while (c2 != null) {
            val hit = c2.declaredMethods.firstOrNull { it.name == name && it.parameterCount == 1 }
            if (hit != null) return hit.apply { isAccessible = true }
            c2 = c2.superclass
        }
        return null
    }

    /** 页面切换 / 新视频时重新布防；由 Hooks 在合适时机调用。 */
    internal fun onNewVideo() {
        if (Hooks.gMasterOn && Hooks.gAutoPlayOff) {
            arm()
            main.postDelayed({ applyHold("newVideo") }, 150)
        }
    }

    internal fun onUiStopped() {
        disarm()
    }
}
