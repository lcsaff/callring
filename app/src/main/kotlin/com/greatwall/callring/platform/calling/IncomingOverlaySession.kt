package com.greatwall.callring.platform.calling

internal data class OverlayCall(val number: String, val at: Long, val account: String?)
internal enum class OverlayPhoneState { IDLE, RINGING, OFFHOOK }

/** All transitions, including profile delivery, are serialized on the screen service's main loop. */
internal class IncomingOverlaySession(
    private val now: () -> Long,
    private val allowed: () -> Boolean,
    private val phone: () -> OverlayPhoneState,
    private val interactive: () -> Boolean,
    private val lookup: (String, (String?, Int?) -> Unit) -> Unit,
    private val show: (String, Int?) -> Unit,
    private val dismiss: () -> Unit,
) {
    private class Session(val call: OverlayCall, val started: Long) {
        var content: Pair<String, Int?>? = null
        var sawRinging = false
    }
    private var current: Session? = null
    private val retired = ArrayDeque<OverlayCall>()
    private var displayed: Pair<String, Int?>? = null

    fun begin(call: OverlayCall) {
        if (current?.call == call || call in retired) return
        end()
        current = Session(call, now())
    }

    fun matched(call: OverlayCall, number: String) {
        val owner = current ?: return
        if (owner.call != call || owner.content != null || number.isBlank()) return
        owner.content = number to null
        if (!refresh()) return
        lookup(number) { name, points ->
            if (current === owner) {
                owner.content = (name?.trim()?.takeIf { it.isNotEmpty() } ?: number) to points
                refresh()
            }
        }
    }

    fun end() {
        current?.let {
            retired.addLast(it.call)
            if (retired.size > 8) retired.removeFirst()
        }
        current = null
        hide()
    }

    private fun hide() {
        if (displayed != null) {
            displayed = null
            dismiss()
        }
    }

    /** Returns true while a matched session needs observation. Telecom can screen before RINGING. */
    fun refresh(): Boolean {
        val owner = current ?: return false
        val content = owner.content
        if ((!owner.sawRinging && now() - owner.started >= 10_000L) || !allowed()) {
            end()
            return false
        }
        // PHONE_STATE has no call identity. Before this session first rings, IDLE can
        // belong to the previous call. Remember even a ring observed before matching.
        when (phone()) {
            OverlayPhoneState.OFFHOOK -> end()
            OverlayPhoneState.IDLE -> if (owner.sawRinging) end()
            OverlayPhoneState.RINGING -> {
                owner.sawRinging = true
                if (content == null || !interactive()) hide()
                else if (displayed != content) {
                    displayed = content
                    show(content.first, content.second)
                }
            }
        }
        return current != null && content != null
    }
}
