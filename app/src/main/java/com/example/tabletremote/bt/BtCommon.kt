package com.example.tabletremote.bt

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.UUID

object BtConfig {
    val APP_UUID: UUID = UUID.fromString("7d1e4a7a-5c9b-4d2e-9a54-3f0c6a1b2e11")
    const val SERVICE_NAME = "TabletRemote"
    const val CMD_HELLO = "HELLO"
    const val EVT_HELLO_OK = "HELLO_OK"
}

fun closeQuietly(c: Closeable?) {
    try {
        c?.close()
    } catch (_: Exception) {
    }
}

/** Splits a byte stream into newline-delimited UTF-8 lines (safe across multi-byte characters). */
class ByteLineBuffer {
    private val acc = ByteArrayOutputStream()

    fun feed(bytes: ByteArray, len: Int): List<String> {
        val out = ArrayList<String>()
        for (i in 0 until len) {
            val b = bytes[i]
            if (b == '\n'.code.toByte()) {
                val line = acc.toString("UTF-8").trim()
                acc.reset()
                if (line.isNotEmpty()) out.add(line)
            } else {
                acc.write(b.toInt())
            }
        }
        return out
    }
}
