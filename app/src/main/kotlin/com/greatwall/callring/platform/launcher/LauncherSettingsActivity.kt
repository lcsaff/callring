package com.greatwall.callring.platform.launcher

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.greatwall.callring.R
import com.greatwall.callring.ui.app.CallringActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LauncherSettingsActivity : ComponentActivity() {
    private lateinit var preview: ImageView
    private lateinit var label: EditText
    private lateinit var pin: Button
    private var photo: Bitmap? = null
    private var source: Uri? = null
    private var decoding: Job? = null
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadPhoto(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(ShortcutManager::class.java)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad * 2, pad, pad)
        }
        setContentView(ScrollView(this).apply { addView(panel) })
        fun heading(text: String) = panel.addView(TextView(this).apply { this.text = text; textSize = 20f })
        fun button(text: String, action: () -> Unit) = Button(this).also {
            it.text = text
            it.setOnClickListener { action() }
            panel.addView(it)
        }
        button("返回") { finish() }
        heading("应用图标与名称")
        val group = RadioGroup(this)
        panel.addView(group)
        val presets = listOf("DefaultLauncher" to com.greatwall.callring.ui.R.string.callring_app_name, "PhoneLauncher" to R.string.phone_launcher_name)
        val components = presets.map { ComponentName(packageName, "com.greatwall.callring." + it.first) }
        val selected = if (packageManager.getComponentEnabledSetting(components[1]) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) 1 else 0
        presets.forEachIndexed { index, (_, name) ->
            group.addView(RadioButton(this).apply {
                id = android.view.View.generateViewId()
                setText(name)
                isChecked = index == selected
                setOnClickListener { selectPreset(components[index], components[1 - index]) }
            })
        }
        heading("自定义桌面快捷方式")
        preview = ImageView(this).apply { contentDescription = "快捷方式图标预览" }
        panel.addView(preview, ViewGroup.LayoutParams.MATCH_PARENT, (80 * resources.displayMetrics.density).toInt())
        button("选择图片") { picker.launch(arrayOf("image/*")) }
        label = EditText(this).apply {
            hint = "快捷方式名称"
            setSingleLine()
            setText(savedInstanceState?.getString("label") ?: getString(com.greatwall.callring.ui.R.string.callring_app_name))
        }
        panel.addView(label)
        pin = button("添加到桌面") {
            val name = label.text.toString().trim()
            if (name.isEmpty()) label.error = "请输入名称"
            else photo?.let { bitmap ->
                val shortcut = ShortcutInfo.Builder(this, java.util.UUID.randomUUID().toString())
                    .setShortLabel(name).setIcon(Icon.createWithBitmap(bitmap))
                    .setIntent(Intent(this, CallringActivity::class.java).setAction(Intent.ACTION_VIEW)).build()
                if (!manager.requestPinShortcut(shortcut, null)) toast("当前桌面不支持添加快捷方式")
            }
        }
        pin.isEnabled = false
        if (!manager.isRequestPinShortcutSupported) panel.addView(TextView(this).apply { text = "当前桌面不支持添加快捷方式" })
        savedInstanceState?.getString("source")?.let { loadPhoto(Uri.parse(it)) }
    }

    private fun selectPreset(selected: ComponentName, other: ComponentName) {
        val enabled = PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val disabled = PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val flags = PackageManager.DONT_KILL_APP
        if (Build.VERSION.SDK_INT >= 33) {
            packageManager.setComponentEnabledSettings(listOf(
                PackageManager.ComponentEnabledSetting(selected, enabled, flags),
                PackageManager.ComponentEnabledSetting(other, disabled, flags)
            ))
        } else {
            packageManager.setComponentEnabledSetting(selected, enabled, flags)
            packageManager.setComponentEnabledSetting(other, disabled, flags)
        }
    }

    private fun loadPhoto(uri: Uri) {
        decoding?.cancel()
        source = uri
        photo = null
        preview.setImageDrawable(null)
        pin.isEnabled = false
        decoding = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                        val size = info.size
                        val scale = minOf(1.0, 256.0 / maxOf(size.width, size.height))
                        decoder.setTargetSize(maxOf(1, (size.width * scale).toInt()), maxOf(1, (size.height * scale).toInt()))
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                }
            }
            photo = result.getOrNull()
            preview.setImageBitmap(photo)
            pin.isEnabled = photo != null && getSystemService(ShortcutManager::class.java).isRequestPinShortcutSupported
            if (photo == null) toast("图片读取失败，请重新选择")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("source", source?.toString())
        outState.putString("label", label.text.toString())
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
