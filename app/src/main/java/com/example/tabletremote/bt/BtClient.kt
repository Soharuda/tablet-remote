package com.example.tabletremote.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.tabletremote.Protocol
import com.example.tabletremote.nearby.LinkState
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.min

/** Phone side fallback: connects to the paired tablet over classic Bluetooth and keeps reconnecting. */
@SuppressLint("MissingPermission")
class BtClient(
    private val context: Context,
    private val address: () -> String?,
    private val pin: () -> String,
    private val deviceName: () -> String,
    private val listener: Listener,
) {
    interface Listener {
        fun onLinkState(state: LinkState, detail: String)
        fun onMessage(json: JSONObject)
    }

    private val main = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor { r ->
        Thread(r, "bt-client-write").apply { isDaemon = true }
    }

    @Volatile private var wanted = false
    @Volatile private var gen = 0
    @Volatile private var out: OutputStream? = null
    @Volatile private var socket: BluetoothSocket? = null
    private var worker: Thread? = null

    fun start() {
        if (wanted) return
        if (address().isNullOrEmpty()) {
            post(LinkState.IDLE, "Choose the host device in the card below")
            return
        }
        wanted = true
        val g = ++gen
        worker = Thread({ loop(g) }, "bt-client").also { it.start() }
    }

    fun stop() {
        wanted = false
        gen++
        closeQuietly(socket)
        out = null
        worker?.interrupt()
        post(LinkState.IDLE, "Disconnected")
    }

    fun send(bytes: ByteArray): Boolean {
        val o = out ?: return false
        try {
            writer.execute {
                try {
                    o.write(bytes)
                    o.flush()
                } catch (_: IOException) {
                    closeQuietly(socket)
                }
            }
        } catch (_: RejectedExecutionException) {
            return false
        }
        return true
    }

    private fun post(state: LinkState, detail: String) {
        main.post {
            if (state == LinkState.IDLE || wanted) listener.onLinkState(state, detail)
        }
    }

    private fun pause(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }

    private fun loop(g: Int) {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null) {
            wanted = false
            post(LinkState.IDLE, "This device has no Bluetooth")
            return
        }
        var delayMs = 1000L
        while (wanted && g == gen) {
            val addr = address()
            if (addr.isNullOrEmpty()) {
                wanted = false
                post(LinkState.IDLE, "Choose the host device in the card below")
                return
            }
            if (!adapter.isEnabled) {
                post(LinkState.SEARCHING, "Bluetooth is off – turn it on")
                pause(3000)
                continue
            }
            post(LinkState.CONNECTING, "Connecting to the host device…")
            var sock: BluetoothSocket? = null
            try {
                adapter.cancelDiscovery()
                val s = adapter.getRemoteDevice(addr).createRfcommSocketToServiceRecord(BtConfig.APP_UUID)
                sock = s
                socket = s
                s.connect()
                if (talk(s, g)) delayMs = 1000L
            } catch (e: SecurityException) {
                wanted = false
                post(LinkState.IDLE, "Bluetooth permission missing – allow it and tap Connect")
                return
            } catch (e: Exception) {
                // not reachable right now: fall through to retry
            } finally {
                closeQuietly(sock)
                socket = null
                out = null
            }
            if (!wanted || g != gen) break
            post(LinkState.SEARCHING, "Host device not reachable – retrying…")
            pause(delayMs)
            delayMs = min(delayMs * 2, 10_000L)
        }
    }

    /** Runs the session; returns true if the tablet accepted us before the link dropped. */
    private fun talk(sock: BluetoothSocket, g: Int): Boolean {
        val input = sock.inputStream
        val os = sock.outputStream
        os.write(
            Protocol.cmd(BtConfig.CMD_HELLO) {
                put("pin", pin())
                put("name", deviceName())
            }
        )
        os.flush()
        val lines = ByteLineBuffer()
        val buf = ByteArray(1024)
        var ready = false
        try {
            while (wanted && g == gen) {
                val n = input.read(buf)
                if (n < 0) break
                for (line in lines.feed(buf, n)) {
                    val json = try {
                        JSONObject(line)
                    } catch (e: Exception) {
                        continue
                    }
                    if (json.optString("evt") == BtConfig.EVT_HELLO_OK) {
                        out = os
                        ready = true
                        post(LinkState.CONNECTED, "Connected")
                    } else {
                        main.post { listener.onMessage(json) }
                    }
                }
            }
        } catch (_: IOException) {
        }
        return ready
    }
}
