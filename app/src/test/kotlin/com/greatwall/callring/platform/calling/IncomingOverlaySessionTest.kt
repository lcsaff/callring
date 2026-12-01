package com.greatwall.callring.platform.calling

import org.junit.Assert.*
import org.junit.Test

class IncomingOverlaySessionTest {
    private val displayed = mutableListOf<Pair<String, Int?>>()
    private val results = mutableListOf<(String?, Int?) -> Unit>()
    private var removed = 0
    private var ringing = false
    private var interactive = true
    private var allowed = true
    private var now = 0L
    private val session = IncomingOverlaySession(
        now = { now }, allowed = { allowed },
        phone = { if (ringing) OverlayPhoneState.RINGING else OverlayPhoneState.IDLE },
        interactive = { interactive },
        lookup = { _, accept -> results += accept },
        show = { name, points -> displayed += name to points },
        dismiss = { removed++ },
    )
    private val a = OverlayCall("31234", 1000, null)
    private val b = OverlayCall("32345", 2000, null)

    @Test fun earlyScreeningWaitsForRingingAndDuplicatesReuseContent() {
        session.begin(a)
        session.matched(a, a.number)
        assertTrue(displayed.isEmpty())
        ringing = true
        session.refresh()
        session.begin(a)
        session.matched(a, a.number)
        assertEquals(listOf(a.number to null), displayed)
        results.single()("张三", 0)
        assertEquals("张三" to 0, displayed.last())
        interactive = false
        session.refresh()
        assertEquals(1, removed)
        interactive = true
        session.refresh()
        assertEquals("张三" to 0, displayed.last())
        ringing = false
        session.refresh()
        assertEquals(2, removed)
    }

    @Test fun endedAndReplacedSessionsRejectLateMatchesAndResults() {
        ringing = true
        session.begin(a)
        session.matched(a, a.number)
        session.begin(b)
        session.matched(a, a.number)
        session.matched(b, b.number)
        results.first()("旧姓名", 8)
        assertEquals(b.number to null, displayed.last())
        session.end()
        results.last()("过期", 0)
        session.begin(b)
        session.matched(b, b.number)
        assertEquals(listOf(a.number to null, b.number to null), displayed)
    }

    @Test fun delayedTerminalBroadcastCannotEndANewerCallThatIsStillRinging() {
        session.begin(a)
        session.end()
        session.begin(b)
        ringing = true
        session.refresh()
        session.matched(b, b.number)
        assertEquals(listOf(b.number to null), displayed)
    }

    @Test fun delayedIdleBeforeNextPhoneRingsPreservesPendingMatch() {
        session.begin(a)
        ringing = true
        session.matched(a, a.number)
        ringing = false
        session.refresh()
        session.begin(b)
        session.refresh()
        session.matched(b, b.number)
        assertEquals(listOf(a.number to null), displayed)
        ringing = true
        session.refresh()
        assertEquals(listOf(a.number to null, b.number to null), displayed)
    }

    @Test fun ringingAndTerminalBeforeMatchRejectLateScreening() {
        session.begin(a)
        ringing = true
        session.refresh()
        ringing = false
        session.refresh()
        ringing = true
        session.matched(a, a.number)
        assertTrue(results.isEmpty())
        assertTrue(displayed.isEmpty())
    }

    @Test fun lateFirstMatchCannotAdoptAnotherRingingCallBeyondTheGracePeriod() {
        session.begin(a)
        now = 60000
        ringing = true
        session.matched(a, a.number)
        assertTrue(displayed.isEmpty())
        assertTrue(results.isEmpty())
    }

    @Test fun revokeOrEarlyEndAndSilentRingingTimeoutDropTheSession() {
        session.begin(a)
        session.end()
        session.matched(a, a.number)
        assertTrue(results.isEmpty())
        session.begin(b)
        session.matched(b, b.number)
        now = 60000
        assertFalse(session.refresh())
        ringing = true
        assertFalse(session.refresh())
        assertTrue(displayed.isEmpty())
        val c = b.copy(at = 3000)
        session.begin(c)
        session.matched(c, c.number)
        allowed = false
        assertFalse(session.refresh())
        results.last()("迟到", 2)
        assertEquals(listOf(b.number to null), displayed)
        assertEquals(1, removed)
    }
}
