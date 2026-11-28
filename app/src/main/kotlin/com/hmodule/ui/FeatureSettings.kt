package com.hmodule.ui

import android.app.Activity
import android.app.Dialog
import android.content.SharedPreferences
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.hmodule.controls.ControlSettings

/** Shared page: edits the same configuration from LSPosed and inside the host. */
object FeatureSettings {
    fun content(activity: Activity, prefs: SharedPreferences, changed: () -> Unit): ScrollView {
        val ui = MiuixUi
        val p = ui.palette(activity)
        val settings = ControlSettings(prefs)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(activity, 16), 0, ui.dp(activity, 16), ui.dp(activity, 28))
        }
        var group = ui.card(activity)
        fun section(title: String) {
            content.addView(ui.text(activity, title, 13f, p.accent, true).apply {
                setPadding(ui.dp(activity, 12), ui.dp(activity, 22), 0, ui.dp(activity, 10))
            })
            group = ui.card(activity); content.addView(group)
        }
        // Per-feature host support badge. The value comes from the shipped adaptation
        // profiles, so it cannot drift from what the module actually binds.
        /** True when any shipped profile for [pkg] marks [featureId] as usable. */
        fun supportOf(pkg: String, featureId: String): Boolean {
            val profiles = com.hmodule.adaptation.AdaptationStore.profiles().filter { it.names.packageName == pkg }
            if (profiles.isEmpty()) return false
            return profiles.any { p ->
                p.features.any { it.id == featureId && it.outcome != "UNSUPPORTED" }
            }
        }
        fun supportBadge(featureId: String): String {
            val cn = supportOf(com.hmodule.hooks.TargetNames.CN_PACKAGE, featureId)
            val gp = supportOf(com.hmodule.hooks.TargetNames.OVERSEA_PACKAGE, featureId)
            return when {
                cn && gp -> "国内版 · 海外版 均支持"
                cn -> "仅国内版"
                gp -> "仅海外版"
                else -> "未适配"
            }
        }
        fun toggle(title: String, description: String, key: String,
            defaultChecked: Boolean = false, indentDp: Int = 0,
            onToggle: (() -> Unit)? = null, action: (() -> Unit)? = null,
            featureId: String? = null): Pair<LinearLayout, TextView> {
            val row = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ui.dp(activity, 72)
                setPadding(ui.dp(activity, 20 + indentDp), ui.dp(activity, 12), ui.dp(activity, 16), ui.dp(activity, 12))
                background = ui.ripple(activity)
            }
            val labels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            labels.addView(if (action == null) ui.text(activity, title, 16f, p.text)
                else ui.settingsTitle(activity, title))
            val summary = ui.text(activity, description, 12f, p.secondary).apply { setPadding(0, ui.dp(activity, 6), 0, 0) }
            labels.addView(summary)
            if (featureId != null) {
                val badge = supportBadge(featureId)
                val partial = badge != "国内版 · 海外版 均支持"
                labels.addView(ui.text(activity, badge, 11f,
                    if (partial) p.accent else p.secondary).apply { setPadding(0, ui.dp(activity, 4), 0, 0) })
            }
            row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = Switch(activity).apply {
                contentDescription = title; ui.styleSwitch(this)
                isChecked = prefs.getBoolean(key, defaultChecked)
                setOnCheckedChangeListener { _, enabled ->
                    prefs.edit().putBoolean(key, enabled).apply(); changed(); onToggle?.invoke()
                }
            }
            row.addView(sw)
            row.setOnClickListener { if (action != null) action() else sw.isChecked = !sw.isChecked }
            ui.addRow(group, row)
            return row to summary
        }
        section("模块控制")
        toggle("总开关", "所用功能的总控制开关", "master_on")
        section("界面精简")
        toggle("隐藏状态栏", "视频页面沉浸显示", "status_bar", featureId = "playback")
        toggle("精简控件", "点击配置要隐藏的控件；开关控制整体启停（海外版仅播放页控件生效）", "control_hide",
            featureId = "controls", action = { settings.show(activity, changed) })
        lateinit var keepDanmakuRow: LinearLayout
        toggle("清屏播放", "隐藏播放页所有控件；退出后保留自定义隐藏规则", "guoplus_clean_screen", featureId = "playback",
            onToggle = {
                keepDanmakuRow.visibility = if (prefs.getBoolean("guoplus_clean_screen", false))
                    android.view.View.VISIBLE else android.view.View.GONE
            })
        keepDanmakuRow = toggle("保留弹幕", "清屏播放时继续显示视频中的弹幕内容", "keep_danmaku",
            defaultChecked = true, indentDp = 12).first
        keepDanmakuRow.visibility = if (prefs.getBoolean("guoplus_clean_screen", false))
            android.view.View.VISIBLE else android.view.View.GONE
        val opacity = ui.settingsTitle(activity, "控件透明度").apply {
            setPadding(ui.dp(activity, 20), ui.dp(activity, 18), ui.dp(activity, 20), ui.dp(activity, 18))
            background = ui.ripple(activity)
        }
        opacity.addView(android.view.View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        val value = ui.text(activity, "${settings.opacityPercent()}%", 15f, p.secondary)
        opacity.addView(value)
        opacity.setOnClickListener { settings.showOpacity(activity) { value.text = "${settings.opacityPercent()}%"; changed() } }
        ui.addRow(group, opacity)
        toggle("隐藏小白条", "隐藏系统手势导航提示条", "nav_bar_off", featureId = "controls")
        toggle("暂停时退出清屏", "在清屏播放（果+）时，暂停播放临时退出清屏", "restore_controls_pause", featureId = "playback")
        section("播放与手势")
        lateinit var quality: Pair<LinearLayout, TextView>
        lateinit var qualityTipRow: LinearLayout
        quality = toggle("默认画质", "当前 ${settings.defaultQuality().title}", "max_quality",
            featureId = "quality",
            onToggle = {
                qualityTipRow.visibility = if (prefs.getBoolean("max_quality", false))
                    android.view.View.VISIBLE else android.view.View.GONE
            },
            action = {
                settings.showQuality(activity) {
                    quality.second.text = "当前 ${settings.defaultQuality().title}"
                    (quality.first.getChildAt(1) as Switch).isChecked = true
                    changed()
                }
            })
        qualityTipRow = toggle("隐藏提示", "隐藏切换画质时的提示", com.hmodule.controls.DefaultQuality.HIDE_TIP_KEY,
            indentDp = 12, featureId = "quality").first
        qualityTipRow.visibility = if (prefs.getBoolean("max_quality", false))
            android.view.View.VISIBLE else android.view.View.GONE
        fun speedLabel() = "当前 ${prefs.getFloat("default_speed_value", 1f)}x"
        lateinit var speed: Pair<LinearLayout, TextView>
        speed = toggle("默认倍速", speedLabel(), "default_speed", featureId = "speed", action = {
            val options = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            lateinit var dialog: Dialog
            for (v in floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)) {
                options.addView(ui.text(activity, "${v}x", 16f, p.text).apply {
                    minimumHeight = ui.dp(activity, 50); gravity = Gravity.CENTER_VERTICAL
                    background = ui.ripple(activity)
                    setOnClickListener {
                        prefs.edit().putFloat("default_speed_value", v).putBoolean("default_speed", true).apply()
                        speed.second.text = speedLabel(); (speed.first.getChildAt(1) as Switch).isChecked = true
                        changed(); dialog.dismiss()
                    }
                })
            }
            dialog = ui.showPopup(activity, "默认倍速", options)
        })
        // 画面铺满：值是字符串档位，所以用普通行 + 弹窗，而不是布尔开关。
        val fillRow = ui.settingsTitle(activity, "画面铺满").apply {
            setPadding(ui.dp(activity, 20), ui.dp(activity, 14), ui.dp(activity, 20), ui.dp(activity, 14))
            background = ui.ripple(activity)
        }
        val fillLabels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        fillLabels.addView(ui.text(activity, "画面铺满", 16f, p.text))
        val fillSummary = ui.text(activity,
            "当前 ${com.hmodule.controls.ScreenFill.fromKey(
                prefs.getString(com.hmodule.controls.ScreenFill.PREF_KEY, null)).title}",
            12f, p.secondary).apply { setPadding(0, ui.dp(activity, 6), 0, 0) }
        fillLabels.addView(fillSummary)
        fillRow.removeAllViews()
        fillRow.addView(fillLabels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fillRow.addView(ui.text(activity, "›", 18f, p.secondary))
        fillRow.setOnClickListener {
            val options = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            lateinit var dialog: Dialog
            com.hmodule.controls.ScreenFill.entries.forEach { choice ->
                val selected = com.hmodule.controls.ScreenFill.fromKey(
                    prefs.getString(com.hmodule.controls.ScreenFill.PREF_KEY, null)) == choice
                options.addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    minimumHeight = ui.dp(activity, 62)
                    background = ui.ripple(activity)
                    setPadding(ui.dp(activity, 18), ui.dp(activity, 10), ui.dp(activity, 18), ui.dp(activity, 10))
                    addView(ui.text(activity, choice.title + if (selected) "  ✓" else "",
                        16f, if (selected) p.accent else p.text))
                    addView(ui.text(activity, choice.description, 12f, p.secondary))
                    setOnClickListener {
                        prefs.edit().putString(com.hmodule.controls.ScreenFill.PREF_KEY, choice.key).apply()
                        fillSummary.text = "当前 ${choice.title}"
                        changed(); dialog.dismiss()
                    }
                })
            }
            dialog = ui.showPopup(activity, "画面铺满", options)
        }
        ui.addRow(group, fillRow)
        toggle("双击评论 / 清屏", "右半屏双击打开评论，左半屏双击切换清屏播放", "double_tap_comment", featureId = "comments")
        toggle("禁用下拉刷新", "禁用下拉手势，并折叠下拉刷新提示区域", "pull_refresh", featureId = "controls")
        toggle("顶部下滑拦截", "拦截从屏幕顶部（状态栏）区域向下滑的手势", "top_zone", featureId = "comments")
        section("内容与账号")
        toggle("拦截广告 / 挂件", "拦截已适配的广告层、金宝箱和悬浮挂件", "ad_block", featureId = "ads")
        toggle("解锁 VIP", "启用已适配的 VIP 状态 Hook", "vip_unlock", featureId = "membership")
        toggle("显示 VIP 图标", "控制 VIP 图标相关显示逻辑", "vip_icon")
        return ScrollView(activity).apply { isVerticalScrollBarEnabled = false; addView(content) }
    }
}
