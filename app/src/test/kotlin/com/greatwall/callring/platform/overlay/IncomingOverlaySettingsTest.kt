package com.greatwall.callring.platform.overlay

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IncomingOverlaySettingsTest {
    @Test fun settingsEntryResolvesToAPrivateActivity() {
        val app = RuntimeEnvironment.getApplication()
        val intent = Intent("com.greatwall.callring.INCOMING_OVERLAY_SETTINGS").setPackage(app.packageName)
        val entry = app.packageManager.resolveActivity(intent, 0)?.activityInfo
        assertNotNull("设置中的悬浮窗入口必须可用", entry)
        assertFalse(entry!!.exported)
    }

    @Test fun preferenceStartsOffAndChangesAreObservedUntilClosed() {
        val context = RuntimeEnvironment.getApplication()
        val first = IncomingOverlayPreferences(context)
        val second = IncomingOverlayPreferences(context)
        val states = mutableListOf<Boolean>()
        assertFalse(first.enabled)
        val subscription = second.observe { states.add(second.enabled) }
        first.enabled = true
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf(true), states)
        subscription.close()
        first.enabled = false
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(listOf(true), states)
    }
}
