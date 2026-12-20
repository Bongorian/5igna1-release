package com.bongorian.signa1

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Single still-writer owner. Only idle storage is visible to background/trim callbacks. */
internal class RawWorkspace(
    cores: Int = Runtime.getRuntime().availableProcessors(),
    private val budget: Long = minOf(48L shl 20, Runtime.getRuntime().maxMemory() / 8),
) : AutoCloseable {
    internal class Scratch {
        var first: ByteArray? = null
        var second: ByteArray? = null

        fun fit(bytes: Int, budget: Long) {
            if (first?.size != bytes || bytes > budget) first = null
            if (second?.size != bytes || bytes * 2L > budget) second = null
        }
    }

    private val idle = AtomicReference<Scratch?>()
    private val helpers = when {
        cores >= 8 -> 2
        cores >= 5 -> 1
        else -> 0
    }
    private val pool = if (helpers == 0) null else ThreadPoolExecutor(
        helpers, helpers, 10, TimeUnit.SECONDS, ArrayBlockingQueue(helpers),
        java.util.concurrent.ThreadFactory { task -> Thread(task, "SignalRAW") },
    ).apply { allowCoreThreadTimeOut(true) }

    /** The writer consumes the borrowed result synchronously, including DngCreator.close(). */
    fun process(
        input: ByteArray, w: Int, h: Int, white: Int, black: Int, frame: EffectState.Frame,
        parallel: Boolean, checkpoint: () -> Unit, write: (ByteArray) -> Unit,
    ) {
        val scratch = idle.getAndSet(null) ?: Scratch()
        scratch.fit(input.size, budget)
        val bands = if (parallel && pool != null && input.size >= 1024 * 1024 && h >= 96) this else null
        write(RawGlitch.process(input, w, h, white, black, frame, scratch, bands, checkpoint))
        // On failure discard both arrays. Each first pass overwrites every output pixel.
        scratch.fit(input.size, budget)
        idle.set(scratch)
    }

    /** Split output rows only. Every worker must finish before the next stage can reuse either array. */
    fun rows(height: Int, run: (IntRange) -> Unit) {
        val executor = pool ?: return run(0 until height)
        val done = CountDownLatch(helpers)
        val failure = AtomicReference<Throwable?>()
        fun band(index: Int) {
            val start = height * index / (helpers + 1)
            val end = height * (index + 1) / (helpers + 1)
            try {
                run(start until end)
            } catch (error: Throwable) {
                failure.compareAndSet(null, error)
            }
        }
        for (i in 0 until helpers) {
            try {
                executor.execute {
                    try { band(i) } finally { done.countDown() }
                }
            } catch (error: Throwable) {
                failure.compareAndSet(null, error)
                done.countDown()
            }
        }
        band(helpers)
        var interrupted = false
        while (true) {
            try {
                done.await()
                break
            } catch (error: InterruptedException) {
                interrupted = true
                failure.compareAndSet(null, error)
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
        failure.get()?.let { throw it }
    }

    fun clear() { idle.set(null) }

    override fun close() {
        clear()
        pool?.shutdown()
    }
}
