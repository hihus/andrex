package com.hrex.rexnative.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class TerminalStreamParserTest {
    @Test
    fun splitsGhosttySnapshotAtFirstRexApc() {
        val nonce = 42uL
        val snapshot = "GHOSTSNP-snapshot".toByteArray()
        val apc = "\u001b_rex1;42;{\"type\":\"resize\",\"cols\":80,\"rows\":24}\u001b\\"
            .toByteArray()
        val output = "hello".toByteArray()

        var capturedSnapshot: ByteArray? = null
        val data = ByteArrayOutputStream()
        var message: TerminalApcMessage? = null
        val parser = TerminalStreamParser(
            nonce = nonce,
            onSnapshot = { capturedSnapshot = it },
            onData = { data.write(it) },
            onMessage = { message = it },
        )

        parser.add(snapshot + apc + output)

        assertNotNull(capturedSnapshot)
        assertEquals("GHOSTSNP-snapshot", String(capturedSnapshot!!))
        assertEquals("hello", data.toString(Charsets.UTF_8.name()))
        assertEquals("resize", message?.type)
        assertEquals(80, message?.payload?.get("cols")?.toString()?.toInt())
    }

    @Test
    fun keepsDataFromAnotherNonce() {
        val nonce = 42uL
        val apc = "\u001b_rex1;99;{\"type\":\"resize\"}\u001b\\"
        val prefix = "\u001b_rex1;42;{\"type\":\"resize\"}\u001b\\"
        val data = ByteArrayOutputStream()
        var messages = 0
        val parser = TerminalStreamParser(
            nonce = nonce,
            onSnapshot = {},
            onData = { data.write(it) },
            onMessage = { messages++ },
        )

        parser.add((prefix + apc + "x").toByteArray())

        assertEquals(1, messages)
        assertEquals(apc + "x", data.toString(Charsets.UTF_8.name()))
    }
}
