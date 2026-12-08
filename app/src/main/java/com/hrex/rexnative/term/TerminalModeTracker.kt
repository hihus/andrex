package com.hrex.rexnative.term

/**
 * Tracks DEC private modes from the raw VT output. termlib does not expose
 * these through its emulator interface, but touch scrolling needs to know
 * whether a full-screen TUI (alternate screen) is active and whether it
 * listens for mouse wheel events.
 */
class TerminalModeTracker {
    private var state = STATE_GROUND
    private var privateMode = false
    private var current = -1
    private val params = ArrayList<Int>(4)

    var alternateScreen = false
        private set
    var mouseTracking = false
        private set
    var sgrMouse = false
        private set

    fun reset() {
        state = STATE_GROUND
        privateMode = false
        current = -1
        params.clear()
        alternateScreen = false
        mouseTracking = false
        sgrMouse = false
    }

    fun feed(bytes: ByteArray) {
        for (byte in bytes) feed(byte.toInt() and 0xff)
    }

    private fun feed(byte: Int) {
        when (state) {
            STATE_GROUND -> if (byte == ESC) state = STATE_ESC
            STATE_ESC -> {
                if (byte == '['.code) {
                    state = STATE_CSI
                    privateMode = false
                    current = -1
                    params.clear()
                } else {
                    state = STATE_GROUND
                }
            }
            STATE_CSI -> when {
                byte == '?'.code -> {
                    privateMode = true
                }
                byte in '0'.code..'9'.code -> {
                    val digit = byte - '0'.code
                    current = if (current < 0) digit else (current * 10 + digit).coerceAtMost(9999)
                }
                byte == ';'.code -> {
                    params.add(current)
                    current = -1
                }
                byte == 'h'.code && privateMode -> {
                    params.add(current)
                    apply(params, true)
                    resetSequence()
                }
                byte == 'l'.code && privateMode -> {
                    params.add(current)
                    apply(params, false)
                    resetSequence()
                }
                else -> resetSequence()
            }
        }
    }

    private fun resetSequence() {
        state = STATE_GROUND
        privateMode = false
        current = -1
        params.clear()
    }

    private fun apply(values: List<Int>, enabled: Boolean) {
        for (value in values) {
            when (value) {
                47, 1047, 1049 -> alternateScreen = enabled
                1000, 1002, 1003 -> mouseTracking = enabled
                1006 -> sgrMouse = enabled
            }
        }
        if (!mouseTracking) sgrMouse = false
    }

    private companion object {
        const val ESC = 0x1b
        const val STATE_GROUND = 0
        const val STATE_ESC = 1
        const val STATE_CSI = 2
    }
}

data class TerminalModes(
    val alternateScreen: Boolean = false,
    val mouseTracking: Boolean = false,
    val sgrMouse: Boolean = false,
)
