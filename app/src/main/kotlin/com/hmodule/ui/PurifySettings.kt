package com.hmodule.ui

import android.app.Activity
import android.content.SharedPreferences
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.hmodule.controls.PurifyTarget

/**
 * 净化 page: 弹窗 / 广告 / 入口 / 省电, plus the one-tap preset.
 *
 * Same visual language as [FeatureSettings] so the two pages read as one app.
 * Every row writes straight to the shared preference store, so a change lands in
 * the host process through [com.hmodule.config.ModuleConfig] without a restart.
 */
object PurifySettings {
    fun content(activity: Activity, prefs: SharedPreferences, changed: () -> Unit): ScrollView {
        val ui = MiuixUi
        val p = ui.palette(activity)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(activity, 16), 0, ui.dp(activity, 16), ui.dp(activity, 28))
        }

        fun enabledSet(): Set<PurifyTarget> =
            PurifyTarget.entries.filter { prefs.getBoolean(it.key, it.defaultOn) }.toSet()

        var group = ui.card(activity)
        fun section(title: String) {
            content.addView(ui.text(activity, title, 13f, p.accent, true).apply {
                setPadding(ui.dp(activity, 12), ui.dp(activity, 22), 0, ui.dp(activity, 10))
            })
            group = ui.card(activity)
            content.addView(group)
        }

        fun toggle(target: PurifyTarget): LinearLayout {
            val row = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ui.dp(activity, 72)
                setPadding(ui.dp(activity, 20), ui.dp(activity, 12), ui.dp(activity, 16), ui.dp(activity, 12))
                background = ui.ripple(activity)
            }
            val labels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            labels.addView(ui.text(activity, target.title, 16f, p.text))
            labels.addView(ui.text(activity, target.description, 12f, p.secondary).apply {
                setPadding(0, ui.dp(activity, 6), 0, 0)
            })
            row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = Switch(activity).apply {
                contentDescription = target.title
                ui.styleSwitch(this)
                isChecked = prefs.getBoolean(target.key, target.defaultOn)
                setOnCheckedChangeListener { _, on ->
                    prefs.edit().putBoolean(target.key, on).apply(); changed()
                }
            }
            row.addView(sw)
            row.setOnClickListener { sw.isChecked = !sw.isChecked }
            ui.addRow(group, row)
            return row
        }

        // ---- 一键净化 ----
        section("一键净化")
        val presetRow = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(activity, 20), ui.dp(activity, 16), ui.dp(activity, 20), ui.dp(activity, 16))
            minimumHeight = ui.dp(activity, 76)
            background = ui.ripple(activity)
        }
        presetRow.addView(ui.text(activity, "一键净化全部", 16f, p.accent, true))
        presetRow.addView(ui.text(activity,
            "开启所有弹窗、广告、入口与省电净化项（共 ${PurifyTarget.entries.size} 项）", 12f, p.secondary).apply {
            setPadding(0, ui.dp(activity, 6), 0, 0)
        })
        presetRow.setOnClickListener {
            val allOn = enabledSet().containsAll(PurifyTarget.entries)
            val target = if (allOn) emptySet() else PurifyTarget.presetAll
            val editor = prefs.edit()
            PurifyTarget.entries.forEach { editor.putBoolean(it.key, it in target) }
            editor.apply(); changed()
            activity.recreate()
        }
        ui.addRow(group, presetRow)

        val adsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(activity, 20), ui.dp(activity, 16), ui.dp(activity, 20), ui.dp(activity, 16))
            minimumHeight = ui.dp(activity, 76)
            background = ui.ripple(activity)
        }
        adsRow.addView(ui.text(activity, "只净化广告与弹窗", 16f, p.text))
        adsRow.addView(ui.text(activity,
            "保留全部入口与省电项，只处理广告、权限、协议与更新弹窗", 12f, p.secondary).apply {
            setPadding(0, ui.dp(activity, 6), 0, 0)
        })
        adsRow.setOnClickListener {
            val editor = prefs.edit()
            PurifyTarget.entries.forEach { editor.putBoolean(it.key, it in PurifyTarget.presetAdsOnly) }
            editor.apply(); changed()
            activity.recreate()
        }
        ui.addRow(group, adsRow)

        // ---- 分组开关 ----
        for (groupName in PurifyTarget.groups) {
            section(groupName)
            PurifyTarget.entries.filter { it.group == groupName }.forEach { toggle(it) }
        }

        // ---- 权限明细 ----
        section("敏感权限（默认全部拒绝）")
        val note = ui.text(activity,
            "每个权限独立控制：默认全部拒绝，开启对应开关后红果才会申请该权限。",
            12f, p.secondary).apply {
            setPadding(ui.dp(activity, 20), ui.dp(activity, 12), ui.dp(activity, 20), ui.dp(activity, 14))
        }
        ui.addRow(group, note)
        for (permission in com.hmodule.controls.SensitivePermission.entries) {
            val row = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = ui.dp(activity, 64)
                setPadding(ui.dp(activity, 20), ui.dp(activity, 10), ui.dp(activity, 16), ui.dp(activity, 10))
            }
            val labels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            labels.addView(ui.text(activity, permission.title, 15f, p.text))
            labels.addView(ui.text(activity, permission.description, 11f, p.secondary).apply {
                setPadding(0, ui.dp(activity, 4), 0, 0)
            })
            row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = Switch(activity).apply {
                contentDescription = permission.title
                ui.styleSwitch(this)
                isChecked = prefs.getBoolean(permission.key, false)
                setOnCheckedChangeListener { _, on ->
                    prefs.edit().putBoolean(permission.key, on).apply(); changed()
                }
            }
            row.addView(sw)
            row.setOnClickListener { sw.isChecked = !sw.isChecked }
            ui.addRow(group, row)
        }
        return ScrollView(activity).apply { isVerticalScrollBarEnabled = false; addView(content) }
    }
}
