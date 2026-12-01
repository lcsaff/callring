package com.greatwall.callring.platform.overlay

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.greatwall.callring.platform.calling.AndroidCallEnvironment

class IncomingOverlaySettingsActivity : ComponentActivity() {
    private val preferences by lazy { IncomingOverlayPreferences(this) }
    private lateinit var toggle: Switch
    private lateinit var description: TextView
    private val requestPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        preferences.enabled = Settings.canDrawOverlays(this) && AndroidCallEnvironment.phonePermission(this)
        refresh()
    }
    private val requestPhoneState = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) enableWithOverlayPermission() else {
            refresh()
            description.text = "来电悬浮窗需要电话状态权限才能判断响铃和挂断。请在系统的应用权限中允许访问电话。"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        setContentView(ScrollView(this).apply { addView(panel) })
        panel.addView(Button(this).apply { text = "返回"; setOnClickListener { finish() } })
        toggle = Switch(this).apply {
            text = "来电悬浮窗"
            textSize = 18f
            setOnClickListener {
                if (!isChecked) {
                    preferences.enabled = false
                    refresh()
                } else {
                    isChecked = false
                    if (AndroidCallEnvironment.phonePermission(context)) enableWithOverlayPermission()
                    else requestPhoneState.launch(android.Manifest.permission.READ_PHONE_STATE)
                }
            }
        }
        panel.addView(toggle)
        description = TextView(this)
        panel.addView(description)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun enableWithOverlayPermission() {
        if (Settings.canDrawOverlays(this)) {
            preferences.enabled = true
            refresh()
        } else try {
            requestPermission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.fromParts("package", packageName, null)))
        } catch (_: ActivityNotFoundException) {
            description.text = "请在系统设置中允许本应用显示在其他应用上层，再开启来电悬浮窗。"
        }
    }

    private fun refresh() {
        toggle.isChecked = preferences.enabled && Settings.canDrawOverlays(this) && AndroidCallEnvironment.phonePermission(this)
        description.text = "匹配号码规则的来电响铃时，显示姓名或号码和打扰分。可拖动卡片，响铃结束后自动收起。"
    }
}
