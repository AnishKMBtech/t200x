package com.headphones.app.protocol

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.util.Log
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class TlSppClient(
    private val onPacket: (TlPacket) -> Unit,
    private val onState: (State) -> Unit,
) {
    enum class State { Idle, Connecting, Connected, Failed, Closed }

    private val sppUuid: UUID = UUID.fromString(TlCommands.SPP_UUID)
    private val framing = OppoV1Framing(maxFrameSize = 512)
    private val transferSeq = AtomicInteger(0)
    private val connectGen = AtomicInteger(0)

    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var output: OutputStream? = null
    @Volatile private var reader: Thread? = null
    @Volatile private var closed = false
    @Volatile private var connecting = false

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice, adapter: BluetoothAdapter?) {
        if (closed) return
        if (connecting || socket != null) {
            Log.i(TAG, "connect ignored — already connecting/connected")
            return
        }
        connecting = true
        val gen = connectGen.incrementAndGet()
        onState(State.Connecting)
        thread(name = "tl-spp-connect", isDaemon = true) {
            var lastError: Throwable? = null
            try {
                repeat(MAX_ATTEMPTS) { attempt ->
                    if (closed || gen != connectGen.get()) return@thread
                    var sock: BluetoothSocket? = null
                    try {
                        // cancelDiscovery needs BLUETOOTH_SCAN on API 31+; never let that block SPP.
                        runCatching { adapter?.cancelDiscovery() }
                        sock = openSocket(device, attempt)
                        Log.i(TAG, "attempt ${attempt + 1}/$MAX_ATTEMPTS connecting via ${sock.describe()}")
                        sock.connect()
                        if (closed || gen != connectGen.get()) {
                            runCatching { sock.close() }
                            return@thread
                        }
                        socket = sock
                        output = sock.outputStream
                        framing.reset()
                        connecting = false
                        Log.i(TAG, "SPP connected")
                        onState(State.Connected)
                        startReader(sock.inputStream, gen)
                        return@thread
                    } catch (t: Throwable) {
                        lastError = t
                        Log.w(TAG, "SPP attempt ${attempt + 1} failed: ${t.message}")
                        // Only close the local failed socket — never tear down a live session.
                        runCatching { sock?.close() }
                        try {
                            Thread.sleep(700L * (attempt + 1))
                        } catch (_: InterruptedException) {
                            return@thread
                        }
                    }
                }
                if (!closed && gen == connectGen.get() && socket == null) {
                    connecting = false
                    Log.e(TAG, "SPP connect failed after $MAX_ATTEMPTS attempts", lastError)
                    onState(State.Failed)
                }
            } finally {
                if (gen == connectGen.get() && socket == null) {
                    connecting = false
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openSocket(device: BluetoothDevice, attempt: Int): BluetoothSocket {
        return when (attempt % 3) {
            0 -> device.createRfcommSocketToServiceRecord(sppUuid)
            1 -> device.createInsecureRfcommSocketToServiceRecord(sppUuid)
            else -> fallbackChannelSocket(device, channel = 1)
        }
    }

    @SuppressLint("MissingPermission")
    private fun fallbackChannelSocket(device: BluetoothDevice, channel: Int): BluetoothSocket {
        val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
        return method.invoke(device, channel) as BluetoothSocket
    }

    fun send(commandId: Int, payload: ByteArray = ByteArray(0)): Boolean {
        val out = output ?: return false
        val xfer = transferSeq.getAndUpdate { if (it >= 255) 0 else it + 1 }
        val packet = TlPacket(commandId, xfer, payload)
        val frames = framing.wrap(packet.encode())
        return try {
            synchronized(out) {
                for (frame in frames) {
                    out.write(frame)
                }
                out.flush()
            }
            Log.i(TAG, "sent cmd=0x${commandId.toString(16)} xfer=$xfer len=${payload.size}")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "send failed", t)
            false
        }
    }

    fun close() {
        closed = true
        connectGen.incrementAndGet()
        connecting = false
        closeQuiet()
        onState(State.Closed)
    }

    private fun closeQuiet() {
        runCatching { reader?.interrupt() }
        reader = null
        runCatching { output?.close() }
        output = null
        runCatching { socket?.close() }
        socket = null
        framing.reset()
    }

    private fun startReader(input: InputStream, gen: Int) {
        reader = thread(name = "tl-spp-read", isDaemon = true) {
            val buf = ByteArray(1024)
            try {
                while (!closed && gen == connectGen.get() && !Thread.currentThread().isInterrupted) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    val frames = framing.feed(buf.copyOf(n))
                    for (payload in frames) {
                        val packet = TlPacket.decode(payload) ?: continue
                        Log.i(
                            TAG,
                            "recv cmd=0x${packet.commandId.toString(16)} xfer=${packet.transferId} len=${packet.payload.size}",
                        )
                        onPacket(packet)
                    }
                }
            } catch (t: Throwable) {
                if (!closed && gen == connectGen.get()) Log.w(TAG, "reader ended", t)
            } finally {
                if (!closed && gen == connectGen.get()) {
                    closeQuiet()
                    connecting = false
                    onState(State.Failed)
                }
            }
        }
    }

    companion object {
        private const val TAG = "TlSppClient"
        private const val MAX_ATTEMPTS = 6

        private fun BluetoothSocket.describe(): String {
            return try {
                "connected=$isConnected"
            } catch (_: Throwable) {
                "socket"
            }
        }
    }
}
