package com.bongorian.signa1

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class RawPlaneTest {
    @Test fun copiesEverySampleWithoutMovingTheSourceOrReadingTrailingPadding() {
        for (pixel in listOf(2, 3, 4, 8)) for (padding in listOf(0, 7, 64)) {
            val w = 13
            val h = 9
            val row = (w - 1) * pixel + 2 + padding
            val src = ByteBuffer.allocateDirect(5 + row * h - padding).apply { position(5) }
            val expected = ByteArray(w * h * 2) { (it * 137).toByte() }
            for (y in 0 until h) for (x in 0 until w) for (b in 0..1) {
                src.put(5 + y * row + x * pixel + b, expected[(y * w + x) * 2 + b])
            }
            val dest = ByteArray(expected.size) { -1 }
            assertSame(dest, RawPlane.copy(src, w, h, row, pixel, dest))
            assertArrayEquals(expected, dest)
            assertArrayEquals(expected, RawPlane.copy(src.asReadOnlyBuffer(), w, h, row, pixel))
            assertEquals(5, src.position())
        }
    }

    @Test fun invalidLayoutsFailBeforeAnyPartialWrite() {
        val dst = ByteArray(8)
        val src = ByteBuffer.wrap(ByteArray(8) { 1 })
        assertThrows(IllegalArgumentException::class.java) { RawPlane.byteCount(Int.MAX_VALUE, 2) }
        assertThrows(IllegalArgumentException::class.java) { RawPlane.copy(src, 2, 2, 3, 2, dst) }
        assertThrows(IllegalArgumentException::class.java) { RawPlane.copy(src, 2, 2, 4, 1, dst) }
        assertThrows(IllegalArgumentException::class.java) { RawPlane.copy(src, 2, 2, 5, 2, dst) }
        assertThrows(IllegalArgumentException::class.java) { RawPlane.copy(src, 2, 2, 4, 2, ByteArray(7)) }
        assertArrayEquals(ByteArray(8), dst)
    }

    @Test fun writerOwnsItsFrameUntilReturnedAndClosingRejectsLateReturns() {
        val pool = RawFramePool(8)
        val writing = requireNotNull(pool.acquire()).apply { fill(42) }
        val next = requireNotNull(pool.acquire())
        assertNotSame(writing, next)
        repeat(1000) {
            assertNull(pool.acquire())
            next.fill(it.toByte())
            pool.release(next)
            assertSame(next, pool.acquire())
        }
        assertArrayEquals(ByteArray(8) { 42 }, writing)
        pool.release(next)
        pool.close()
        pool.release(writing)
        assertNull(pool.acquire())
    }
}
