package com.example.tabletremote.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.example.tabletremote.Protocol
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** Tablet side fallback: listens for a paired phone over classic Bluetooth (RFCOMM). No Google services needed. */
@SuppressLint("MissingPermission")
class BtHost(
    private val context: Context,
    private val pin: () -> String,
    @Suppress("UNUSED_PARAMETER") hostName: () -> String,
    private val listener: Listener,
) {
    interface Listener {
        fun onStatus(message: String)
        fun onClientConnected(name: String)
        fun onClientDisconnected()
        fun onCommand(json: JSONObject)
    }

    private val main = Handler(Looper.getMainLooper())
    private val writer: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "bt-host-write").apply { isDaemon = true }
    }

    @Volatile private var running = false
    @Volatile private var out: OutputStream? = null
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var active: BluetoothSocket? = null
    private var worker: Thread? = null

    val isConnected: Boolean get() = out != null

    fun start() {
        if (running) return
        running = true
        worker = Thread({ loop() }, "bt-host").also { it.start() }
    }

    fun stop() {
        running = false
        closeQuietly(server)
        closeQuietly(active)
        worker?.interrupt()
        writer.shutdownNow()
        out = null
    }

    fun send(bytes: ByteArray) {
        val o = out ?: return
        try {
            writer.execute {
                try {
                    o.write(bytes)
                    o.flush()
                } catch (_: IOException) {
                    closeQuietly(active)
                }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun status(msg: String) {
        main.post { if (running) listener.onStatus(msg) }
    }

    private fun pause(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }

    private fun loop() {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null) {
            status("This device has no Bluetooth")
            return
        }
        while (running) {
            if (!adapter.isEnabled) {
                status("Bluetooth is off – turn it on")
                pause(3000)
                continue
            }
            try {
                val s = adapter.listenUsingRfcommWithServiceRecord(BtConfig.SERVICE_NAME, BtConfig.APP_UUID)
                server = s
                status("Waiting for the paired device")
                val sock = s.accept()
                closeQuietly(s)
                server = null
                active = sock
                serve(sock)
            } catch (e: SecurityException) {
                status("Bluetooth permission missing")
                pause(3000)
            } catch (e: IOException) {
                if (running) {
                    status("Bluetooth error (${e.message}); retrying…")
                    pause(2000)
                }
            } finally {
                closeQuietly(server)
                server = null
            }
        }
    }

    private fun serve(sock: BluetoothSocket) {
        val input = sock.inputStream
        val os = sock.outputStream
        val lines = ByteLineBuffer()
        val buf = ByteArray(1024)
        var authed = false
        try {
            while (running) {
                val n = input.read(buf)
                if (n < 0) break
                for (line in lines.feed(buf, n)) {
                    val json = try {
                        JSONObject(line)
                    } catch (e: Exception) {
                        continue
                    }
                    if (!authed) {
                        if (json.optString("cmd") == BtConfig.CMD_HELLO && json.optString("pin") == pin()) {
                            authed = true
                            val name = json.optString("name").ifEmpty { "Client" }
                            os.write(Protocol.encode(JSONObject().put("evt", BtConfig.EVT_HELLO_OK)))
                            os.flush()
                            out = os
                            main.post { listener.onClientConnected(name) }
                        } else {
                            os.write(Protocol.errEvent("Wrong pairing PIN"))
                            os.flush()
                            return
                        }
                    } else {
                        main.post { listener.onCommand(json) }
                    }
                }
            }
        } catch (_: IOException) {
        } finally {
            out = null
            closeQuietly(sock)
            active = null
            if (authed) main.post { listener.onClientDisconnected() }
        }
    }
}
