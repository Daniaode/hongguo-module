package com.hmodule.hooks

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import com.hmodule.LogUtil

/**
 * 「打开后不自动播放」的视觉层。
 *
 * 为什么需要它：如果直接拦断 TTVideoEngine.play()，引擎不会启动，红果界面会停在
 * 自己的「加载中」转圈状态，看起来像卡死；放行播放又会在用户点击前就播起来。
 *
 * 上游的做法是让引擎正常准备、渲染首帧后暂停，此时红果自身会显示暂停态。个别机型/
 * 版本首帧回调不触发时，界面只剩转圈。本层负责在「保持暂停」期间把一个明显的暂停
 * 图标盖在播放器上，用户点击后立刻移除并放行播放——外观与原生暂停一致。
 */
internal object StartupPauseOverlay {
    private val main = Handler(Looper.getMainLooper())
    private var overlay: View? = null
    private var attachedTo: ViewGroup? = null
    private val tag = Any()

    /** 在 [root] 上显示暂停图标；重复调用安全。 */
    fun show(activity: Activity?, root: View?) {
        if (root == null) return
        main.post {
            try {
                if (!StartupPlaybackGate.holding()) { hide(); return@post }
                val parent = findOverlayParent(root) ?: return@post
                val existing = overlay
                if (existing != null && attachedTo === parent && existing.parent === parent) {
                    existing.visibility = View.VISIBLE
                    return@post
                }
                hideNow()
                val icon = build(activity ?: parent.context as? Activity)
                parent.addView(icon, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ).apply { gravity = Gravity.CENTER })
                overlay = icon
                attachedTo = parent
                LogUtil.incr("pauseOverlayShown")
            } catch (_: Throwable) {}
        }
    }

    /** 移除图标（解除暂停、或页面切换时调用）。 */
    fun hide() {
        main.post { hideNow() }
    }

    private fun hideNow() {
        try {
            val v = overlay ?: return
            (v.parent as? ViewGroup)?.removeView(v)
        } catch (_: Throwable) {}
        overlay = null
        attachedTo = null
    }

    /** 选择承载图标的容器：优先 holder 根视图，其次 Activity 内容区。 */
    private fun findOverlayParent(root: View): ViewGroup? {
        if (root is FrameLayout) return root
        (root as? ViewGroup)?.let { g ->
            if (g is FrameLayout) return g
            // 找根视图里面积最大的 FrameLayout 作为舞台
            var best: FrameLayout? = null
            var bestArea = 0
            fun walk(v: View) {
                if (v is FrameLayout) {
                    val a = v.width * v.height
                    if (a > bestArea) { bestArea = a; best = v }
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(g)
            best?.let { return it }
            return g
        }
        return null
    }

    private fun build(activity: Activity?): View {
        val ctx = activity ?: return View(null)
        val size = (ctx.resources.displayMetrics.density * 76).toInt()
        // 不透明黑底盖住红果自身的「加载中」转圈，只露出我们的暂停图标，
        // 外观与原生暂停一致（用户实测反馈：转圈叠在图标上很怪）。
        // 容器透明：标题、右侧互动栏等原生 UI 保持可见；
        // 只在正中放一个不透明黑圆盘盖掉红果自己的「加载中」转圈。
        val container = FrameLayout(ctx).apply {
            tag = this@StartupPauseOverlay.tag
            isClickable = false
            setBackgroundColor(Color.TRANSPARENT)
        }
        val disc = View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF000000.toInt())
            }
        }
        container.addView(disc, FrameLayout.LayoutParams(size, size).apply { gravity = Gravity.CENTER })

        // 三角播放键：与红果自身的播放按钮一致（用户要求）。
        // 用 Path 画，不依赖任何资源 id，也不受混淆影响。
        val triWidth = (size * 0.30f).toInt()
        val triHeight = (size * 0.34f).toInt()
        container.addView(View(ctx).apply {
            background = TriangleDrawable(0xFFFFFFFF.toInt())
        }, FrameLayout.LayoutParams(triWidth, triHeight).apply {
            gravity = Gravity.CENTER
            // 三角形视觉重心偏左，右移一点点做光学居中
            marginStart = (size * 0.06f).toInt()
        })
        return container
    }

    /** 纯色三角形（指向右侧），用于还原红果自身的播放键外观。 */
    private class TriangleDrawable(private val color: Int) : android.graphics.drawable.Drawable() {
        private val path = android.graphics.Path()
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
            setColor(this@TriangleDrawable.color)
        }

        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            if (b.isEmpty) return
            path.reset()
            // 左中 → 右下 → 右上，贴合播放三角
            path.moveTo(b.left.toFloat(), b.top.toFloat())
            path.lineTo(b.right.toFloat(), b.exactCenterY())
            path.lineTo(b.left.toFloat(), b.bottom.toFloat())
            path.close()
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** 页面销毁/切页时清理。 */
    fun onActivityChanged() { hide() }
}
