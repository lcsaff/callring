package com.greatwall.callring.platform.overlay

import android.content.res.Configuration
import android.view.View
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CompactCardTest {
    @Test fun shortContentWrapsAndLongNamesLeaveRoomForZeroScore() {
        val app = RuntimeEnvironment.getApplication()
        val largeFont = Configuration(app.resources.configuration).apply { fontScale = 1.6f }
        val card = CompactCard(app.createConfigurationContext(largeFont))
        val maxWidth = (220 * app.resources.displayMetrics.density).toInt()
        fun measure() = card.measure(View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.UNSPECIFIED)
        val identity = card.getChildAt(0) as TextView
        val score = card.getChildAt(1) as TextView
        card.bind("王", null)
        measure()
        assertEquals(View.GONE, score.visibility)
        assertTrue(card.measuredWidth < maxWidth)
        card.bind("很长的档案姓名".repeat(12), 0)
        measure()
        assertEquals(" · 0 分", score.text.toString())
        assertEquals(View.VISIBLE, score.visibility)
        assertTrue(identity.measuredWidth > 0)
        assertTrue(card.measuredWidth <= maxWidth)
        assertTrue(identity.measuredWidth + score.measuredWidth + card.paddingLeft + card.paddingRight <= maxWidth)
        assertEquals(1, identity.maxLines)
    }
}
