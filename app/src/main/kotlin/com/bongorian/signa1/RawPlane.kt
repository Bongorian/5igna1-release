package com.bongorian.signa1

import java.nio.ByteBuffer

/** RAW_SENSOR stores two bytes per sample. Preserve their order and skip any row/pixel padding. */
internal object RawPlane {
    fun byteCount(width: Int, height: Int): Int {
        require(width > 0 && height > 0 && width.toLong() * height <= Int.MAX_VALUE / 2)
        return width * height * 2
    }

    fun copy(source: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int,
             output: ByteArray = ByteArray(byteCount(width, height))): ByteArray {
        require(output.size == byteCount(width, height) && pixelStride >= 2)
        val rowBytes = (width - 1L) * pixelStride + 2
        // The last row need not include trailing padding.
        require(rowStride >= rowBytes && (height - 1L) * rowStride + rowBytes <= source.remaining())
        val input = source.duplicate()
        val start = input.position()
        if (pixelStride == 2 && rowStride == width * 2) {
            input.get(output)
        } else if (pixelStride == 2) {
            for (y in 0 until height) {
                input.position(start + y * rowStride)
                input.get(output, y * width * 2, width * 2)
            }
        } else {
            var dst = 0
            for (y in 0 until height) for (x in 0 until width) {
                val offset = start + y * rowStride + x * pixelStride
                output[dst++] = input.get(offset)
                output[dst++] = input.get(offset + 1)
            }
        }
        return output
    }
}

/** A recording owns at most two arrays, including frames waiting for metadata or a DNG write.
 * The GL thread never waits for a busy writer. Closing also drops late returns from the worker. */
internal class RawFramePool(private val bytes: Int) {
    private val free = ArrayDeque<ByteArray>(2)
    private var allocated = 0
    private var closed = false

    @Synchronized fun acquire(): ByteArray? {
        if (closed) return null
        if (free.isNotEmpty()) return free.removeLast()
        if (allocated == 2) return null
        return ByteArray(bytes).also { allocated++ }
    }

    @Synchronized fun release(frame: ByteArray) {
        if (!closed) free.addLast(frame)
    }

    @Synchronized fun close() {
        closed = true
        free.clear()
    }
}
