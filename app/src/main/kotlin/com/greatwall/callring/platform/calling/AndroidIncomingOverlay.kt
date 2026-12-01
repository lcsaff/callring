package com.greatwall.callring.platform.calling

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telephony.TelephonyManager
import com.greatwall.callring.platform.overlay.IncomingOverlayPreferences
import com.greatwall.callring.platform.overlay.IncomingOverlayWindow
import kotlinx.coroutines.*
import java.io.Closeable

internal class AndroidIncomingOverlay(
    private val context: Context,
    private val profile: suspend (String) -> Pair<String?, Int?>?,
) : Closeable {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val preferences by lazy { IncomingOverlayPreferences(context) }
    private val window by lazy { IncomingOverlayWindow(context) }
    private var query: Job? = null
    private var observer: Closeable? = null
    @Volatile private var closed = false

    private val session = IncomingOverlaySession(
        now = SystemClock::elapsedRealtime,
        allowed = { !closed && preferences.enabled && Settings.canDrawOverlays(context) && AndroidCallEnvironment.phonePermission(context) },
        phone = ::phoneState,
        interactive = { context.getSystemService(PowerManager::class.java).isInteractive },
        lookup = ::lookup,
        show = { identity, points -> window.show(identity, points) },
        dismiss = { window.dismiss() },
    )
    private val poll: Runnable = Runnable { observe() }

    // READ_PHONE_STATE gates the phone-state broadcasts and the authoritative snapshot alike.
    @SuppressLint("MissingPermission")
    private fun phoneState(): OverlayPhoneState {
        return when (context.getSystemService(TelephonyManager::class.java).callState) {
            TelephonyManager.CALL_STATE_RINGING -> OverlayPhoneState.RINGING
            TelephonyManager.CALL_STATE_IDLE -> OverlayPhoneState.IDLE
            else -> OverlayPhoneState.OFFHOOK
        }
    }

    fun begin(call: OverlayCall) = safely { session.begin(call) }
    fun matched(call: OverlayCall, number: String) = safely {
        session.matched(call, number)
        observe()
    }

    fun observe(): Unit = safely {
        main.removeCallbacks(poll)
        if (session.refresh()) {
            if (observer == null) observer = preferences.observe { main.post(poll) }
            // Only while a matched call is pending/ringing. Also catches missed phone broadcasts,
            // screen on/off, and overlay AppOps revocation while the settings UI is elsewhere.
            main.postDelayed(poll, 300)
        } else stopWatching()
    }

    private fun lookup(number: String, accept: (String?, Int?) -> Unit) {
        query?.cancel()
        query = scope.launch {
            val result = try {
                withContext(Dispatchers.IO) { profile(number) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { null }
            safely { accept(result?.first, result?.second) }
        }
    }

    private fun stopWatching() {
        main.removeCallbacks(poll)
        observer?.close()
        observer = null
        query?.cancel()
        query = null
    }

    private inline fun safely(block: () -> Unit) {
        if (closed) return
        try { block() } catch (_: Exception) {
            runCatching { session.end() }
            stopWatching()
        }
    }

    override fun close() {
        closed = true
        scope.cancel()
        val cleanup = Runnable { runCatching { session.end() }; stopWatching() }
        if (Looper.myLooper() == main.looper) cleanup.run() else main.post(cleanup)
    }
}
