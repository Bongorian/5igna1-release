package com.bongorian.signa1

import java.io.ByteArrayOutputStream
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Test

class RawVideoArchiveTest {
    @Test fun framesAndSidecarsSurvivePartialWritesAndSegmentClose() {
        val random = Random(177)
        val entries = linkedMapOf(
            "frame_00000000.dng" to ByteArray(65535).also(random::nextBytes),
            "frame_00000001.dng" to ByteArray(65536).also(random::nextBytes),
            "frame_00000002.dng" to ByteArray(1048593).also(random::nextBytes),
            "timestamps.csv" to "frame,sensor_timestamp_ns,exposure_ns,iso\n".toByteArray(),
            "manifest.json" to """{"frames":3,"effects_applied":false}""".toByteArray(),
            "README.txt" to "DNG sequence".toByteArray(),
        )
        val bytes = ByteArrayOutputStream()
        val counter = RawVideoRecorder.CountingStream(bytes)
        RawVideoArchive(counter).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                for (i in data.indices step 4093) zip.write(data, i, minOf(4093, data.size - i))
                zip.closeEntry()
                assertEquals(bytes.size().toLong(), counter.count)
            }
        }
        assertEquals(bytes.size().toLong(), counter.count)
        ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
            for ((name, data) in entries) {
                val entry = zip.nextEntry
                assertEquals(name, entry.name)
                assertEquals(ZipEntry.DEFLATED, entry.method)
                assertArrayEquals(data, zip.readBytes())
                zip.closeEntry()
            }
            assertNull(zip.nextEntry)
        }
    }
}
