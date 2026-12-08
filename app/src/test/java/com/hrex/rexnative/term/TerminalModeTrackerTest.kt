package com.hrex.rexnative.term

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalModeTrackerTest {
    private fun TerminalModeTracker.feedText(text: String) {
        feed(text.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun tracksAlternateScreenAcrossChunks() {
        val tracker = TerminalModeTracker()
        tracker.feedText("\u001b[?10")
        tracker.feedText("49h")
        assertTrue(tracker.alternateScreen)

        tracker.feedText("some output\u001b[?1049l")
        assertFalse(tracker.alternateScreen)
    }

    @Test
    fun tracksMouseModes() {
        val tracker = TerminalModeTracker()
        tracker.feedText("\u001b[?1000;1006h")
        assertTrue(tracker.mouseTracking)
        assertTrue(tracker.sgrMouse)

        tracker.feedText("\u001b[?1006l")
        assertTrue(tracker.mouseTracking)
        assertFalse(tracker.sgrMouse)

        tracker.feedText("\u001b[?1000l")
        assertFalse(tracker.mouseTracking)
        assertFalse(tracker.sgrMouse)
    }

    @Test
    fun ignoresPublicModesAndUnrelatedSequences() {
        val tracker = TerminalModeTracker()
        tracker.feedText("\u001b[4h\u001b[?25l\u001b[2J")
        assertFalse(tracker.alternateScreen)
        assertFalse(tracker.mouseTracking)
    }

    @Test
    fun resetClearsState() {
        val tracker = TerminalModeTracker()
        tracker.feedText("\u001b[?1049h\u001b[?1002;1006h")
        tracker.reset()
        assertFalse(tracker.alternateScreen)
        assertFalse(tracker.mouseTracking)
        assertFalse(tracker.sgrMouse)
    }
}
