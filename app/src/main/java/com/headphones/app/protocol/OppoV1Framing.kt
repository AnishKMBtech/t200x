package com.headphones.app.protocol

/**
 * Minimal port of realme Link OPPOv1Wrapper framing used for productType 113 BR/SPP.
 * SOF = 0xAA, varint length, control byte, pad byte, then TL packet bytes.
 */
class OppoV1Framing(
    private val maxFrameSize: Int = 512,
) {
    private var pending: ByteArray? = null
    private var totalNeeded = 0
    private var left = 0

    fun wrap(packetBytes: ByteArray): List<ByteArray> {
        if (packetBytes.isEmpty()) return emptyList()
        val frames = ArrayList<ByteArray>()
        var offset = 0
        var remaining = packetBytes.size
        var seq = 0
        while (remaining > 0) {
            val lengthSize = lengthFieldSize(seq, remaining)
            val payloadBudget = maxFrameSize - lengthSize - 3
            val control: Int
            val chunk: Int
            if (seq == 0) {
                if (remaining <= payloadBudget) {
                    chunk = remaining
                    control = CTRL_SINGLE
                } else {
                    chunk = payloadBudget - 1
                    control = CTRL_FIRST
                }
            } else if (remaining <= payloadBudget - 1) {
                chunk = remaining
                control = CTRL_LAST
            } else {
                chunk = payloadBudget - 1
                control = CTRL_MIDDLE
            }
            val hasFsn = control != CTRL_SINGLE
            val bodyLen = if (hasFsn) chunk + 3 else chunk + 2
            val lenBytes = encodeVarint(bodyLen)
            val frame = ByteArray(1 + lenBytes.size + bodyLen)
            var i = 0
            frame[i++] = SOF
            for (b in lenBytes) frame[i++] = b
            frame[i++] = control.toByte()
            frame[i++] = 0
            if (hasFsn) {
                frame[i++] = (seq and 0xFF).toByte()
            }
            System.arraycopy(packetBytes, offset, frame, i, chunk)
            frames += frame
            offset += chunk
            remaining -= chunk
            seq++
        }
        return frames
    }

    /** Feed raw SPP bytes; returns complete framed payloads (TL packet bytes). */
    fun feed(chunk: ByteArray): List<ByteArray> {
        val completed = ArrayList<ByteArray>()
        var data = chunk
        while (data.isNotEmpty()) {
            val buf = pending
            if (buf == null || totalNeeded == 0) {
                if (data[0] != SOF) {
                    // Resync: drop until SOF
                    val sof = data.indexOfFirst { it == SOF }
                    if (sof < 0) return completed
                    data = data.copyOfRange(sof, data.size)
                }
                if (data.size < 9) {
                    pending = data
                    totalNeeded = 0
                    left = 0
                    return completed
                }
                val linkLen = decodeVarint(data, 1)
                val lenSize = varintSize(data, 1)
                val frameLen = linkLen + 1 + lenSize
                if (frameLen == data.size) {
                    completed += unwrapPayload(data)
                    pending = null
                    totalNeeded = 0
                    left = 0
                    return completed
                }
                if (frameLen < data.size) {
                    completed += unwrapPayload(data.copyOf(frameLen))
                    data = data.copyOfRange(frameLen, data.size)
                    pending = null
                    totalNeeded = 0
                    left = 0
                    continue
                }
                pending = data
                totalNeeded = frameLen
                left = frameLen - data.size
                return completed
            }

            val merged = buf + data
            if (data.size < left) {
                pending = merged
                left -= data.size
                return completed
            }
            if (data.size == left) {
                completed += unwrapPayload(merged)
                pending = null
                totalNeeded = 0
                left = 0
                return completed
            }
            completed += unwrapPayload(merged.copyOf(totalNeeded))
            data = merged.copyOfRange(totalNeeded, merged.size)
            pending = null
            totalNeeded = 0
            left = 0
        }
        return completed
    }

    fun reset() {
        pending = null
        totalNeeded = 0
        left = 0
    }

    private fun unwrapPayload(frame: ByteArray): ByteArray {
        if (frame.size < 4 || frame[0] != SOF) return ByteArray(0)
        val lenSize = varintSize(frame, 1)
        val control = frame[lenSize + 1].toInt() and 0x03
        return if (control == CTRL_SINGLE) {
            frame.copyOfRange(lenSize + 3, frame.size)
        } else {
            frame.copyOfRange(lenSize + 4, frame.size)
        }
    }

    private fun lengthFieldSize(seq: Int, remaining: Int): Int {
        if (maxFrameSize <= 129) return 1
        return if (seq == 0) {
            if (remaining <= 125) 1 else 2
        } else {
            if (remaining <= 124) 1 else 2
        }
    }

    companion object {
        const val SOF: Byte = 0xAA.toByte()
        const val CTRL_SINGLE = 0
        const val CTRL_FIRST = 1
        const val CTRL_MIDDLE = 2
        const val CTRL_LAST = 3

        fun encodeVarint(value: Int): ByteArray {
            if (value == 0) return byteArrayOf(0)
            var v = value
            var n = 0
            var t = v
            while (t != 0) {
                n++
                t = t ushr 7
            }
            val out = ByteArray(n)
            for (i in 0 until n) {
                out[i] = if (i == n - 1) {
                    (v and 0x7F).toByte()
                } else {
                    ((v and 0x7F) or 0x80).toByte()
                }
                v = v ushr 7
            }
            return out
        }

        fun decodeVarint(bytes: ByteArray, offset: Int): Int {
            var result = 0
            var shift = 0
            var i = 0
            while (true) {
                val b = bytes[offset + i].toInt() and 0xFF
                if ((b and 0x80) == 0) {
                    return result or ((b and 0x7F) shl (shift * 7))
                }
                result = result or ((b and 0x7F) shl (shift * 7))
                i++
                shift++
            }
        }

        fun varintSize(bytes: ByteArray, offset: Int): Int {
            var i = 0
            while ((bytes[offset + i].toInt() and 0x80) != 0) i++
            return i + 1
        }
    }
}
